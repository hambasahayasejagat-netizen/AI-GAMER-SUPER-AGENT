package com.example.aigamebuddy

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class CryptoHexLatticeStatus { VALID, UNKNOWN }

data class CryptoHexLatticeResult(
    val status: CryptoHexLatticeStatus,
    val frameId: Long,
    val frameWidth: Int,
    val frameHeight: Int,
    val boardBounds: PixelRect?,
    val boardCellCandidates: List<CryptoHexEdgeCandidate>,
    val slotBounds: Map<Int, PixelRect>,
    val reason: String
)

/**
 * Groups local edge candidates into a stable board lattice and a separate
 * three-slot tray. This is intentionally conservative and emits UNKNOWN
 * unless a connected board lattice and exactly three aligned tray candidates
 * can be established from the same frame.
 *
 * It does not create CryptoHexGeometryEvidence: HUD, viewport and exclusion
 * scans still have to be supplied and validated independently.
 */
object CryptoHexHexLatticeGrouper {
    private const val MIN_BOARD_CELLS = 7
    private const val MIN_BOARD_NEIGHBORS = 2

    /**
     * Temporal entry point: only candidates persistent across the supplied
     * frames are considered for the latest-frame lattice. Candidate bounds
     * are taken from the latest bitmap itself so downstream frame identity
     * remains exact; moving residuals are never passed to the lattice grouper.
     */
    fun groupAcrossFrames(scans: List<CryptoHexEdgeScan>): CryptoHexTemporalLatticeResult {
        val temporal = CryptoHexTemporalCandidateTracker.analyze(scans)
        val latest = scans.maxByOrNull { it.frameId }
        if (temporal.status != CryptoHexTemporalStatus.VALID || latest == null) {
            val unknown = CryptoHexLatticeResult(
                CryptoHexLatticeStatus.UNKNOWN, latest?.frameId ?: 0L,
                latest?.width ?: 0, latest?.height ?: 0,
                null, emptyList(), emptyMap(), temporal.reason
            )
            return CryptoHexTemporalLatticeResult(temporal, unknown)
        }
        val selected = mutableListOf<CryptoHexEdgeCandidate>()
        temporal.persistentCandidates.forEach { stable ->
            val match = latest.candidates
                .filter { candidate -> selected.none { it === candidate } }
                .mapNotNull { candidate ->
                    val dx = (candidate.centerX - stable.centerX).toFloat()
                    val dy = (candidate.centerY - stable.centerY).toFloat()
                    val distance = kotlin.math.sqrt(dx * dx + dy * dy)
                    val tolerance = max(3f, min(candidate.radiusX, stable.radiusX) * 0.45f)
                    if (distance <= tolerance) candidate to distance else null
                }
                .minByOrNull { it.second }?.first
            if (match != null) selected += match
        }
        val filtered = latest.copy(
            candidates = selected,
            reason = "Only temporally persistent candidates from the latest frame."
        )
        val lattice = if (selected.size >= MIN_BOARD_CELLS + 3) group(filtered) else
            CryptoHexLatticeResult(
                CryptoHexLatticeStatus.UNKNOWN, latest.frameId, latest.width, latest.height,
                null, emptyList(), emptyMap(),
                "Kandidat persisten pada frame terbaru belum cukup untuk papan dan tiga slot."
            )
        return CryptoHexTemporalLatticeResult(temporal, lattice)
    }

