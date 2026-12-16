package com.musiccoach.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musiccoach.audio.PitchMath
import kotlin.math.roundToInt

@Composable
fun RangeScroller(
    centerMidi: Int,
    modifier: Modifier = Modifier,
    onCenterChange: (Int) -> Unit,
) {
    val changeState = rememberUpdatedState(onCenterChange)
    val labelPaint = remember {
        android.graphics.Paint().apply {
            isAntiAlias = true
            textAlign = android.graphics.Paint.Align.RIGHT
        }
    }
    val activeC = PitchMath.nearestOctaveC(centerMidi)

    Canvas(
        modifier = modifier
            .background(Color(0xFF181614))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    fun apply(y: Float) {
                        val inset = 12.dp.toPx()
                        changeState.value(centerForY(y, size.height.toFloat(), inset))
                    }
                    apply(down.position.y)
                    drag(down.id) { change ->
                        apply(change.position.y)
                        change.consume()
                    }
                }
            },
    ) {
        val inset = 12.dp.toPx()
        val trackX = size.width - 10.dp.toPx()
        val topY = yOfMidi(PitchMath.MIDI_C8.toFloat(), size.height, inset)
        val bottomY = yOfMidi(PitchMath.MIDI_A0.toFloat(), size.height, inset)
        drawLine(
            color = Color.White.copy(alpha = 0.16f),
            start = Offset(trackX, topY),
            end = Offset(trackX, bottomY),
            strokeWidth = 2.dp.toPx(),
        )

        val thumbTop = yOfMidi((centerMidi + PitchMath.OPERATION_RADIUS + 0.5f), size.height, inset)
        val thumbBottom = yOfMidi((centerMidi - PitchMath.OPERATION_RADIUS - 0.5f), size.height, inset)
        val thumbWidth = 8.dp.toPx()
        drawRoundRect(
            color = Color(0xFFE8943A).copy(alpha = 0.38f),
            topLeft = Offset(trackX - thumbWidth / 2f, thumbTop),
            size = Size(thumbWidth, (thumbBottom - thumbTop).coerceAtLeast(thumbWidth)),
            cornerRadius = CornerRadius(thumbWidth / 2f, thumbWidth / 2f),
        )

        labelPaint.textSize = 9.sp.toPx()
        val labelX = trackX - 8.dp.toPx()
        for (midi in PitchMath.rangeLabelMidis) {
            val y = yOfMidi(midi.toFloat(), size.height, inset)
            labelPaint.color = if (midi == activeC) 0xFFE8943A.toInt() else 0xFF9A938A.toInt()
            val baseline = y - (labelPaint.ascent() + labelPaint.descent()) / 2f
            drawContext.canvas.nativeCanvas.drawText(
                PitchMath.noteName(midi),
                labelX,
                baseline,
                labelPaint,
            )
        }
    }
}

private fun yOfMidi(midi: Float, height: Float, inset: Float): Float {
    val span = (PitchMath.MIDI_C8 - PitchMath.MIDI_A0).toFloat()
    val t = ((midi - PitchMath.MIDI_A0) / span).coerceIn(0f, 1f)
    val usable = height - 2f * inset
    return height - inset - t * usable
}

private fun centerForY(y: Float, height: Float, inset: Float): Int {
    val usable = (height - 2f * inset).coerceAtLeast(1f)
    val t = ((height - inset - y) / usable).coerceIn(0f, 1f)
    val midi = PitchMath.MIDI_A0 + t * (PitchMath.MIDI_C8 - PitchMath.MIDI_A0)
    return midi.roundToInt().coerceIn(PitchMath.OPERATION_CENTER_MIN, PitchMath.OPERATION_CENTER_MAX)
}
