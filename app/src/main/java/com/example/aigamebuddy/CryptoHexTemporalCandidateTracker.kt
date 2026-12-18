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
        // Remove candidates explained by persistent geometry, then associate
        // residual same-sized shapes across adjacent frames even when their
        // centers move. This is how moving tile edges are separated from the
        // fixed board lattice; spatially stationary leftovers are not called moving.
        val residualByFrame = ordered.map { scan ->
            scan.frameId to scan.candidates.filter { candidate ->
                persistentClusters.none { stable ->
                    val reference = stable.observations.map { it.second }
                    val cx = reference.map { it.centerX }.sorted()[reference.size / 2]
                    val cy = reference.map { it.centerY }.sorted()[reference.size / 2]
                    val radius = reference.map { it.radiusX }.sorted()[reference.size / 2]
                    val tolerance = max(3f, radius * 0.45f)
                    val dx = (candidate.centerX - cx).toFloat()
                    val dy = (candidate.centerY - cy).toFloat()
                    val ratio = max(radius, candidate.radiusX).toFloat() /
                        min(radius, candidate.radiusX).coerceAtLeast(1)
                    ratio <= 1.4f && sqrt(dx * dx + dy * dy) <= tolerance
                }
            }
        }
        val movingClusters = mutableListOf<Cluster>()
        residualByFrame.forEach { (frameId, residuals) ->
            val used = mutableSetOf<Int>()
            residuals.forEach { candidate ->
                val match = movingClusters.indices
                    .filter { index ->
                        index !in used && movingClusters[index].observations.last().first < frameId &&
                            movingClusters[index].observations.none { it.first == frameId }
                    }
                    .mapNotNull { index ->
                        val previous = movingClusters[index].observations.last().second
                        val ratio = max(previous.radiusX, candidate.radiusX).toFloat() /
                            min(previous.radiusX, candidate.radiusX).coerceAtLeast(1)
                        val dx = (previous.centerX - candidate.centerX).toFloat()
                        val dy = (previous.centerY - candidate.centerY).toFloat()
                        val distance = sqrt(dx * dx + dy * dy)
                        if (ratio <= 1.4f && distance > max(3f, previous.radiusX * 0.45f) &&
                            distance <= min(width, height) * 0.35f
                        ) index to distance else null
                    }
                    .minByOrNull { it.second }?.first
                if (match == null) {
                    movingClusters += Cluster(mutableListOf(frameId to candidate))
                    used += movingClusters.lastIndex
                } else {
                    movingClusters[match].observations += frameId to candidate
                    used += match
                }
            }
        }
        val confirmedMovingClusters = movingClusters.filter { it.observations.size >= 2 }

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
        val moving = confirmedMovingClusters.map { cluster ->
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
            confirmedMovingClusters.sumOf { it.observations.size }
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
