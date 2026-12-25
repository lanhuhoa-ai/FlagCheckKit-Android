package com.flagcheck.kit

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/** The sheet shown by [FlagCheckAgent.present]. Not exported; only the SDK starts it. */
class FlagCheckAgentActivity : ComponentActivity() {
    /** Survives rotation, so a configuration change does not start (and bill) a second scan. */
    private class Retained(val scope: CoroutineScope, val controller: AgentController)

    private var retained: Retained? = null
    private var session: FlagCheckAgent.Session? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val current = FlagCheckAgent.session
        // After process death the in-memory session is gone, by design: nothing is persisted.
        if (current == null) {
            finish()
            return
        }
        val config = current.config
        session = current
        @Suppress("DEPRECATION")
        val state = (lastCustomNonConfigurationInstance as? Retained) ?: run {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            Retained(scope, AgentController(applicationContext, scope, config.apiKey, config.options, current.match, current.onEvent))
        }
        retained = state
        val controller = state.controller
        if (savedInstanceState == null) current.onEvent(FlagCheckEvent.Presented)
        controller.begin()

        setContent {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.45f))
                    // Tapping the dimmed area closes the sheet.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() }
                    .statusBarsPadding(),
            ) {
                Surface(
                    color = current.theme.colors.background,
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.94f)
                        // Swallow taps so they do not reach the dimmed area behind.
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                ) {
                    Box(Modifier.navigationBarsPadding()) {
                        AgentScreen(
                            controller = controller,
                            theme = current.theme,
                            title = config.options.agentTitle,
                            matchName = current.match.matchFirstName,
                            showsPoweredBy = config.options.showsPoweredBy,
                            onInsertReply = { reply ->
                                current.onInsertReply(reply.text)
                                current.onEvent(FlagCheckEvent.ReplyInserted(reply.style))
                                finish()
                            },
                            onClose = { finish() },
                        )
                    }
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onRetainCustomNonConfigurationInstance(): Any? = retained

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            retained?.scope?.cancel()
            session?.onEvent?.invoke(FlagCheckEvent.Dismissed)
            if (FlagCheckAgent.session === session) FlagCheckAgent.session = null
        }
    }
}
