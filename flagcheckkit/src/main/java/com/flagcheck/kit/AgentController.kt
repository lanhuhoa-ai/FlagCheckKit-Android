package com.flagcheck.kit

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal sealed interface AgentPhase {
    data object Consent : AgentPhase
    data class Working(val caption: String) : AgentPhase
    data class Done(val result: FlagCheckResult) : AgentPhase
    data class Failed(val message: String, val canRetry: Boolean) : AgentPhase
}

/** Runs one analysis: on-device scrubbing, screenshot redaction, then the API call. */
internal class AgentController(
    context: Context,
    private val scope: CoroutineScope,
    private val apiKey: String,
    private val options: FlagCheckOptions,
    private val match: FlagCheckMatchContext,
    private val onEvent: (FlagCheckEvent) -> Unit,
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("com.flagcheck.kit", Context.MODE_PRIVATE)
    private var job: Job? = null

    private val _phase = MutableStateFlow<AgentPhase>(
        if (options.showsConsentNotice && !prefs.getBoolean(CONSENT_KEY, false)) AgentPhase.Consent else AgentPhase.Working("Getting ready…"),
    )
    val phase: StateFlow<AgentPhase> = _phase

    fun begin() {
        if (_phase.value is AgentPhase.Working && job == null) start()
    }

    fun acceptConsent() {
        prefs.edit().putBoolean(CONSENT_KEY, true).apply()
        start()
    }

    fun retry() = start()

    private fun start() {
        job?.cancel()
        _phase.value = AgentPhase.Working("Protecting personal details…")
        job = scope.launch {
            try {
                val request = buildRequest()
                if (request.messages.isEmpty() && request.screenshotJpeg == null) throw FlagCheckException("nothing_to_analyze")
                _phase.value = AgentPhase.Working("Reading the conversation…")
                val result = ApiClient(options.baseUrl, apiKey, appContext.packageName).analyze(request)
                _phase.value = AgentPhase.Done(result)
                onEvent(FlagCheckEvent.AnalysisCompleted(result.compatibilityPulse.score))
            } catch (e: CancellationException) {
                throw e
            } catch (e: FlagCheckException) {
                _phase.value = AgentPhase.Failed(e.userMessage, e.isRetryable)
                onEvent(FlagCheckEvent.Failed(e.code))
            } catch (e: Exception) {
                _phase.value = AgentPhase.Failed(FlagCheckException("unknown").userMessage, true)
                onEvent(FlagCheckEvent.Failed("unknown"))
            }
        }
    }

    /** Scrubs identifiers from every piece of text on the device and applies the API's size limits. */
    private suspend fun buildRequest(): AnalyzeRequest {
        fun clean(text: String, limit: Int) = PrivacyShield.scrub(text.trim().take(limit))
        return AnalyzeRequest(
            statedIntent = match.statedIntent?.let { clean(it, AnalyzeRequest.MAX_INTENT_CHARS) },
            profilePrompts = match.profilePrompts.take(AnalyzeRequest.MAX_PROMPTS)
                .map { FlagCheckProfilePrompt(clean(it.prompt, AnalyzeRequest.MAX_PROMPT_CHARS), clean(it.answer, AnalyzeRequest.MAX_PROMPT_CHARS)) }
                .filter { it.answer.isNotEmpty() },
            messages = AnalyzeRequest.keepMostRecent(
                match.recentMessages.takeLast(AnalyzeRequest.MAX_MESSAGES)
                    .map { (if (it.sender == FlagCheckMessage.Sender.ME) "user" else "match") to clean(it.text, AnalyzeRequest.MAX_MESSAGE_CHARS) }
                    .filter { it.second.isNotEmpty() },
            ),
            screenshotJpeg = match.screenshot?.let { PrivacyShield.redact(it) },
            appVibe = options.appVibe?.take(200),
        )
    }

    private companion object {
        const val CONSENT_KEY = "aiConsent.v1"
    }
}
