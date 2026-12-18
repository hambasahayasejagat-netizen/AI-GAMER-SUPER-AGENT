package com.example.aigamebuddy

import android.graphics.Bitmap
import java.util.ArrayDeque

/** In-memory read-only observer; never loads calibration or emits input. */
class CryptoHexPassiveFrameObserver {
    companion object { private const val WINDOW_SIZE = 3 }
    private val scans = ArrayDeque<CryptoHexEdgeScan>()

    @Synchronized
    fun observe(frameId: Long, bitmap: Bitmap): CryptoHexLatticeResult {
        fun unknown(reason: String) = CryptoHexLatticeResult(
            CryptoHexLatticeStatus.UNKNOWN, frameId,
            if (bitmap.isRecycled) 0 else bitmap.width,
            if (bitmap.isRecycled) 0 else bitmap.height,
            null, emptyList(), emptyMap(), reason
        )
        if (bitmap.isRecycled || bitmap.width < 48 || bitmap.height < 48 || frameId <= 0L) {
            reset()
            return unknown("Frame pasif tidak valid atau sudah dilepas.")
        }
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        return try {
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            val scan = CryptoHexHexEdgeCandidateExtractor.extract(frameId, width, height, pixels)
            pixels.fill(0)
            if (scans.isNotEmpty()) {
                val latest = scans.peekLast()
                if (frameId <= latest.frameId || width != latest.width || height != latest.height) {
                    reset()
                    return unknown("Urutan ID atau dimensi berubah; jendela temporal direset.")
                }
            }
            scans.addLast(scan)
            while (scans.size > WINDOW_SIZE) scans.removeFirst()
            if (scans.size < WINDOW_SIZE) return unknown("Menunggu tiga frame terbaru.")
            val result = CryptoHexHexLatticeGrouper.groupAcrossFrames(scans.toList()).lattice
            if (result.status == CryptoHexLatticeStatus.VALID && result.slotBounds.keys != setOf(0, 1, 2))
                unknown("Hasil temporal tidak membuktikan tepat tiga slot.") else result
        } catch (_: Exception) {
            pixels.fill(0)
            reset()
            unknown("Pemrosesan frame gagal; status diturunkan menjadi UNKNOWN.")
        }
    }

    @Synchronized fun reset() { scans.clear() }
    @Synchronized fun bufferedFrameCount(): Int = scans.size
}
