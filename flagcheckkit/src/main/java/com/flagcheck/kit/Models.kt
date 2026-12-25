package com.flagcheck.kit

import android.graphics.Bitmap

/** Everything the agent needs about one match. Build it from data your app already has. */
data class FlagCheckMatchContext(
    /** Shown in the sheet's title only. It is never sent to the server or the AI model. */
    val matchFirstName: String? = null,
    /** The match's stated relationship goal, for example "Life partner". */
    val statedIntent: String? = null,
    val profilePrompts: List<FlagCheckProfilePrompt> = emptyList(),
    /** Oldest first. The most recent 60 are used. */
    val recentMessages: List<FlagCheckMessage> = emptyList(),
    /** Optional chat screenshot. Personal identifiers are blacked out on-device before upload. */
    val screenshot: Bitmap? = null,
)

data class FlagCheckProfilePrompt(val prompt: String, val answer: String)

data class FlagCheckMessage(val sender: Sender, val text: String) {
    enum class Sender {
        /** The member using your app. */
        ME,

        /** The person they matched with. */
        MATCH,
    }

    companion object {
        fun me(text: String) = FlagCheckMessage(Sender.ME, text)
        fun match(text: String) = FlagCheckMessage(Sender.MATCH, text)
    }
}

/** Optional settings. The defaults are right for most apps. */
data class FlagCheckOptions(
    /** Your FlagCheck API endpoint, without a trailing slash. */
    val baseUrl: String = "https://flagcheck-agent-api.lanhuhoa.workers.dev",
    /** A short description of your app's voice, used to tune reply suggestions. */
    val appVibe: String? = null,
    /** Title shown at the top of the sheet. */
    val agentTitle: String = "Relationship Agent",
    /** Show the built-in one-time AI processing notice. Turn off only if your onboarding already collects consent. */
    val showsConsentNotice: Boolean = true,
    val showsPoweredBy: Boolean = true,
    /**
     * Use the look and wording saved in the FlagCheck builder for your account. Saved settings override
     * the theme and options set in code, so you can restyle the agent without an app update.
     */
    val usesSavedSettings: Boolean = true,
)

/** Lifecycle events for your analytics. They never contain message or profile content. */
sealed interface FlagCheckEvent {
    data object Presented : FlagCheckEvent
    data class AnalysisCompleted(val compatibilityScore: Int) : FlagCheckEvent
    data class ReplyInserted(val style: String) : FlagCheckEvent
    data class Failed(val code: String) : FlagCheckEvent
    data object Dismissed : FlagCheckEvent
}

data class FlagCheckResult(
    val compatibilityPulse: Pulse,
    val greenFlags: List<GreenFlag>,
    val yellowOrRedFlags: List<CautionFlag>,
    val profileVsChatConsistency: Consistency,
    val intentionalReplySuggestions: List<Reply>,
    val safetyNote: String?,
) {
    data class Pulse(val score: Int, val headline: String)
    data class GreenFlag(val title: String, val evidenceQuote: String, val whyItMatters: String)
    data class CautionFlag(val severity: String, val category: String, val evidenceQuote: String, val explanation: String) {
        val isRed: Boolean get() = severity == "red"
    }

    /** [alignment] is "aligned", "mixed", "misaligned" or "not_enough_info". */
    data class Consistency(val statedIntent: String?, val alignment: String, val summary: String)
    data class Reply(val style: String, val text: String)
}

internal class FlagCheckException(val code: String, val status: Int = 0) : Exception(code) {
    /** Member-facing wording. Never exposes keys, quotas or partner configuration. */
    val userMessage: String
        get() = when (code) {
            "nothing_to_analyze" -> "There isn't a conversation to look at yet. Come back after you've exchanged a few messages."
            "redaction_failed" -> "We couldn't check that screenshot for personal details, so it was not sent."
            "offline" -> "You appear to be offline. Check your connection and try again."
            "content_declined" -> "This conversation couldn't be analyzed."
            "rate_limited", "upstream_busy", "upstream_timeout" -> "The agent is busy right now. Please try again in a moment."
            else -> "The agent isn't available right now. Please try again later."
        }

    val isRetryable: Boolean get() = code == "offline" || code == "rate_limited" || status >= 500
}
