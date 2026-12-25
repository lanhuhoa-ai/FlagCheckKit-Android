package com.flagcheck.kit

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext

/**
 * The whole public surface of the SDK.
 *
 * ```kotlin
 * FlagCheckAgent.configure(apiKey = "fc_live_...", theme = FlagCheckTheme.AutoMatchParentApp)
 * FlagCheckAgent.present(activity, matchContext) { reply -> chatInput.setText(reply) }
 * ```
 */
object FlagCheckAgent {
    const val SDK_VERSION = "1.0.0"

    internal class Configuration(
        val apiKey: String,
        val theme: FlagCheckTheme,
        val options: FlagCheckOptions,
        /** From saved settings: force light or dark, and the corner radius, for the auto and FlagCheck themes. */
        val forceDark: Boolean? = null,
        val radius: Int = 20,
    ) {
        /** This configuration with the partner's saved settings laid over it. */
        fun applyingSavedSettings(): Configuration {
            val saved = RemoteConfigStore.current
            if (!options.usesSavedSettings || saved == null || !saved.saved) return this
            val newOptions = options.copy(
                agentTitle = saved.agentTitle ?: options.agentTitle,
                appVibe = saved.appVibe ?: options.appVibe,
                showsPoweredBy = saved.showsPoweredBy,
            )
            val newTheme: FlagCheckTheme = when {
                saved.mode == "custom" && saved.accent != null ->
                    FlagCheckTheme.Custom(saved.accent, saved.background, saved.surface, saved.dark, saved.cornerRadius)
                saved.mode == "flagcheck" -> FlagCheckTheme.FlagCheck
                else -> FlagCheckTheme.AutoMatchParentApp
            }
            return Configuration(apiKey, newTheme, newOptions, saved.dark, saved.cornerRadius)
        }
    }

    /** One presentation in flight. Held in memory only; nothing here is written to disk. */
    internal class Session(
        /** The configuration in effect when the sheet was opened, saved settings included. */
        val config: Configuration,
        val match: FlagCheckMatchContext,
        val theme: ResolvedTheme,
        val onInsertReply: (String) -> Unit,
        val onEvent: (FlagCheckEvent) -> Unit,
    )

    @Volatile
    internal var configuration: Configuration? = null

    @Volatile
    internal var session: Session? = null

    /** Call once, for example in `Application.onCreate`. */
    @JvmStatic
    @JvmOverloads
    fun configure(
        apiKey: String,
        theme: FlagCheckTheme = FlagCheckTheme.AutoMatchParentApp,
        options: FlagCheckOptions = FlagCheckOptions(),
    ) {
        if (configuration?.apiKey != apiKey) RemoteConfigStore.reset()
        configuration = Configuration(apiKey, theme, options)
    }

    /**
     * Same as [configure], and also loads the settings saved in the FlagCheck builder straight away,
     * so they are ready before the agent is first opened. Recommended.
     */
    @JvmStatic
    @JvmOverloads
    fun configure(
        context: Context,
        apiKey: String,
        theme: FlagCheckTheme = FlagCheckTheme.AutoMatchParentApp,
        options: FlagCheckOptions = FlagCheckOptions(),
    ) {
        configure(apiKey, theme, options)
        prepare(context)
    }

    /** Loads cached saved settings and refreshes them in the background. Safe to call often. */
    internal fun prepare(context: Context): Configuration? {
        val config = configuration ?: return null
        if (config.options.usesSavedSettings) RemoteConfigStore.start(context, config)
        return config.applyingSavedSettings()
    }

    /**
     * Presents the agent as a sheet over [activity]. Call on the main thread.
     *
     * @param onInsertReply called on the main thread with the reply the member chose. Put it in your
     *   chat input field. The sheet closes itself right after.
     * @param onEvent optional, content-free lifecycle events for your own analytics.
     */
    @JvmStatic
    @JvmOverloads
    fun present(
        activity: Activity,
        matchContext: FlagCheckMatchContext,
        onEvent: (FlagCheckEvent) -> Unit = {},
        onInsertReply: (String) -> Unit,
    ) {
        val config = checkNotNull(prepare(activity)) { "Call FlagCheckAgent.configure(apiKey) before present()." }
        session = Session(config, matchContext, ThemeResolver.fromContext(config.theme, activity, config.forceDark, config.radius), onInsertReply, onEvent)
        activity.startActivity(Intent(activity, FlagCheckAgentActivity::class.java))
    }
}

/**
 * Compose entry point: the agent's content, themed from your `MaterialTheme` when the configured theme
 * is [FlagCheckTheme.AutoMatchParentApp]. Put it inside your own `ModalBottomSheet` or `Dialog`.
 *
 * @param onClose called when the member closes the agent or after a reply is inserted. Hide your sheet here.
 */
@Composable
fun FlagCheckAgentSheet(
    matchContext: FlagCheckMatchContext,
    onInsertReply: (String) -> Unit,
    onClose: () -> Unit,
    onEvent: (FlagCheckEvent) -> Unit = {},
) {
    val context: Context = LocalContext.current
    val config = remember { FlagCheckAgent.prepare(context) }
    if (config == null) {
        androidx.compose.material3.Text("FlagCheckAgent.configure(apiKey) has not been called.")
        return
    }
    val scope = rememberCoroutineScope()
    val controller = remember(matchContext) {
        AgentController(context, scope, config.apiKey, config.options, matchContext, onEvent)
    }
    DisposableEffect(controller) {
        onEvent(FlagCheckEvent.Presented)
        controller.begin()
        onDispose { onEvent(FlagCheckEvent.Dismissed) }
    }
    AgentScreen(
        controller = controller,
        theme = ThemeResolver.fromCompose(config.theme, config.radius),
        title = config.options.agentTitle,
        matchName = matchContext.matchFirstName,
        showsPoweredBy = config.options.showsPoweredBy,
        onInsertReply = { reply ->
            onInsertReply(reply.text)
            onEvent(FlagCheckEvent.ReplyInserted(reply.style))
            onClose()
        },
        onClose = onClose,
    )
}
