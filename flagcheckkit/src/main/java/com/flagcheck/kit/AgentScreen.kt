package com.flagcheck.kit

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun AgentScreen(
    controller: AgentController,
    theme: ResolvedTheme,
    title: String,
    matchName: String?,
    showsPoweredBy: Boolean,
    onInsertReply: (FlagCheckResult.Reply) -> Unit,
    onClose: () -> Unit,
) {
    val phase by controller.phase.collectAsState()
    MaterialTheme(colorScheme = theme.colors) {
        val colors = MaterialTheme.colorScheme
        Column(Modifier.fillMaxSize().background(colors.background)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = colors.onBackground, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    if (!matchName.isNullOrBlank()) {
                        Text("Your conversation with ${matchName.trim()}", color = colors.onSurfaceVariant, fontSize = 14.sp)
                    }
                }
                Text(
                    "Close",
                    color = colors.primary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClose).padding(horizontal = 10.dp, vertical = 10.dp),
                )
            }
            HorizontalDivider(color = colors.outline)

            when (val current = phase) {
                AgentPhase.Consent -> ConsentContent(theme, onAccept = controller::acceptConsent, onDecline = onClose)
                is AgentPhase.Working -> Centered {
                    CircularProgressIndicator(color = colors.primary)
                    Spacer(Modifier.height(16.dp))
                    Text(current.caption, color = colors.onSurfaceVariant)
                }
                is AgentPhase.Failed -> Centered {
                    Text(current.message, color = colors.onBackground, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
                    if (current.canRetry) {
                        Spacer(Modifier.height(18.dp))
                        PrimaryButton("Try Again", theme, Modifier.width(220.dp), controller::retry)
                    }
                }
                is AgentPhase.Done -> ResultContent(current.result, theme, showsPoweredBy, onInsertReply)
            }
        }
    }
}

@Composable
private fun Centered(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        content = content,
    )
}

@Composable
private fun ConsentContent(theme: ResolvedTheme, onAccept: () -> Unit, onDecline: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Before we look at this chat", color = colors.onBackground, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(
            "To give you a second opinion, this conversation and the profile answers shown to you are sent to an AI model for analysis.",
            color = colors.onBackground,
        )
        Card(theme) {
            listOf(
                "Phone numbers, emails, links and @handles are removed on your phone first.",
                "Your name and your match's name are not sent.",
                "The conversation is analyzed and then discarded. It is not stored by the agent.",
                "The result is AI-generated and can be wrong. Treat it as one perspective.",
            ).forEach { point ->
                Row(verticalAlignment = Alignment.Top) {
                    Box(Modifier.padding(top = 7.dp, end = 12.dp).size(7.dp).clip(CircleShape).background(colors.primary))
                    Text(point, color = colors.onBackground, fontSize = 14.sp)
                }
            }
        }
        PrimaryButton("Agree and Continue", theme, Modifier.fillMaxWidth(), onAccept)
        Text(
            "Not Now",
            color = colors.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onDecline).padding(12.dp),
        )
    }
}

