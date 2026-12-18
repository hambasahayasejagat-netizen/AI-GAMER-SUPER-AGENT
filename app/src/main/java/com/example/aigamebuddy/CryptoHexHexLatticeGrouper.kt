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
        fun temporalUnknown(reason: String) = CryptoHexTemporalLatticeResult(
            temporal,
            CryptoHexLatticeResult(
                CryptoHexLatticeStatus.UNKNOWN, latest.frameId, latest.width, latest.height,
                latest.boardSurfaceBounds, emptyList(), emptyMap(), reason
            )
        )
        if (scans.any { it.candidateLimitReached }) {
            return temporalUnknown("Batas kandidat tercapai pada salah satu frame temporal; bukti tidak lengkap.")
        }
        val surfaces = scans.map { it.boardSurfaceBounds }
        if (surfaces.any { it == null }) {
            return temporalUnknown("Permukaan papan belum terbukti pada setiap frame temporal.")
        }
        val knownSurfaces = surfaces.filterNotNull()
        if (knownSurfaces.isNotEmpty()) {
            val reference = latest.boardSurfaceBounds
                ?: return temporalUnknown("Permukaan papan frame terbaru tidak terdeteksi.")
            val toleranceX = max(8f, latest.width * 0.04f)
            val toleranceY = max(8f, latest.height * 0.04f)
            if (knownSurfaces.any {
                    abs(it.left - reference.left) > toleranceX ||
                        abs(it.right - reference.right) > toleranceX ||
                        abs(it.top - reference.top) > toleranceY ||
                        abs(it.bottom - reference.bottom) > toleranceY
                }
            ) return temporalUnknown("Batas permukaan papan berubah terlalu jauh antar-frame.")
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
        val lattice = if (selected.size >= MIN_BOARD_CELLS) group(filtered, latest.candidates, temporal.movingTracks) else
            CryptoHexLatticeResult(
                CryptoHexLatticeStatus.UNKNOWN, latest.frameId, latest.width, latest.height,
                null, emptyList(), emptyMap(),
                "Kandidat persisten belum cukup untuk membuktikan kisi papan."
            )
        return CryptoHexTemporalLatticeResult(temporal, lattice)
    }

    fun group(scan: CryptoHexEdgeScan): CryptoHexLatticeResult =
        group(scan, scan.candidates, emptyList())

    /**
     * Board evidence comes from persistent candidates; tray evidence is taken
     * only from the latest observed frame. Tracks never synthesize slot centers.
     */
    private fun group(
        scan: CryptoHexEdgeScan,
        traySourceCandidates: List<CryptoHexEdgeCandidate>,
        movingTracks: List<CryptoHexCandidateTrack>
    ): CryptoHexLatticeResult {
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
        if (candidates.size < MIN_BOARD_CELLS) {
            return unknown("Kandidat persisten tidak cukup untuk membuktikan kisi papan.")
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

        // A pixel-proven board surface is the spatial mask for the persistent
        // lattice. Without it, retain all candidates and let graph topology decide.
        val surfaceBounds = scan.boardSurfaceBounds
        val boardCandidates = if (surfaceBounds != null) candidates.filter {
            it.centerX in surfaceBounds.left until surfaceBounds.right &&
                it.centerY in surfaceBounds.top until surfaceBounds.bottom
        } else candidates
        if (boardCandidates.size < MIN_BOARD_CELLS) {
            return unknown("Tidak cukup kandidat untuk membuktikan kisi papan.")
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
        val candidateBoardBounds = PixelRect(
            board.minOf { it.centerX - it.radiusX },
            board.minOf { it.centerY - it.radiusY },
            board.maxOf { it.centerX + it.radiusX + 1 },
            board.maxOf { it.centerY + it.radiusY + 1 }
        )
        val boardMeanRadius = board.map { it.radiusX }.average().toFloat()
        val boardBounds = surfaceBounds ?: candidateBoardBounds

        if (surfaceBounds != null) {
            if (!surfaceBounds.isInside(scan.width, scan.height)) {
                return unknown("Batas permukaan papan berada di luar frame aktual.", surfaceBounds, board)
            }
            val cellsInsideSurface = board.count {
                it.centerX in surfaceBounds.left until surfaceBounds.right &&
                    it.centerY in surfaceBounds.top until surfaceBounds.bottom
            }
            if (cellsInsideSurface < (board.size * 0.60f).toInt()) {
                return unknown(
                    "Kisi persisten tidak cukup konsisten dengan permukaan papan yang terdeteksi.",
                    surfaceBounds, board
                )
            }

            val scaleFloor = boardMeanRadius * 1.20f
            val searchBottom = surfaceBounds.bottom +
                ((surfaceBounds.bottom - surfaceBounds.top) * 0.55f).toInt()
            val ambiguousBoundaryCandidates = traySourceCandidates.filter {
                it.radiusX >= scaleFloor && it.edgeSupport >= 0.80f &&
                    it.centerY > surfaceBounds.bottom &&
                    it.centerY - it.radiusY < surfaceBounds.bottom
            }
            if (ambiguousBoundaryCandidates.isNotEmpty()) {
                return unknown(
                    "Kandidat besar memotong batas papan/tray; klasifikasi harus menunggu bukti lebih jelas.",
                    surfaceBounds, board
                )
            }

            val trayPool = traySourceCandidates.filter {
                it.centerX in surfaceBounds.left until surfaceBounds.right &&
                    it.centerY > surfaceBounds.bottom && it.centerY <= searchBottom &&
                    it.radiusX >= scaleFloor && it.radiusY >= boardMeanRadius * 0.70f &&
                    it.edgeSupport >= 0.80f &&
                    it.centerX - it.radiusX >= 0 && it.centerX + it.radiusX < scan.width &&
                    it.centerY - it.radiusY >= 0 && it.centerY + it.radiusY < scan.height
            }
            if (trayPool.size < MIN_TRAY_OBJECTS) {
                return unknown(
                    "Bukti kandidat tray pada frame terbaru belum cukup setelah pemisahan permukaan papan.",
                    surfaceBounds, board
                )
            }

            // Merge duplicate edge hypotheses in 2D using board-cell scale.
            // A connector cannot be removed blindly: oversized/ambiguous groups
            // remain UNKNOWN instead of being split into guessed slot centers.
            val parent = IntArray(trayPool.size) { it }
            fun root(index: Int): Int {
                var current = index
                while (parent[current] != current) {
                    parent[current] = parent[parent[current]]
                    current = parent[current]
                }
                return current
            }
            val mergeDistance = max(4f, boardMeanRadius * 1.05f)
            for (i in trayPool.indices) for (j in i + 1 until trayPool.size) {
                val a = trayPool[i]
                val b = trayPool[j]
                val ratio = max(a.radiusX, b.radiusX).toFloat() /
                    min(a.radiusX, b.radiusX).coerceAtLeast(1)
                val dx = (a.centerX - b.centerX).toFloat()
                val dy = (a.centerY - b.centerY).toFloat()
                if (ratio <= 1.4f && sqrt(dx * dx + dy * dy) <= mergeDistance) {
                    val ra = root(i)
                    val rb = root(j)
                    if (ra != rb) parent[rb] = ra
                }
            }
            val trayComponents = trayPool.indices.groupBy { root(it) }.values
                .map { indices -> indices.map { trayPool[it] } }

            // Validate the full 2D footprint of each transitive component before
            // selecting a representative. The allowance scales with the detected
            // object radius (not only mergeDistance), so a normal radius-12 tray
            // object can contain duplicate hypotheses spread across up to 18 px.
            // A chain whose endpoints exceed that envelope is ambiguous: never
            // split it heuristically and never emit partial slot coordinates.
            val componentDiameterLimit = max(mergeDistance, boardMeanRadius * 1.5f)
            val oversizedComponent = trayComponents.firstOrNull { component ->
                if (component.size <= 1) {
                    false
                } else {
                    val maxRadiusX = component.map { it.radiusX }.sorted()[component.size / 2].toFloat()
                    val allowedDiameter = max(componentDiameterLimit, maxRadiusX * 1.5f)
                    var maxDistance = 0f
                    var minX = Int.MAX_VALUE
                    var maxX = Int.MIN_VALUE
                    var minY = Int.MAX_VALUE
                    var maxY = Int.MIN_VALUE
                    for (i in component.indices) {
                        val a = component[i]
                        minX = min(minX, a.centerX)
                        maxX = max(maxX, a.centerX)
                        minY = min(minY, a.centerY)
                        maxY = max(maxY, a.centerY)
                        for (j in i + 1 until component.size) {
                            val b = component[j]
                            val dx = (a.centerX - b.centerX).toFloat()
                            val dy = (a.centerY - b.centerY).toFloat()
                            maxDistance = max(maxDistance, sqrt(dx * dx + dy * dy))
                        }
                    }
                    val spanX = (maxX - minX).toFloat()
                    val spanY = (maxY - minY).toFloat()
                    maxDistance > allowedDiameter || spanX > allowedDiameter || spanY > allowedDiameter
                }
            }
            if (oversizedComponent != null) {
                val xs = oversizedComponent.map { it.centerX }
                val ys = oversizedComponent.map { it.centerY }
                val radiusX = oversizedComponent.map { it.radiusX }.sorted()[oversizedComponent.size / 2]
                val allowed = max(componentDiameterLimit, radiusX * 1.5f)
                return unknown(
                    "Komponen tray melewati batas diameter 2D; bukti komponen ambigu " +
                        "(count=${oversizedComponent.size}, spanX=${xs.maxOrNull()!! - xs.minOrNull()!!}, " +
                        "spanY=${ys.maxOrNull()!! - ys.minOrNull()!!}, limit=$allowed).",
                    surfaceBounds, board
                )
            }

            val representatives = trayComponents.mapNotNull { component ->
                component.maxByOrNull { it.edgeSupport }
                    ?.takeIf { it.edgeSupport >= 0.85f }
            }.sortedBy { it.centerY }

            val rowTolerance = max(6f, boardMeanRadius * 0.90f)
            val rows = mutableListOf<MutableList<CryptoHexEdgeCandidate>>()
            representatives.forEach { candidate ->
                val row = rows
                    .mapIndexedNotNull { index, members ->
                        val medianY = members.map { it.centerY }.sorted()[members.size / 2]
                        val delta = abs(candidate.centerY - medianY).toFloat()
                        if (delta <= rowTolerance) index to delta else null
                    }
                    .minByOrNull { it.second }?.first
                if (row == null) rows += mutableListOf(candidate)
                else rows[row] += candidate
            }
            val plausibleRows = rows.filter { it.size >= MIN_TRAY_OBJECTS }
            if (plausibleRows.size != 1 || plausibleRows.single().size != MIN_TRAY_OBJECTS) {
                val counts = plausibleRows.joinToString(",") { it.size.toString() }
                return unknown(
                    "Permukaan papan terpisah, tetapi baris tray belum membuktikan tepat tiga objek; " +
                        "jumlah klaster=[" + counts + "], kandidatTray=" + trayPool.size +
                        ", representatif=" + representatives.size + ", boardSurface=(" +
                        surfaceBounds.left + "," + surfaceBounds.top + "," +
                        surfaceBounds.right + "," + surfaceBounds.bottom + ").",
                    surfaceBounds, board
                )
            }

            val objects = plausibleRows.single().sortedBy { it.centerX }
            // A moving track is only contradictory when its latest observed
            // contour is geometrically compatible with, and substantially
            // overlaps, a detected tray candidate. Proximity alone is not
            // evidence of identity: small board/UI edge fragments often pass
            // near the tray in the original gameplay capture.
            fun trackOverlapsSlot(trackCandidate: CryptoHexEdgeCandidate, slotCandidate: CryptoHexEdgeCandidate): Boolean {
                val ratioX = max(trackCandidate.radiusX, slotCandidate.radiusX).toFloat() /
                    min(trackCandidate.radiusX, slotCandidate.radiusX).coerceAtLeast(1)
                val ratioY = max(trackCandidate.radiusY, slotCandidate.radiusY).toFloat() /
                    min(trackCandidate.radiusY, slotCandidate.radiusY).coerceAtLeast(1)
                if (ratioX > 1.35f || ratioY > 1.35f) return false

                val left = max(
                    trackCandidate.centerX - trackCandidate.radiusX,
                    slotCandidate.centerX - slotCandidate.radiusX
                )
                val top = max(
                    trackCandidate.centerY - trackCandidate.radiusY,
                    slotCandidate.centerY - slotCandidate.radiusY
                )
                val right = min(
                    trackCandidate.centerX + trackCandidate.radiusX + 1,
                    slotCandidate.centerX + slotCandidate.radiusX + 1
                )
                val bottom = min(
                    trackCandidate.centerY + trackCandidate.radiusY + 1,
                    slotCandidate.centerY + slotCandidate.radiusY + 1
                )
                val intersection = (right - left).coerceAtLeast(0) *
                    (bottom - top).coerceAtLeast(0)
                val trackArea = (2 * trackCandidate.radiusX + 1) *
                    (2 * trackCandidate.radiusY + 1)
                val slotArea = (2 * slotCandidate.radiusX + 1) *
                    (2 * slotCandidate.radiusY + 1)
                val smallerArea = min(trackArea, slotArea).coerceAtLeast(1)
                val overlapOfSmaller = intersection.toFloat() / smallerArea.toFloat()
                return overlapOfSmaller >= 0.55f
            }

            val movingConflict = objects.any { slotCandidate ->
                movingTracks.any { track ->
                    val last = track.observations.lastOrNull()
                    if (last == null || last.first != scan.frameId ||
                        track.centerDisplacement <= max(4f, boardMeanRadius * 1.50f) ||
                        last.second.edgeSupport < 0.70f
                    ) {
                        false
                    } else {
                        trackOverlapsSlot(last.second, slotCandidate)
                    }
                }
            }
            if (movingConflict) {
                return unknown(
                    "Kandidat slot beririsan dengan track bergerak pada frame terbaru; bukti tray ambigu.",
                    surfaceBounds, board
                )
            }
            val averageY = objects.map { it.centerY }.average()
            if (objects.any { abs(it.centerY - averageY) > rowTolerance }) {
                return unknown("Tiga kandidat tray tidak sejajar secara vertikal.", surfaceBounds, board)
            }
            val slotRadius = objects.map { it.radiusX }.sorted()[objects.size / 2]
            val spacing = objects.zipWithNext().map { (left, right) -> right.centerX - left.centerX }
            if (spacing.any { it < slotRadius * 1.5f || it > slotRadius * 5.0f }) {
                return unknown(
                    "Jarak antar-slot tray tidak konsisten; spacing=" + spacing.joinToString(",") + ".",
                    surfaceBounds, board
                )
            }
            val slotBounds = objects.mapIndexed { index, candidate ->
                index to PixelRect(
                    candidate.centerX - candidate.radiusX,
                    candidate.centerY - candidate.radiusY,
                    candidate.centerX + candidate.radiusX + 1,
                    candidate.centerY + candidate.radiusY + 1
                )
            }.toMap()
            if (slotBounds.values.toList().zipWithNext().any { (left, right) ->
                    left.right > right.left || left.top < surfaceBounds.bottom
                }
            ) return unknown("Batas tiga slot tidak terpisah atau masih memotong papan.", surfaceBounds, board)

            return CryptoHexLatticeResult(
                CryptoHexLatticeStatus.VALID, scan.frameId, scan.width, scan.height,
                surfaceBounds, board, slotBounds,
                "Permukaan papan dan tepat tiga slot dibuktikan dari kandidat frame terbaru."
            )
        }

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
