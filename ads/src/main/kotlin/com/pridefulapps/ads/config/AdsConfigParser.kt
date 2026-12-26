package com.pridefulapps.ads.config

import com.pridefulapps.ads.AdFormat
import org.json.JSONException
import org.json.JSONObject

/** Turns the Remote Config JSON into a valid [AdsConfig]. A bad value falls back to the built-in one. */
internal class AdsConfigParser(
    private val defaults: AdsConfig,
    private val useTestIds: Boolean,
    private val warn: (String) -> Unit,
) {
    fun parse(json: String?): AdsConfig {
        if (json.isNullOrBlank()) return parse(emptyMap())
        val values = try {
            JSONObject(json).toMap()
        } catch (e: JSONException) {
            warn("Ads config is not valid JSON, using built-in values: ${e.message}")
            emptyMap()
        }
        return parse(values)
    }

    fun parse(values: Map<String, Any?>): AdsConfig {
        val limits = defaults.limits
        val remoteIds = values.readMap(IDS).readIds()
        val remoteScreens = values.readMap(SCREENS)
        return AdsConfig(
            enabled = values.readBoolean(STATUS, defaults.enabled),
            ids = AdFormat.entries.associateWith { (remoteIds[it] ?: defaults.idFor(it).trim()).orTestId(it) },
            screenIds = defaults.screenIds.mapValues { (_, ids) ->
                ids.mapValues { (format, id) -> id.trim().orTestId(format) }
            },
            remoteScreenIds = remoteScreens.keys.map { it.toString() }
                .associateWith { name ->
                    remoteScreens.readMap(name).readIds().mapValues { (format, id) -> id.orTestId(format) }
                }
                .filterValues { it.isNotEmpty() },
            remotelyOff = remoteIds.filterValues { it.isEmpty() }.keys,
            useTestIds = useTestIds,
            nativeReloadOnClick = values.readBoolean(NATIVE_RELOAD, defaults.nativeReloadOnClick),
            splashAdFormat = values.readSplashFormat(),
            limits = AdLimits(
                interstitialEveryActions = values.readInt(EVERY_ACTIONS, limits.interstitialEveryActions),
                interstitialGapSeconds = values.readInt(GAP, limits.interstitialGapSeconds),
                interstitialSessionLimit = values.readInt(SESSION_LIMIT, limits.interstitialSessionLimit),
                loadTimeoutSeconds = values.readInt(LOAD_TIMEOUT, limits.loadTimeoutSeconds),
                appOpenMinAwaySeconds = values.readInt(MIN_AWAY, limits.appOpenMinAwaySeconds),
            ).clamped(),
        )
    }

    private fun String.orTestId(format: AdFormat) =
        if (useTestIds && isNotEmpty()) TestAdIds.forFormat(format) else this

    /** The formats with an ID, or with "" for off. A missing or broken one is left out. */
    private fun Map<*, *>.readIds(): Map<AdFormat, String> = AdFormat.entries.mapNotNull { format ->
        val value = this[format.key]?.toString() ?: return@mapNotNull null
        val id = cleanAdUnitId(value)
        if (id == null) warn("'${format.key}' in the ads config is not an ad unit ID, so it is ignored")
        id?.let { format to it }
    }.toMap()

    private fun Map<*, *>.readMap(key: String): Map<*, *> = this[key] as? Map<*, *> ?: emptyMap<String, Any?>()

    private fun Map<*, *>.readInt(key: String, default: Int): Int = when (val value = this[key]) {
        null -> default
        is Number -> value.toLong().coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
        else -> value.toString().trim().toIntOrNull()
            ?: default.also { warn("'$key' in the ads config is not a number") }
    }

    private fun Map<*, *>.readBoolean(key: String, default: Boolean): Boolean =
        when (this[key]?.toString()?.trim()?.lowercase()) {
            null -> default
            "true", "on", "1" -> true
            "false", "off", "0" -> false
            else -> default.also { warn("'$key' in the ads config is not true or false") }
        }

    private fun Map<*, *>.readSplashFormat(): AdFormat {
        val value = this[SPLASH_AD_TYPE]?.toString()?.trim().orEmpty()
        return when (value.uppercase()) {
            "IS" -> AdFormat.INTERSTITIAL
            "AOS", "" -> AdFormat.APP_OPEN
            else -> AdFormat.APP_OPEN.also {
                warn("'$SPLASH_AD_TYPE' in the ads config is not IS or AOS, so it is app open")
            }
        }
    }

    private fun JSONObject.toMap(): Map<String, Any?> = keys().asSequence().associateWith { key ->
        when (val value = get(key)) {
            JSONObject.NULL -> null
            is JSONObject -> value.toMap()
            else -> value
        }
    }

    internal companion object {
        const val STATUS = "status"
        const val IDS = "ids"
        const val SCREENS = "screens"
        const val EVERY_ACTIONS = "interstitial_every_actions"
        const val GAP = "interstitial_gap_seconds"
        const val SESSION_LIMIT = "interstitial_session_limit"
        const val LOAD_TIMEOUT = "load_timeout_seconds"
        const val MIN_AWAY = "app_open_min_away_seconds"
        const val NATIVE_RELOAD = "native_reload_on_click"
        const val SPLASH_AD_TYPE = "splash_ad_type"
    }
}
