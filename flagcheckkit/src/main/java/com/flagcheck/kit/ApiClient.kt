package com.flagcheck.kit

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** What is sent. Note what is absent: the match's name and any identifier for the member. */
internal data class AnalyzeRequest(
    val statedIntent: String?,
    val profilePrompts: List<FlagCheckProfilePrompt>,
    val messages: List<Pair<String, String>>,
    val screenshotJpeg: ByteArray?,
    val appVibe: String?,
) {
    fun toJson(): String {
        val context = JSONObject()
        if (!statedIntent.isNullOrEmpty()) context.put("stated_intent", statedIntent)
        context.put("profile_prompts", JSONArray().apply {
            profilePrompts.forEach { put(JSONObject().put("prompt", it.prompt).put("answer", it.answer)) }
        })
        context.put("recent_messages", JSONArray().apply {
            messages.forEach { (sender, text) -> put(JSONObject().put("sender", sender).put("text", text)) }
        })
        if (screenshotJpeg != null) context.put("screenshot_base64", Base64.encodeToString(screenshotJpeg, Base64.NO_WRAP))
        val root = JSONObject().put("match_context", context)
        if (!appVibe.isNullOrEmpty()) root.put("app_vibe", appVibe)
        return root.toString()
    }

    companion object {
        const val MAX_MESSAGES = 60
        const val MAX_MESSAGE_CHARS = 2000

        /** Only the most recent messages that fit in this many characters are sent. */
        const val MAX_CONVERSATION_CHARS = 8000

        /** Walks back from the newest message and keeps as many as fit. The newest one is always kept. */
        fun keepMostRecent(messages: List<Pair<String, String>>, maxChars: Int = MAX_CONVERSATION_CHARS): List<Pair<String, String>> {
            var total = 0
            var start = messages.size
            for (i in messages.indices.reversed()) {
                total += messages[i].second.length
                if (total > maxChars && start < messages.size) break
                start = i
            }
            return messages.subList(start, messages.size)
        }
        const val MAX_PROMPTS = 10
        const val MAX_PROMPT_CHARS = 600
        const val MAX_INTENT_CHARS = 120
    }
}

internal object ResultParser {
    fun parse(json: String): FlagCheckResult {
        val root = JSONObject(json)
        val pulse = root.getJSONObject("compatibility_pulse")
        val consistency = root.getJSONObject("profile_vs_chat_consistency")
        return FlagCheckResult(
            compatibilityPulse = FlagCheckResult.Pulse(pulse.getInt("score"), pulse.getString("headline")),
            greenFlags = root.optJSONArray("green_flags").objects().map {
                FlagCheckResult.GreenFlag(it.getString("title"), it.getString("evidence_quote"), it.getString("why_it_matters"))
            },
            yellowOrRedFlags = root.optJSONArray("yellow_or_red_flags").objects().map {
                FlagCheckResult.CautionFlag(it.getString("severity"), it.getString("category"), it.getString("evidence_quote"), it.getString("explanation"))
            },
            profileVsChatConsistency = FlagCheckResult.Consistency(
                statedIntent = consistency.stringOrNull("stated_intent"),
                alignment = consistency.getString("alignment"),
                summary = consistency.getString("summary"),
            ),
            intentionalReplySuggestions = root.getJSONArray("intentional_reply_suggestions").objects().map {
                FlagCheckResult.Reply(it.getString("style"), it.getString("text"))
            },
            safetyNote = root.stringOrNull("safety_note"),
        )
    }

    fun errorCode(json: String, status: Int): String =
        runCatching { JSONObject(json).getJSONObject("error").getString("code") }.getOrDefault("http_$status")

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }

    private fun JSONObject.stringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }
}

internal class ApiClient(
    private val baseUrl: String,
    private val apiKey: String,
    private val appId: String,
) {
    /** The partner's saved look and wording, as raw JSON. Call off the main thread. */
    fun fetchConfigBlocking(): String {
        val connection = (URL(baseUrl.trimEnd('/') + "/v1/config").openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.useCaches = false
            connection.setRequestProperty("X-Partner-API-Key", apiKey)
            connection.setRequestProperty("X-FlagCheck-App-Id", appId)
            connection.setRequestProperty("X-FlagCheck-SDK", "android/${FlagCheckAgent.SDK_VERSION}")
            if (connection.responseCode != 200) throw IOException("config unavailable")
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    suspend fun analyze(request: AnalyzeRequest): FlagCheckResult = withContext(Dispatchers.IO) {
        val connection = (URL(baseUrl.trimEnd('/') + "/v1/agent/analyze").openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 20_000
            connection.readTimeout = 75_000
            connection.doOutput = true
            connection.useCaches = false
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("X-Partner-API-Key", apiKey)
            connection.setRequestProperty("X-FlagCheck-App-Id", appId)
            connection.setRequestProperty("X-FlagCheck-SDK", "android/${FlagCheckAgent.SDK_VERSION}")

            val status: Int
            val body: String
            try {
                connection.outputStream.use { it.write(request.toJson().toByteArray(Charsets.UTF_8)) }
                status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            } catch (e: IOException) {
                throw FlagCheckException("offline")
            }

            if (status != 200) throw FlagCheckException(ResultParser.errorCode(body, status), status)
            try {
                ResultParser.parse(body)
            } catch (e: Exception) {
                throw FlagCheckException("bad_response", status)
            }
        } finally {
            connection.disconnect()
        }
    }
}
