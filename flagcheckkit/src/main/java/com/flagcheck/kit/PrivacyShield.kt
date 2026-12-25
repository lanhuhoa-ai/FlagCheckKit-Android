package com.flagcheck.kit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * On-device privacy. Runs before anything leaves the phone.
 *
 * Text: phone numbers, email addresses, @handles, links and "ig: name"-style usernames become "[redacted]".
 * Screenshots: the same identifiers, plus the header strip where the contact name sits, are covered with
 * solid black. If the screenshot cannot be checked, it is not sent (fails closed).
 */
internal object PrivacyShield {
    private const val HEADER_ZONE = 0.15f
    private const val MAX_LONG_EDGE = 1568
    private const val JPEG_QUALITY = 80

    private val patterns = listOf(
        Regex("""[A-Z0-9._%+\-]+@[A-Z0-9.\-]+\.[A-Z]{2,}""", RegexOption.IGNORE_CASE),
        Regex("""(?:https?://|www\.)\S+""", RegexOption.IGNORE_CASE),
        Regex("""(?<![\w@])@[A-Z0-9_.]{2,30}""", RegexOption.IGNORE_CASE),
        Regex("""\b(?:snap(?:chat)?|insta(?:gram)?|ig|tiktok|telegram|whatsapp|discord)\s*[:\-]\s*[A-Z0-9_.]{3,30}""", RegexOption.IGNORE_CASE),
    )
    private val phone = Regex("""\+?\d[\d\s().\-]{5,}\d""")
    private val statusBar = Regex("""^(\d{1,2}:\d{2}|\d{1,3}%?)$""")
    private val carriers = setOf("5G", "5GE", "4G", "LTE", "3G", "5G+", "5GUC", "5GUW", "VOLTE")

    fun ranges(text: String): List<IntRange> {
        val found = mutableListOf<IntRange>()
        for (pattern in patterns) pattern.findAll(text).forEach { found += it.range }
        // Phone numbers need at least 7 digits, so times and prices are left alone.
        phone.findAll(text).forEach { if (it.value.count(Char::isDigit) >= 7) found += it.range }
        return found
    }

    fun scrub(text: String): String {
        // Merge overlapping matches so no fragment of an identifier survives.
        val merged = mutableListOf<IntRange>()
        for (range in ranges(text).sortedBy { it.first }) {
            val last = merged.lastOrNull()
            if (last != null && range.first <= last.last + 1) {
                merged[merged.size - 1] = last.first..max(last.last, range.last)
            } else {
                merged += range
            }
        }
        val out = StringBuilder(text)
        for (range in merged.asReversed()) out.replace(range.first, range.last + 1, "[redacted]")
        return out.toString()
    }

    fun isStatusBarNoise(text: String): Boolean {
        val trimmed = text.trim()
        return trimmed.uppercase() in carriers || statusBar.matches(trimmed)
    }

    /** Returns a redacted, downscaled JPEG. Throws [FlagCheckException] ("redaction_failed") if it cannot. */
    suspend fun redact(source: Bitmap): ByteArray = withContext(Dispatchers.Default) {
        val text = try {
            recognize(source)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw FlagCheckException("redaction_failed")
        }

        val headerLimit = source.height * HEADER_ZONE
        val boxes = mutableListOf<Rect>()
        for (block in text.textBlocks) {
            for (line in block.lines) {
                val lineBox = line.boundingBox ?: continue
                if (lineBox.exactCenterY() < headerLimit && !isStatusBarNoise(line.text)) {
                    boxes += lineBox
                    continue
                }
                val hits = ranges(line.text)
                if (hits.isEmpty()) continue
                boxes += boxesFor(line, hits) ?: listOf(lineBox)
            }
        }

        // Work on a copy: the host app's bitmap is never modified.
        val working = source.copy(Bitmap.Config.ARGB_8888, true) ?: throw FlagCheckException("redaction_failed")
        val canvas = Canvas(working)
        val paint = Paint().apply { color = Color.BLACK; style = Paint.Style.FILL }
        for (box in boxes) {
            val pad = max(4, (box.height() * 0.2f).roundToInt())
            canvas.drawRect((box.left - pad).toFloat(), (box.top - pad).toFloat(), (box.right + pad).toFloat(), (box.bottom + pad).toFloat(), paint)
        }

        val longEdge = max(working.width, working.height)
        val output = if (longEdge > MAX_LONG_EDGE) {
            val scale = MAX_LONG_EDGE.toFloat() / longEdge
            Bitmap.createScaledBitmap(working, max(1, (working.width * scale).roundToInt()), max(1, (working.height * scale).roundToInt()), true)
                .also { if (it !== working) working.recycle() }
        } else {
            working
        }
        val stream = ByteArrayOutputStream()
        val ok = output.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, stream)
        output.recycle()
        if (!ok) throw FlagCheckException("redaction_failed")
        stream.toByteArray()
    }

    private suspend fun recognize(bitmap: Bitmap): Text = suspendCancellableCoroutine { continuation ->
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        recognizer.process(InputImage.fromBitmap(bitmap, 0))
            .addOnSuccessListener { result ->
                recognizer.close()
                if (continuation.isActive) continuation.resume(result)
            }
            .addOnFailureListener { error ->
                recognizer.close()
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        continuation.invokeOnCancellation { recognizer.close() }
    }

    /** Maps character ranges in a line to the boxes of the words they touch; null if words cannot be located. */
    private fun boxesFor(line: Text.Line, hits: List<IntRange>): List<Rect>? {
        val out = mutableListOf<Rect>()
        var cursor = 0
        for (element in line.elements) {
            val start = line.text.indexOf(element.text, cursor)
            if (start < 0) return null
            val end = start + element.text.length - 1
            cursor = end + 1
            val box = element.boundingBox ?: return null
            if (hits.any { it.first <= end && it.last >= start }) out += box
        }
        return out.ifEmpty { null }
    }
}
