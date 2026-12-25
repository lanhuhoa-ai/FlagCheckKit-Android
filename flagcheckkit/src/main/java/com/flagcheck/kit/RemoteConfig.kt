package com.flagcheck.kit

import android.content.Context
import android.graphics.Color
import org.json.JSONObject
import kotlin.concurrent.thread

/** Look and wording saved in the FlagCheck builder. Lets a partner restyle the agent without an app update. */
internal data class RemoteConfig(
    /** "auto", "flagcheck" or "custom". */
    val mode: String,
    val accent: Int?,
    val background: Int?,
    val surface: Int?,
    /** "system", "light" or "dark". */
    val colorScheme: String,
    val cornerRadius: Int,
    val agentTitle: String?,
    val appVibe: String?,
    val showsPoweredBy: Boolean,
    /** False until the partner has saved settings at least once. Unsaved settings never override code. */
    val saved: Boolean,
) {
    /** `true` forces dark, `false` forces light, null follows the host app. */
    val dark: Boolean? get() = when (colorScheme) {
        "dark" -> true
        "light" -> false
        else -> null
    }

    companion object {
        fun parse(json: String): RemoteConfig? = runCatching {
            val root = JSONObject(json)
            val theme = root.getJSONObject("theme")
            RemoteConfig(
                mode = theme.optString("mode", "auto"),
                accent = theme.colorOrNull("accent"),
                background = theme.colorOrNull("background"),
                surface = theme.colorOrNull("surface"),
                colorScheme = theme.optString("color_scheme", "system"),
                cornerRadius = theme.optInt("corner_radius", 20).coerceIn(0, 28),
                agentTitle = root.textOrNull("agent_title"),
                appVibe = root.textOrNull("app_vibe"),
                showsPoweredBy = root.optBoolean("shows_powered_by", true),
                saved = root.textOrNull("updated_at") != null,
            )
        }.getOrNull()

        /** "#RRGGBB" to an ARGB int, or null for anything else. */
        fun parseHex(value: String?): Int? {
            if (value == null || !Regex("^#[0-9a-fA-F]{6}$").matches(value)) return null
            return runCatching { Color.parseColor(value) }.getOrNull()
        }

        private fun JSONObject.textOrNull(key: String): String? =
            if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

        private fun JSONObject.colorOrNull(key: String): Int? = parseHex(textOrNull(key))
    }
}

/**
 * Keeps the last settings fetched, in memory and in SharedPreferences, so the sheet opens instantly and
 * offline. The settings contain colors and labels only, nothing personal.
 */
internal object RemoteConfigStore {
    private const val PREFS = "com.flagcheck.kit"
    private const val KEY = "remoteConfig.v1"

    @Volatile
    var current: RemoteConfig? = null
        private set

    @Volatile
    private var refreshedFor: String? = null

    /** Loads the cached settings, then refreshes them in the background once per API key per process. */
    fun start(context: Context, config: FlagCheckAgent.Configuration) {
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (current == null) current = prefs.getString(KEY, null)?.let(RemoteConfig::parse)
        if (refreshedFor == config.apiKey) return
        refreshedFor = config.apiKey
        thread(name = "flagcheck-config", isDaemon = true) {
            // A failed fetch is fine: the cached or coded settings stay in use.
            val json = runCatching {
                ApiClient(config.options.baseUrl, config.apiKey, appContext.packageName).fetchConfigBlocking()
            }.getOrNull() ?: return@thread
            val fresh = RemoteConfig.parse(json) ?: return@thread
            current = fresh
            prefs.edit().putString(KEY, json).apply()
        }
    }

    fun reset() {
        current = null
        refreshedFor = null
    }
}
