package com.example.aigamebuddy

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class CryptoHexTemporalStatus { VALID, UNKNOWN }

data class CryptoHexCandidateTrack(
    val observations: List<Pair<Long, CryptoHexEdgeCandidate>>,
    val centerDisplacement: Float
)

data class CryptoHexTemporalResult(
    val status: CryptoHexTemporalStatus,
    val frameIds: List<Long>,
    val frameWidth: Int,
    val frameHeight: Int,
    val persistentCandidates: List<CryptoHexEdgeCandidate>,
    val movingTracks: List<CryptoHexCandidateTrack>,
    val untrackedCandidates: Int,
    val reason: String
)

/**
 * Separates geometry that persists at the same screen position from candidate
 * edges that move between captured frames. This is a temporal filter only:
 * persistent candidates still require lattice grouping, HUD/viewport evidence,
 * exclusion validation and same-frame OCR before they can become calibration.
 */
object CryptoHexTemporalCandidateTracker {
    private data class Cluster(
        val observations: MutableList<Pair<Long, CryptoHexEdgeCandidate>>
    )

    fun analyze(scans: List<CryptoHexEdgeScan>): CryptoHexTemporalResult {
        fun unknown(reason: String) = CryptoHexTemporalResult(
            CryptoHexTemporalStatus.UNKNOWN,
            scans.map { it.frameId }, scans.firstOrNull()?.width ?: 0,
            scans.firstOrNull()?.height ?: 0, emptyList(), emptyList(), 0, reason
        )
        if (scans.size < 3) return unknown("Minimal tiga frame diperlukan untuk menguji kestabilan temporal.")
        val ordered = scans.sortedBy { it.frameId }
        val width = ordered.first().width
        val height = ordered.first().height
        if (ordered.any {
                it.frameId <= 0L || it.width != width || it.height != height ||
                    it.width <= 0 || it.height <= 0
            } || ordered.map { it.frameId }.distinct().size != ordered.size
        ) return unknown("Identitas frame atau dimensi bitmap tidak konsisten.")

        val clusters = mutableListOf<Cluster>()
        ordered.forEach { scan ->
            val usedClusters = mutableSetOf<Int>()
            scan.candidates.forEach { candidate ->
                if (candidate.centerX !in 0 until width || candidate.centerY !in 0 until height ||
                    candidate.radiusX < 4 || candidate.radiusY < 4 ||
                    !candidate.edgeSupport.isFinite() || candidate.edgeSupport < 0.58f
                ) return@forEach

                val match = clusters.indices
                    .filter { it !in usedClusters && clusters[it].observations.none { obs -> obs.first == scan.frameId } }
                    .mapNotNull { index ->
                        val reference = clusters[index].observations.last().second
                        val radiusRatio = max(reference.radiusX, candidate.radiusX).toFloat() /
                            min(reference.radiusX, candidate.radiusX).coerceAtLeast(1)
                        val tolerance = max(3f, min(reference.radiusX, candidate.radiusX) * 0.45f)
                        val dx = (reference.centerX - candidate.centerX).toFloat()
                        val dy = (reference.centerY - candidate.centerY).toFloat()
                        val distance = sqrt(dx * dx + dy * dy)
                        if (radiusRatio <= 1.4f && distance <= tolerance) index to distance else null
                    }
                    .minByOrNull { it.second }?.first

                if (match == null) {
                    clusters += Cluster(mutableListOf(scan.frameId to candidate))
                    usedClusters += clusters.lastIndex
                } else {
                    clusters[match].observations += scan.frameId to candidate
                    usedClusters += match
                }
            }
        }

        val requiredFrames = ceil(ordered.size * 0.67).toInt().coerceAtLeast(2)
        val persistentClusters = clusters.filter { it.observations.map { obs -> obs.first }.distinct().size >= requiredFrames }
        val movingClusters = clusters.filter { cluster ->
            val observations = cluster.observations
            if (observations.size < 2 || observations.size >= requiredFrames) return@filter false
            val xs = observations.map { it.second.centerX }
            val ys = observations.map { it.second.centerY }
            val displacement = sqrt(
                (xs.max() - xs.min()).toFloat().let { it * it } +
                    (ys.max() - ys.min()).toFloat().let { it * it }
            )
            displacement > max(3f, observations.map { it.second.radiusX }.average().toFloat() * 0.45f)
        }

        val persistent = persistentClusters.map { cluster ->
            val observations = cluster.observations.map { it.second }
            CryptoHexEdgeCandidate(
                centerX = observations.map { it.centerX }.sorted()[observations.size / 2],
                centerY = observations.map { it.centerY }.sorted()[observations.size / 2],
                radiusX = observations.map { it.radiusX }.sorted()[observations.size / 2],
                radiusY = observations.map { it.radiusY }.sorted()[observations.size / 2],
                edgeSupport = observations.map { it.edgeSupport }.average().toFloat()
            )
        }
        val moving = movingClusters.map { cluster ->
            val observations = cluster.observations
            val xs = observations.map { it.second.centerX }
            val ys = observations.map { it.second.centerY }
            val displacement = sqrt(
                (xs.max() - xs.min()).toFloat().let { it * it } +
                    (ys.max() - ys.min()).toFloat().let { it * it }
            )
            CryptoHexCandidateTrack(observations.toList(), displacement)
        }
        val trackedCount = persistentClusters.sumOf { it.observations.size } +
            movingClusters.sumOf { it.observations.size }
        val candidateCount = ordered.sumOf { it.candidates.size }
        if (persistent.isEmpty()) return unknown("Tidak ada kandidat geometri yang terbukti menetap lintas-frame.")
        return CryptoHexTemporalResult(
            CryptoHexTemporalStatus.VALID,
            ordered.map { it.frameId }, width, height, persistent, moving,
            (candidateCount - trackedCount).coerceAtLeast(0),
            "Kandidat menetap dan kandidat bergerak dipisahkan lintas-frame; hasil belum merupakan kalibrasi."
        )
    }
}
