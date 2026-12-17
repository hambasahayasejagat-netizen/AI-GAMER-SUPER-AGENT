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

object CryptoHexHexLatticeGrouper {
    private const val MIN_BOARD_CELLS = 7
    private const val MIN_BOARD_NEIGHBORS = 2
    private const val MIN_TRAY_OBJECTS = 3

    private data class TrayObject(val candidates: List<CryptoHexEdgeCandidate>) {
        val centerX: Int get() = candidates.map { it.centerX }.sorted()[candidates.size / 2]
        val centerY: Int get() = candidates.map { it.centerY }.sorted()[candidates.size / 2]
        val radiusX: Int get() = candidates.map { it.radiusX }.sorted()[candidates.size / 2]
        val radiusY: Int get() = candidates.map { it.radiusY }.sorted()[candidates.size / 2]
        val bounds: PixelRect get() = PixelRect(
            candidates.minOf { it.centerX - it.radiusX },
            candidates.minOf { it.centerY - it.radiusY },
            candidates.maxOf { it.centerX + it.radiusX + 1 },
            candidates.maxOf { it.centerY + it.radiusY + 1 }
        )
    }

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
                    val distance = sqrt(dx * dx + dy * dy)
                    val tolerance = max(3f, min(candidate.radiusX, stable.radiusX) * 0.65f)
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
                "Kandidat persisten pada frame terbaru belum cukup untuk papan dan tiga objek tray."
            )
        return CryptoHexTemporalLatticeResult(temporal, lattice)
    }

    fun group(scan: CryptoHexEdgeScan): CryptoHexLatticeResult {
        fun unknown(
            reason: String,
            partialBoardBounds: PixelRect? = null,
            partialBoard: List<CryptoHexEdgeCandidate> = emptyList()
        ) = CryptoHexLatticeResult(
            CryptoHexLatticeStatus.UNKNOWN, scan.frameId, scan.width, scan.height,
            partialBoardBounds, partialBoard, emptyMap(), reason
        )
        if (scan.frameId <= 0L || scan.width <= 0 || scan.height <= 0) {
            return unknown("Frame identity or dimensions are invalid.")
        }
        if (scan.candidateLimitReached) {
            return unknown("Batas kandidat extractor tercapai; bukti spasial mungkin terpotong sehingga geometri tidak dapat disahkan.")
        }
        val candidates = scan.candidates.filter {
            it.centerX in 0 until scan.width && it.centerY in 0 until scan.height &&
                it.radiusX >= 4 && it.radiusY >= 4 &&
                it.centerX - it.radiusX >= 0 && it.centerX + it.radiusX < scan.width &&
                it.centerY - it.radiusY >= 0 && it.centerY + it.radiusY < scan.height &&
                it.edgeSupport.isFinite() && it.edgeSupport >= 0.58f
        }.distinctBy { listOf(it.centerX, it.centerY, it.radiusX, it.radiusY) }
        if (candidates.size < MIN_BOARD_CELLS + MIN_TRAY_OBJECTS) {
            return unknown("Kandidat tidak cukup untuk membuktikan kisi papan dan tiga objek tray.")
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
            return (dx in (1.15f * scale)..(1.85f * scale) && dy <= 0.55f * verticalScale) ||
                (dy in (1.45f * verticalScale)..(2.55f * verticalScale) &&
                    dx in (0.35f * scale)..(1.15f * scale))
        }

        val boardCandidates = candidates.filter {
            val normalizedY = it.centerY.toFloat() / scan.height.toFloat()
            normalizedY in 0.22f..0.70f
        }
        if (boardCandidates.size < MIN_BOARD_CELLS) {
            return unknown("Area permainan tidak memiliki cukup kandidat untuk membuktikan kisi papan.")
        }

        val adjacency = Array(boardCandidates.size) { mutableListOf<Int>() }
        for (i in boardCandidates.indices) for (j in i + 1 until boardCandidates.size) {
            if (neighbor(boardCandidates[i], boardCandidates[j])) {
                adjacency[i].add(j)
                adjacency[j].add(i)
            }
        }
        val visited = BooleanArray(boardCandidates.size)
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
            val supported = component.count { adjacency[it].size >= MIN_BOARD_NEIGHBORS }
            if (component.size >= MIN_BOARD_CELLS && supported >= MIN_BOARD_CELLS) {
                components.add(component)
            }
        }
        val boardComponent = components.maxByOrNull { component ->
            val supported = component.count { adjacency[it].size >= MIN_BOARD_NEIGHBORS }
            supported * 1000 + component.size
        } ?: return unknown("Tidak ditemukan kisi heksagonal terhubung yang cukup kuat.")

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
        if (remaining.size < MIN_TRAY_OBJECTS) {
            return unknown(
                "Kandidat di bawah papan belum cukup untuk tiga objek tray. " +
                    "frame=${scan.frameId}; boardCells=${board.size}; " +
                    "boardBounds=(${boardBounds.left},${boardBounds.top},${boardBounds.right},${boardBounds.bottom}); " +
                    "remainingBelowBoard=${remaining.size}; consolidated=${scan.consolidatedCandidateCount}"
            )
        }

        val slotRadius = remaining.map { it.radiusX }.sorted()[remaining.size / 2]
        val sizeCompatible = remaining.filter {
            max(it.radiusX, slotRadius).toFloat() / min(it.radiusX, slotRadius).coerceAtLeast(1) <= 1.35f
        }
        val rowTolerance = max(4, (slotRadius * 0.65f).toInt())
        val rowGroups = sizeCompatible.groupBy { it.centerY / rowTolerance }
            .values.map { it.sortedBy { candidate -> candidate.centerX } }
            .sortedByDescending { it.size }

        fun clusterRow(row: List<CryptoHexEdgeCandidate>): List<TrayObject> {
            val clusters = mutableListOf<MutableList<CryptoHexEdgeCandidate>>()
            row.forEach { candidate ->
                val compatible = clusters.mapIndexedNotNull { index, cluster ->
                    val referenceX = cluster.map { it.centerX }.sorted()[cluster.size / 2]
                    val referenceY = cluster.map { it.centerY }.sorted()[cluster.size / 2]
                    val referenceRadius = cluster.map { it.radiusX }.sorted()[cluster.size / 2]
                    val ratio = max(candidate.radiusX, referenceRadius).toFloat() /
                        min(candidate.radiusX, referenceRadius).coerceAtLeast(1)
                    val dx = (candidate.centerX - referenceX).toFloat()
                    val dy = (candidate.centerY - referenceY).toFloat()
                    val distance = sqrt(dx * dx + dy * dy)
                    if (ratio <= 1.35f && distance <= max(3f, min(candidate.radiusX, referenceRadius) * 0.85f))
                        index to distance else null
                }.minByOrNull { it.second }?.first
                if (compatible == null) clusters += mutableListOf(candidate)
                else clusters[compatible] += candidate
            }
            return clusters.map { TrayObject(it.toList()) }.sortedBy { it.centerX }
        }

        val plausibleRows = rowGroups.map { row -> row to clusterRow(row) }
            .filter { (_, objects) -> objects.size >= MIN_TRAY_OBJECTS }
        if (plausibleRows.isEmpty()) {
            return unknown("Tidak ditemukan tiga objek tray yang terpisah dan sejajar.")
        }
        val bestRows = plausibleRows.filter { (_, objects) -> objects.size == MIN_TRAY_OBJECTS }
        if (bestRows.size != 1) {
            val counts = plausibleRows.joinToString(",") { it.second.size.toString() }
            val detail = plausibleRows.joinToString(" || ") { (row, rowObjects) ->
                "rowCandidates=${row.size}; objects=" + rowObjects.joinToString(";") { obj ->
                    "x=${obj.centerX},y=${obj.centerY},n=${obj.candidates.size}," +
                        "bounds=(${obj.bounds.left},${obj.bounds.top},${obj.bounds.right},${obj.bounds.bottom})"
                }
            }
            return unknown(
                "Susunan tray ambigu: diperlukan tepat satu baris dengan tiga objek; " +
                    "jumlah klaster kandidat=[$counts]; frame=${scan.frameId}; " +
                    "boardCells=${board.size}; boardBounds=(${boardBounds.left},${boardBounds.top},${boardBounds.right},${boardBounds.bottom}); " + detail,
                boardBounds, board
            )
        }
        val (chosenRow, objects) = bestRows.single()
        if (objects.size != MIN_TRAY_OBJECTS) return unknown("Jumlah objek tray tidak tepat tiga.")
        val averageY = objects.map { it.centerY }.average()
        if (objects.any { abs(it.centerY - averageY) > max(4.0, slotRadius * 0.45) }) {
            return unknown("Tiga objek tray tidak sejajar secara vertikal.")
        }
        if (objects.any { it.bounds.top < boardBounds.bottom - boardMeanRadius * 0.25f }) {
            return unknown("Objek tray beririsan dengan batas bawah papan.")
        }

        val slotBounds = objects.mapIndexed { index, obj -> index to obj.bounds }.toMap()
        val spacing = objects.zipWithNext().map { (left, right) -> right.centerX - left.centerX }
        if (spacing.any { it < slotRadius * 1.5f || it > slotRadius * 5.0f }) {
            return unknown(
                "Jarak antar-objek tray tidak konsisten. frame=${scan.frameId}; " +
                    "boardBounds=(${boardBounds.left},${boardBounds.top},${boardBounds.right},${boardBounds.bottom}); " +
                    "trayClusters=${objects.size}; rowCandidates=${chosenRow.size}; spacing=${spacing.joinToString(",")}"
            )
        }
        if (slotBounds.values.toList().zipWithNext().any { (left, right) -> left.right > right.left }) {
            return unknown("Batas objek tray saling tumpang tindih.")
        }

        return CryptoHexLatticeResult(
            CryptoHexLatticeStatus.VALID, scan.frameId, scan.width, scan.height,
            boardBounds, board, slotBounds,
            "Kisi papan dan tepat tiga objek tray terpisah ditemukan pada frame yang sama."
        )
    }
}

data class CryptoHexTemporalLatticeResult(
    val temporal: CryptoHexTemporalResult,
    val lattice: CryptoHexLatticeResult
)
