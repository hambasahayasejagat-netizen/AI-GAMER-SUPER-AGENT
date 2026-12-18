package com.example.aigamebuddy

import android.graphics.Bitmap
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicLong

/** Public passive result intentionally contains no coordinates or bounds. */
data class CryptoHexPassiveObservationSnapshot(
    val frameId: Long,
    val width: Int,
    val height: Int,
    val status: CryptoHexLatticeStatus,
    val slotCount: Int,
    val reason: String
)

/** In-memory read-only observer; never loads calibration or emits input. */
class CryptoHexPassiveFrameObserver {
    companion object {
        private const val WINDOW_SIZE = 3
        private const val MAX_FRAME_PIXELS = 4_194_304L
    }
    private val scans = ArrayDeque<CryptoHexEdgeScan>()
    private val resetEpoch = AtomicLong(0L)
    private var observedEpoch = 0L

    private fun applyPendingReset() {
        val currentEpoch = resetEpoch.get()
        if (currentEpoch != observedEpoch) {
            scans.clear()
            observedEpoch = currentEpoch
        }
    }

    @Synchronized
    fun observe(frameId: Long, bitmap: Bitmap): CryptoHexPassiveObservationSnapshot {
        applyPendingReset()
        if (bitmap.isRecycled || bitmap.width < 48 || bitmap.height < 48 || frameId <= 0L) {
            reset()
            return unknown(frameId, 0, 0, "Frame pasif tidak valid atau sudah dilepas.")
        }
        val width = bitmap.width
        val height = bitmap.height
        val pixelCount = width.toLong() * height.toLong()
        if (pixelCount > MAX_FRAME_PIXELS) {
            reset()
            return unknown(frameId, width, height, "Dimensi frame melebihi batas pemrosesan pasif.")
        }
        val pixels = IntArray(pixelCount.toInt())
        return try {
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            observePixels(frameId, width, height, pixels)
        } catch (_: Exception) {
            reset()
            unknown(frameId, width, height, "Pemrosesan frame gagal; status diturunkan menjadi UNKNOWN.")
        } finally {
            pixels.fill(0)
        }
    }

    @Synchronized
    fun observePixels(frameId: Long, width: Int, height: Int, argb: IntArray): CryptoHexPassiveObservationSnapshot {
        applyPendingReset()
        val pixelCount = width.toLong() * height.toLong()
        if (frameId <= 0L || width < 48 || height < 48 || pixelCount > MAX_FRAME_PIXELS ||
            pixelCount != argb.size.toLong()
        ) {
            reset()
            return unknown(frameId, width, height, "Identitas, dimensi, atau buffer frame tidak valid.")
        }
        return try {
            val scan = CryptoHexHexEdgeCandidateExtractor.extract(frameId, width, height, argb)
            if (scans.isNotEmpty()) {
                val latest = scans.last()
                if (frameId <= latest.frameId || width != latest.width || height != latest.height) {
                    reset()
                    return unknown(frameId, width, height, "Urutan ID atau dimensi berubah; jendela temporal direset.")
                }
            }
            scans.addLast(scan)
            while (scans.size > WINDOW_SIZE) scans.removeFirst()
            if (scans.size < WINDOW_SIZE) {
                return unknown(frameId, width, height, "Menunggu tiga frame terbaru.")
            }
            val lattice = CryptoHexHexLatticeGrouper.groupAcrossFrames(scans.toList()).lattice
            if (lattice.status == CryptoHexLatticeStatus.VALID && lattice.slotBounds.keys == setOf(0, 1, 2)) {
                CryptoHexPassiveObservationSnapshot(
                    lattice.frameId, lattice.frameWidth, lattice.frameHeight,
                    CryptoHexLatticeStatus.VALID, 3, lattice.reason
                )
            } else {
                unknown(frameId, width, height, lattice.reason)
            }
        } catch (_: Exception) {
            reset()
            unknown(frameId, width, height, "Pemrosesan frame gagal; status diturunkan menjadi UNKNOWN.")
        }
    }

    private fun unknown(frameId: Long, width: Int, height: Int, reason: String) =
        CryptoHexPassiveObservationSnapshot(
            frameId, width, height, CryptoHexLatticeStatus.UNKNOWN, 0, reason
        )

    /**
     * Emergency reset is deliberately lock-free: STOP must never wait behind
     * an expensive synchronized frame extraction. The next observer call
     * applies the epoch and clears the temporal window on its own worker.
     */
    fun reset() { resetEpoch.incrementAndGet() }

    @Synchronized fun bufferedFrameCount(): Int {
        applyPendingReset()
        return scans.size
    }
}
