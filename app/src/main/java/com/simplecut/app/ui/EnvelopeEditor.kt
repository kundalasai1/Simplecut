package com.simplecut.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.simplecut.core.Point
import com.simplecut.core.Render
import kotlin.math.hypot

/**
 * Volume over time: left to right is [fromMs] to [toMs], bottom to top is 0% to 200%.
 * Tap adds a point, drag moves one.
 */
@Composable
fun EnvelopeEditor(points: List<Point>, fromMs: Long, toMs: Long, onChange: (List<Point>) -> Unit, onDone: () -> Unit) {
    var selected by remember { mutableIntStateOf(-1) }
    val latest by rememberUpdatedState(points)
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    val span = (toMs - fromMs).coerceAtLeast(1)
    val accent = MaterialTheme.colorScheme.primary

    Canvas(
        Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .pointerInput(fromMs, toMs) {
                detectTapGestures { at ->
                    val near = nearest(latest, at, fromMs, span, size.width, size.height, 24.dp.toPx())
                    if (near >= 0) {
                        selected = near
                    } else {
                        change(latest + pointAt(at, fromMs, span, size.width, size.height))
                        selected = latest.size // the new point is added at the end
                        done()
                    }
                }
            }
            .pointerInput(fromMs, toMs) {
                detectDragGestures(
                    onDragStart = { at -> selected = nearest(latest, at, fromMs, span, size.width, size.height, 32.dp.toPx()) },
                    onDragEnd = { done() },
                ) { event, _ ->
                    if (selected in latest.indices) {
                        event.consume()
                        change(latest.toMutableList().also { it[selected] = pointAt(event.position, fromMs, span, size.width, size.height) })
                    }
                }
            }
    ) {
        fun y(gain: Float) = size.height * (1 - gain / 2)
        fun x(ms: Long) = size.width * (ms - fromMs) / span.toFloat()
        drawLine(Color.Gray, Offset(0f, y(1f)), Offset(size.width, y(1f)))
        var previous = Offset(0f, y(Render.envelopeAt(points, fromMs)))
        (points.map { it.ms }.filter { it in fromMs..toMs }.sorted() + toMs).forEach { ms ->
            val next = Offset(x(ms), y(Render.envelopeAt(points, ms)))
            drawLine(accent, previous, next, strokeWidth = 3.dp.toPx())
            previous = next
        }
        points.forEachIndexed { i, p ->
            if (p.ms in fromMs..toMs) {
                drawCircle(if (i == selected) Color.White else accent, 7.dp.toPx(), Offset(x(p.ms), y(p.gain)))
            }
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        val point = points.getOrNull(selected)
        Text(if (point == null) "Tap to add a point" else "${(point.gain * 100).toInt()}%")
        if (point != null) {
            TextButton({ onChange(points.filterIndexed { i, _ -> i != selected }); selected = -1; onDone() }) { Text("Remove point") }
        }
        if (points.isNotEmpty()) TextButton({ onChange(emptyList()); selected = -1; onDone() }) { Text("Reset") }
    }
}

private fun pointAt(at: Offset, fromMs: Long, span: Long, width: Int, height: Int) = Point(
    fromMs + (span * (at.x / width).coerceIn(0f, 1f)).toLong(),
    (2f * (1f - at.y / height)).coerceIn(0f, 2f),
)

private fun nearest(points: List<Point>, at: Offset, fromMs: Long, span: Long, width: Int, height: Int, reach: Float): Int {
    var best = -1
    var bestDistance = reach
    points.forEachIndexed { i, p ->
        val d = hypot(width * (p.ms - fromMs) / span.toFloat() - at.x, height * (1 - p.gain / 2) - at.y)
        if (d < bestDistance) { best = i; bestDistance = d }
    }
    return best
}