    fun group(scan: CryptoHexEdgeScan): CryptoHexLatticeResult {
        fun unknown(reason: String) = CryptoHexLatticeResult(
            CryptoHexLatticeStatus.UNKNOWN, scan.frameId, scan.width, scan.height,
            null, emptyList(), emptyMap(), reason
        )
        if (scan.frameId <= 0L || scan.width <= 0 || scan.height <= 0) {
            return unknown("Frame identity or dimensions are invalid.")
        }
        val candidates = scan.candidates.filter {
            it.centerX in 0 until scan.width && it.centerY in 0 until scan.height &&
                it.radiusX >= 4 && it.radiusY >= 4 &&
                it.centerX - it.radiusX >= 0 && it.centerX + it.radiusX < scan.width &&
                it.centerY - it.radiusY >= 0 && it.centerY + it.radiusY < scan.height &&
                it.edgeSupport.isFinite() && it.edgeSupport >= 0.58f
        }.distinctBy { listOf(it.centerX, it.centerY, it.radiusX, it.radiusY) }
        if (candidates.size < MIN_BOARD_CELLS + 3) {
            return unknown("Kandidat tidak cukup untuk membuktikan papan dan tiga slot.")
        }

        fun neighbor(a: CryptoHexEdgeCandidate, b: CryptoHexEdgeCandidate): Boolean {
            val scale = (a.radiusX + b.radiusX) / 2f
            val verticalScale = (a.radiusY + b.radiusY) / 2f
            if (scale <= 0f || verticalScale <= 0f) return false
            val sizeRatio = max(a.radiusX, b.radiusX).toFloat() /
                min(a.radiusX, b.radiusX).toFloat()
            if (sizeRatio > 1.35f) return false
            val dx = abs(a.centerX - b.centerX).toFloat()
            val dy = abs(a.centerY - b.centerY).toFloat()
            val horizontalNeighbor = dx in (1.15f * scale)..(1.85f * scale) &&
                dy <= 0.55f * verticalScale
            val verticalNeighbor = dy in (1.45f * verticalScale)..(2.55f * verticalScale) &&
                dx in (0.35f * scale)..(1.15f * scale)
            return horizontalNeighbor || verticalNeighbor
        }

        // Restrict board-component discovery to the normalized gameplay field.
        // The real 352x800 fixtures place browser chrome/HUD above this band and
        // the three tray tiles below it. This is only a candidate-selection prior;
        // it never emits coordinates and does not relax edge-support validation.
        val boardCandidates = candidates.filter {
            val normalizedY = it.centerY.toFloat() / scan.height.toFloat()
            normalizedY in 0.22f..0.70f
        }
        if (boardCandidates.size < MIN_BOARD_CELLS) {
            return unknown("Area permainan tidak memiliki cukup kandidat untuk membuktikan kisi papan.")
        }

        val adjacency = Array(boardCandidates.size) { mutableListOf<Int>() }
        for (i in boardCandidates.indices) {
            for (j in i + 1 until boardCandidates.size) {
                if (neighbor(boardCandidates[i], boardCandidates[j])) {
                    adjacency[i].add(j)
                    adjacency[j].add(i)
                }
            }
        }
        val visited = BooleanArray(candidates.size)
        val components = mutableListOf<List<Int>>()
        for (start in boardCandidates.indices) {
            if (visited[start]) continue
            val queue = ArrayDeque<Int>()
            val component = mutableListOf<Int>()
            queue.add(start)
            visited[start] = true
            while (queue.isNotEmpty()) {
                val current = queue.removeFirst()
                component.add(current)
                adjacency[current].forEach { next ->
                    if (!visited[next]) {
                        visited[next] = true
                        queue.add(next)
                    }
                }
            }
            if (component.size >= MIN_BOARD_CELLS &&
                component.count { adjacency[it].size >= MIN_BOARD_NEIGHBORS } >= MIN_BOARD_CELLS
            ) components.add(component)
        }
        val boardComponent = components.maxByOrNull { it.size }
            ?: return unknown("Tidak ditemukan kisi heksagonal terhubung yang cukup kuat.")
        val board = boardComponent.map { boardCandidates[it] }
        val boardBounds = PixelRect(
            board.minOf { it.centerX - it.radiusX },
            board.minOf { it.centerY - it.radiusY },
            board.maxOf { it.centerX + it.radiusX + 1 },
            board.maxOf { it.centerY + it.radiusY + 1 }
        )
        val boardMeanRadius = board.map { it.radiusX }.average().toFloat()
        val remaining = candidates.filterNot { candidate -> board.any { it === candidate } }
            .filter { it.centerY - it.radiusY >= boardBounds.bottom - boardMeanRadius * 0.25f }
        if (remaining.size < 3) {
            val bottomSummary = remaining.sortedBy { it.centerX }.take(24).joinToString(";") {
                "(${it.centerX},${it.centerY},rx=${it.radiusX},ry=${it.radiusY},edge=${"%.2f".format(java.util.Locale.US, it.edgeSupport)})"
            }
            return unknown(
                "Kandidat alas tiga slot di bawah papan belum lengkap. " +
                    "frame=${scan.frameId} ${scan.width}x${scan.height}; " +
                    "input=${scan.candidates.size}; valid=${candidates.size}; " +
                    "boardCells=${board.size}; boardBounds=(${boardBounds.left},${boardBounds.top},${boardBounds.right},${boardBounds.bottom}); " +
                    "remainingBelowBoard=${remaining.size}; bottomCandidates=[$bottomSummary]"
            )
        }

        val slotRadius = remaining.map { it.radiusX }.sorted()[remaining.size / 2]
        val sizeCompatible = remaining.filter {
            max(it.radiusX, slotRadius).toFloat() / min(it.radiusX, slotRadius).toFloat() <= 1.35f
        }
        val possibleRows = sizeCompatible.groupBy { it.centerY / max(3, slotRadius / 2) }
            .values.sortedByDescending { row ->
                row.distinctBy { it.centerX }.size
            }
        val row = possibleRows.firstOrNull { it.distinctBy { candidate -> candidate.centerX }.size == 3 }
            ?: return unknown("Tidak ditemukan tepat tiga kandidat slot pada satu baris.")
        val slots = row.distinctBy { it.centerX }.sortedBy { it.centerX }
        if (slots.size != 3) return unknown("Jumlah alas slot tidak tepat tiga.")
        val averageY = slots.map { it.centerY }.average()
        if (slots.any { abs(it.centerY - averageY) > max(3.0, slotRadius * 0.35) }) {
            return unknown("Tiga kandidat slot tidak sejajar secara vertikal.")
        }
        if (slots.any { it.centerY - it.radiusY < boardBounds.bottom - boardMeanRadius * 0.25f }) {
            return unknown("Kandidat slot beririsan dengan batas bawah papan.")
        }
        val slotBounds = slots.mapIndexed { index, candidate ->
            index to PixelRect(
                candidate.centerX - candidate.radiusX,
                candidate.centerY - candidate.radiusY,
                candidate.centerX + candidate.radiusX + 1,
                candidate.centerY + candidate.radiusY + 1
            )
        }.toMap()
        val spacing = slots.zipWithNext().map { (left, right) -> right.centerX - left.centerX }
        if (spacing.any { it < slotRadius * 1.5f || it > slotRadius * 5.0f }) {
            val slotSummary = slots.joinToString(";") {
                "(${it.centerX},${it.centerY},rx=${it.radiusX},ry=${it.radiusY},edge=${"%.2f".format(java.util.Locale.US, it.edgeSupport)})"
            }
            val rowSummary = possibleRows.take(12).mapIndexed { index, group ->
                val distinct = group.distinctBy { it.centerX }.sortedBy { it.centerX }
                "row$index=${distinct.take(18).joinToString(";") { "(${it.centerX},${it.centerY},r${it.radiusX}x${it.radiusY},e${"%.2f".format(java.util.Locale.US, it.edgeSupport)})" }}"
            }.joinToString(" | ")
            val belowSummary = remaining.sortedWith(compareBy<CryptoHexEdgeCandidate> { it.centerY }.thenBy { it.centerX })
                .take(100).joinToString(";") {
                    "(${it.centerX},${it.centerY},r${it.radiusX}x${it.radiusY},e${"%.2f".format(java.util.Locale.US, it.edgeSupport)})"
                }
            return unknown(
                "Jarak antar-slot tidak konsisten. frame=${scan.frameId} ${scan.width}x${scan.height}; " +
                    "boardCells=${board.size}; boardBounds=(${boardBounds.left},${boardBounds.top},${boardBounds.right},${boardBounds.bottom}); " +
                    "boardMeanRadius=${"%.1f".format(java.util.Locale.US, boardMeanRadius)}; " +
                    "remainingBelowBoard=${remaining.size}; slotRadius=$slotRadius; spacing=${spacing.joinToString(",")}; " +
                    "chosenSlots=[$slotSummary]; candidateRows=[$rowSummary]; belowCandidates=[$belowSummary]"
            )
        }
        return CryptoHexLatticeResult(
            CryptoHexLatticeStatus.VALID, scan.frameId, scan.width, scan.height,
            boardBounds, board, slotBounds,
            "Kisi papan dan tiga kandidat slot terpisah ditemukan pada frame yang sama."
        )
    }
}


data class CryptoHexTemporalLatticeResult(
    val temporal: CryptoHexTemporalResult,
    val lattice: CryptoHexLatticeResult
)