@Composable
private fun ResultContent(
    result: FlagCheckResult,
    theme: ResolvedTheme,
    showsPoweredBy: Boolean,
    onUse: (FlagCheckResult.Reply) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Compatibility Pulse
        val score = result.compatibilityPulse.score
        val scoreColor = theme.scoreColor(score)
        Card(theme, Modifier.semantics(mergeDescendants = true) {
            contentDescription = "Compatibility Pulse $score out of 100. ${result.compatibilityPulse.headline}"
        }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = 8.dp.toPx()
                        val inset = stroke / 2
                        val arcSize = Size(size.width - stroke, size.height - stroke)
                        drawArc(scoreColor.copy(alpha = 0.18f), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(stroke))
                        drawArc(scoreColor, -90f, 360f * score / 100f, false, Offset(inset, inset), arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                    Text("$score", color = scoreColor, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.padding(start = 16.dp)) {
                    Text("COMPATIBILITY PULSE", color = colors.onSurfaceVariant, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text(result.compatibilityPulse.headline, color = colors.onBackground, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        result.safetyNote?.let { note ->
            Card(theme, borderColor = theme.danger) {
                Text("Safety", color = theme.danger, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text(note, color = colors.onBackground, fontSize = 14.sp)
            }
        }

        // Profile vs. chat
        val info = result.profileVsChatConsistency
        val (label, labelColor) = when (info.alignment) {
            "aligned" -> "Matches what they say they want" to theme.positive
            "mixed" -> "Partly matches what they say they want" to theme.caution
            "misaligned" -> "Doesn't match what they say they want" to theme.danger
            else -> "Too early to tell" to colors.onSurfaceVariant
        }
        Card(theme) {
            if (!info.statedIntent.isNullOrBlank()) {
                Text("Looking for: ${info.statedIntent}", color = colors.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(label, color = labelColor, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Text(info.summary, color = colors.onBackground, fontSize = 14.sp)
        }

        if (result.greenFlags.isNotEmpty()) {
            SectionTitle("What's working")
            result.greenFlags.forEach { FlagCard(it.title, it.evidenceQuote, it.whyItMatters, theme.positive, theme) }
        }
        if (result.yellowOrRedFlags.isNotEmpty()) {
            SectionTitle("Worth a closer look")
            result.yellowOrRedFlags.forEach {
                FlagCard(categoryTitle(it.category), it.evidenceQuote, it.explanation, if (it.isRed) theme.danger else theme.caution, theme)
            }
        }

        SectionTitle("Ways to reply")
        val context = LocalContext.current
        result.intentionalReplySuggestions.forEach { reply ->
            Card(theme) {
                Text(reply.style.uppercase(), color = colors.primary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Text(reply.text, color = colors.onBackground, fontSize = 16.sp)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    PrimaryButton("Use This Reply", theme, Modifier.weight(1f)) { onUse(reply) }
                    Text(
                        "Copy",
                        color = colors.primary,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Reply", reply.text))
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    )
                }
            }
        }

        Text(
            "AI-generated from this conversation only. It can be wrong and is not a judgment of anyone's character." +
                if (showsPoweredBy) "\nPowered by FlagCheck" else "",
            color = colors.onSurfaceVariant,
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
        )
    }
}

private fun categoryTitle(category: String): String = when (category) {
    "love_bombing" -> "Love bombing"
    "breadcrumbing" -> "Breadcrumbing"
    "emotional_unavailability" -> "Emotionally unavailable"
    "low_effort" -> "Low effort"
    "boundary_pushing" -> "Pushing a boundary"
    "pressure_or_urgency" -> "Pressure or urgency"
    "inconsistency" -> "Inconsistent"
    "disrespect" -> "Disrespect"
    "scam_or_catfish" -> "Possible scam signal"
    else -> "Worth noticing"
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onBackground,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 6.dp).semantics { heading() },
    )
}

@Composable
private fun Card(
    theme: ResolvedTheme,
    modifier: Modifier = Modifier,
    borderColor: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(theme.cornerRadiusDp.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, (borderColor ?: Color.Transparent).copy(alpha = if (borderColor == null) 0f else 0.5f), shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun FlagCard(label: String, quote: String, detail: String, color: Color, theme: ResolvedTheme) {
    val colors = MaterialTheme.colorScheme
    Card(theme) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(color))
            Text(label, color = color, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp))
        }
        Text("“$quote”", color = colors.onBackground, fontSize = 16.sp, fontStyle = FontStyle.Italic)
        Text(detail, color = colors.onSurfaceVariant, fontSize = 14.sp)
    }
}

@Composable
private fun PrimaryButton(text: String, theme: ResolvedTheme, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(minOf(theme.cornerRadiusDp, 14).dp)
    Box(
        modifier = modifier.clip(shape).background(colors.primary).clickable(onClick = onClick).padding(vertical = 13.dp, horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = colors.onPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}
