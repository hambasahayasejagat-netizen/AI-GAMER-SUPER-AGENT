package com.example.aigamebuddy

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Versioned, device-local storage for fully validated Crypto Hex frame regions.
 *
 * This store deliberately does not invent coordinates or accept partial drafts.
 * A future visual detector may persist a result only after constructing a
 * CryptoHexFrameRegions candidate and passing isValidFor() against the actual
 * MediaProjection frame dimensions.
 */
object CryptoHexCalibrationStore {
    private const val PREFS_NAME = "crypto_hex_calibration"
    private const val KEY_REGIONS = "validated_regions_v1"
    private const val SCHEMA_VERSION = 2
    const val MAX_AGE_MS = 30L * 24L * 60L * 60L * 1000L

    fun save(
        context: Context,
        regions: CryptoHexFrameRegions,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (nowMs <= 0L || !regions.isValidFor(regions.calibratedFrameWidth, regions.calibratedFrameHeight)) {
            return false
        }
        return try {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_REGIONS, encode(regions, nowMs).toString())
                .commit()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Returns null for absent, malformed, outdated, or dimension-incompatible
     * calibration. Invalid data is never passed to the capture service.
     */
    fun load(
        context: Context,
        frameWidth: Int,
        frameHeight: Int,
        nowMs: Long = System.currentTimeMillis()
    ): CryptoHexFrameRegions? {
        if (frameWidth <= 0 || frameHeight <= 0) return null
        val raw = try {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_REGIONS, null)
        } catch (_: Exception) {
            null
        } ?: return null

        val json = try {
            JSONObject(raw)
        } catch (_: Exception) {
            clear(context)
            return null
        }
        val savedAtMs = json.optLong("savedAtMs", -1L)
        if (savedAtMs <= 0L || savedAtMs > nowMs || nowMs - savedAtMs > MAX_AGE_MS) {
            clear(context)
            return null
        }
        val regions = try {
            decode(json)
        } catch (_: Exception) {
            null
        } ?: run {
            clear(context)
            return null
        }

        if (!regions.isValidFor(frameWidth, frameHeight)) {
            clear(context)
            return null
        }
        return regions
    }

    fun clear(context: Context): Boolean = try {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_REGIONS)
            .commit()
    } catch (_: Exception) {
        false
    }

    private fun encode(regions: CryptoHexFrameRegions, savedAtMs: Long): JSONObject =
        JSONObject().apply {
            put("schemaVersion", SCHEMA_VERSION)
            put("savedAtMs", savedAtMs)
            put("calibrationId", regions.calibrationId)
            put("frameWidth", regions.calibratedFrameWidth)
            put("frameHeight", regions.calibratedFrameHeight)
            put("gameViewport", rect(regions.gameViewport))
            put("scoreHud", rect(regions.scoreHud))
            put("timerHud", rect(regions.timerHud))
            put("boardSearch", rect(regions.boardSearch))
            put("bottomSlotsSearch", rect(regions.bottomSlotsSearch))
            put("leftTileSlot", rect(regions.leftTileSlot))
            put("middleTileSlot", rect(regions.middleTileSlot))
            put("rightTileSlot", rect(regions.rightTileSlot))
            put("forbiddenZones", JSONArray().apply {
                regions.forbiddenZones.forEach { put(rect(it)) }
            })
        }

    private fun decode(json: JSONObject): CryptoHexFrameRegions? {
        if (json.optInt("schemaVersion", -1) != SCHEMA_VERSION) return null
        val forbidden = json.optJSONArray("forbiddenZones") ?: return null
        if (forbidden.length() == 0) return null
        val forbiddenRects = (0 until forbidden.length()).map { index ->
            forbidden.optJSONObject(index)?.let(::readRect) ?: return null
        }
        return CryptoHexFrameRegions(
            gameViewport = readRect(json.getJSONObject("gameViewport")),
            scoreHud = readRect(json.getJSONObject("scoreHud")),
            timerHud = readRect(json.getJSONObject("timerHud")),
            boardSearch = readRect(json.getJSONObject("boardSearch")),
            bottomSlotsSearch = readRect(json.getJSONObject("bottomSlotsSearch")),
            leftTileSlot = readRect(json.getJSONObject("leftTileSlot")),
            middleTileSlot = readRect(json.getJSONObject("middleTileSlot")),
            rightTileSlot = readRect(json.getJSONObject("rightTileSlot")),
            forbiddenZones = forbiddenRects,
            calibrationId = json.getString("calibrationId"),
            calibratedFrameWidth = json.getInt("frameWidth"),
            calibratedFrameHeight = json.getInt("frameHeight")
        )
    }

    private fun rect(value: NormalizedRect): JSONObject = JSONObject().apply {
        put("left", value.left.toDouble())
        put("top", value.top.toDouble())
        put("right", value.right.toDouble())
        put("bottom", value.bottom.toDouble())
    }

    private fun readRect(value: JSONObject): NormalizedRect = NormalizedRect(
        value.getDouble("left").toFloat(),
        value.getDouble("top").toFloat(),
        value.getDouble("right").toFloat(),
        value.getDouble("bottom").toFloat()
    )
}
