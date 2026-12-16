package com.musiccoach.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musiccoach.audio.PitchMath
import kotlin.math.abs
import com.musiccoach.session.CoachSession
import com.musiccoach.ui.theme.Amber
import com.musiccoach.ui.theme.Bg
import com.musiccoach.ui.theme.CBand
import com.musiccoach.ui.theme.TextDim
import com.musiccoach.ui.theme.TextPrimary

@Composable
fun PitchStage(
    session: CoachSession,
    pitchCenter: Int,
    modifier: Modifier = Modifier,
    viewOffsetMs: Float,
    onScrollSemitones: (Float) -> Unit,
    onScrollActive: (Boolean) -> Unit,
    onPanMs: (Float) -> Unit,
    onPanEnd: () -> Unit,
) {
    val frame = session.pitch
    val notePaint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.RIGHT
        }
    }
    val currentPaint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.RIGHT
            isFakeBoldText = true
        }
    }
    val density = LocalDensity.current
    val captionTextPx = with(density) { 13.sp.toPx() }
    val noteTextPx = with(density) { 11.sp.toPx() }
    val reservedNoteWidth = remember(noteTextPx) {
        notePaint.textSize = noteTextPx
        notePaint.widestScaleNote()
    }
    val rowHeightPx = remember { mutableFloatStateOf(1f) }
    val pxPerMs = remember { mutableFloatStateOf(1f) }
    val rowHeightState = rememberUpdatedState(rowHeightPx.floatValue)
    val pxPerMsState = rememberUpdatedState(pxPerMs.floatValue)
    val scrollState = rememberUpdatedState(onScrollSemitones)
    val scrollActiveState = rememberUpdatedState(onScrollActive)
    val panState = rememberUpdatedState(onPanMs)
    val panEndState = rememberUpdatedState(onPanEnd)
    Canvas(
        modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                var movedX = 0f
                detectDragGestures(
                    onDragStart = {
                        movedX = 0f
                        scrollActiveState.value(true)
                    },
                    onDragEnd = {
                        scrollActiveState.value(false)
                        if (abs(movedX) > viewConfiguration.touchSlop) panEndState.value()
                    },
                    onDragCancel = {
                        scrollActiveState.value(false)
                        if (abs(movedX) > viewConfiguration.touchSlop) panEndState.value()
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        movedX += dragAmount.x
                        val row = rowHeightState.value.coerceAtLeast(1f)
                        scrollState.value(dragAmount.y / row)
                        val scale = pxPerMsState.value.coerceAtLeast(0.02f)
                        panState.value(dragAmount.x / scale)
                    },
                )
            },
    ) {
        drawRect(Bg)
        val noteInset = 2.dp.toPx()
        val nameGap = 6.dp.toPx()
        val tickLen = 8.dp.toPx()
        val noteX = size.width - noteInset
        val axisX = (noteX - reservedNoteWidth - nameGap - tickLen).coerceAtLeast(0f)
        val plotLeft = 0f
        val plotRight = axisX
        val nowX = (plotRight - 12.dp.toPx()).coerceAtLeast(plotLeft)
        val rowH = size.height / PitchMath.PITCH_COUNT.toFloat()
        if (rowHeightPx.floatValue != rowH) rowHeightPx.floatValue = rowH
        val low = pitchCenter - PitchMath.PITCH_BELOW
        val windowMs = PitchMath.TRACE_WINDOW_MS.toFloat()
        val plotSpan = (nowX - plotLeft).coerceAtLeast(1f)
        val pxPerMsNow = plotSpan / windowMs
        if (pxPerMs.floatValue != pxPerMsNow) pxPerMs.floatValue = pxPerMsNow
        val liveX = nowX + viewOffsetMs / windowMs * plotSpan

        fun midiToY(midi: Float): Float {
            return size.height - (midi - low + 0.5f) * rowH
        }

        notePaint.textSize = noteTextPx
        currentPaint.textSize = captionTextPx
        val current = frame.currentMidi
        val currentY = current?.let(::midiToY)

        for (index in 0 until PitchMath.PITCH_COUNT) {
            val midi = low + index
            val top = size.height - (index + 1) * rowH
            val band = when {
                PitchMath.isC(midi) -> CBand.copy(alpha = 0.72f)
                PitchMath.isNatural(midi) -> Color.White.copy(alpha = 0.045f)
                else -> Color.Black.copy(alpha = 0.18f)
            }
            drawRect(
                color = band,
                topLeft = Offset(plotLeft, top),
                size = Size((plotRight - plotLeft).coerceAtLeast(0f), rowH),
            )
        }

        for (index in 0 until PitchMath.PITCH_COUNT - 1) {
            val midi = low + index
            if (!isEfBoundary(midi)) continue
            val y = size.height - (index + 1) * rowH
            drawEfMark(y, plotLeft, plotRight)
        }

        clipRect(left = plotLeft, top = 0f, right = plotRight.coerceAtLeast(plotLeft), bottom = size.height) {
            var drawing = false
            var prevX = 0f
            var prevY = 0f
            var prevT = 0L
            for (sample in frame.samples) {
                val age = frame.nowMs - sample.timeMs
                val shifted = age - viewOffsetMs
                if (shifted > windowMs + 80f || shifted < -80f) continue
                val x = nowX - shifted / windowMs * plotSpan
                val y = midiToY(sample.midi)
                if (drawing && sample.timeMs - prevT <= 250L) {
                    val fade = (1f - (age / windowMs).coerceIn(0f, 1f))
                    val alpha = 0.28f + fade * 0.72f
                    drawLine(
                        color = Color(0xFFFFD7A8).copy(alpha = alpha),
                        start = Offset(prevX, prevY),
                        end = Offset(x, y),
                        strokeWidth = 2.4.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }
                drawing = true
                prevX = x
                prevY = y
                prevT = sample.timeMs
            }

            if (current != null && drawing && frame.nowMs - prevT <= 250L) {
                drawLine(
                    color = Color(0xFFFFD7A8),
                    start = Offset(prevX, prevY),
                    end = Offset(liveX, midiToY(current)),
                    strokeWidth = 2.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }

            val showLive = liveX in plotLeft..plotRight
            if (showLive) {
                drawLine(
                    color = Color.White.copy(alpha = 0.32f),
                    start = Offset(liveX, 0f),
                    end = Offset(liveX, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            if (showLive && currentY != null && currentY in 0f..size.height) {
                drawLine(
                    color = Amber.copy(alpha = 0.9f),
                    start = Offset(plotLeft, currentY),
                    end = Offset(liveX, currentY),
                    strokeWidth = 1.25.dp.toPx(),
                )
                val head = Offset(liveX, currentY)
                drawCircle(color = Amber.copy(alpha = 0.35f), radius = 9.dp.toPx(), center = head)
                drawCircle(color = Color(0xFFFFE7CC), radius = 4.2.dp.toPx(), center = head)
            }
        }

        drawLine(
            color = Color.White.copy(alpha = 0.55f),
            start = Offset(axisX, 0f),
            end = Offset(axisX, size.height),
            strokeWidth = 1.dp.toPx(),
        )
        for (index in 0 until PitchMath.PITCH_COUNT) {
            val midi = low + index
            val y = size.height - (index + 0.5f) * rowH
            drawLine(
                color = Color.White.copy(alpha = 0.35f),
                start = Offset(axisX, y),
                end = Offset(axisX + tickLen, y),
                strokeWidth = 1.dp.toPx(),
            )
            notePaint.color = when {
                PitchMath.isC(midi) -> 0xFFD6ECF0.toInt()
                PitchMath.isNatural(midi) -> TextPrimary.toArgb()
                else -> TextDim.toArgb()
            }
            val baseline = y - (notePaint.ascent() + notePaint.descent()) / 2f
            drawContext.canvas.nativeCanvas.drawText(
                PitchMath.noteName(midi),
                noteX,
                baseline,
                notePaint,
            )
        }

        if (liveX in plotLeft..plotRight && current != null && currentY != null) {
            val onScale = currentY in 0f..size.height
            val markerY = currentY.coerceIn(10.dp.toPx(), size.height - 10.dp.toPx())
            val caption = when {
                onScale -> PitchMath.pitchLabel(current)
                currentY < 0f -> PitchMath.pitchLabel(current) + " ↑"
                else -> PitchMath.pitchLabel(current) + " ↓"
            }
            currentPaint.color = 0xFFE8943A.toInt()
            val above = markerY - 10.dp.toPx() - currentPaint.descent()
            val minBaseline = 4.dp.toPx() - currentPaint.ascent()
            val baseline = above.coerceAtLeast(minBaseline)
            val captionX = liveX - 36.dp.toPx()
            clipRect(left = plotLeft, top = 0f, right = (liveX - 20.dp.toPx()).coerceAtLeast(plotLeft), bottom = size.height) {
                drawContext.canvas.nativeCanvas.drawText(caption, captionX, baseline, currentPaint)
            }
        }
    }
}

private fun Paint.widestScaleNote(): Float {
    var maxWidth = 0f
    for (midi in PitchMath.MIDI_A0..PitchMath.MIDI_C8) {
        maxWidth = maxOf(maxWidth, measureText(PitchMath.noteName(midi)))
    }
    return maxWidth
}
