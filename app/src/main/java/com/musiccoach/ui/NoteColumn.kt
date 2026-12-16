package com.musiccoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.musiccoach.audio.PitchMath
import kotlin.math.abs
import com.musiccoach.ui.theme.Amber
import com.musiccoach.ui.theme.CBand
import com.musiccoach.ui.theme.TextDim
import com.musiccoach.ui.theme.TextPrimary

@Composable
fun NoteColumn(
    centerMidi: Int,
    selectedMidi: Int?,
    modifier: Modifier = Modifier,
    onNoteDown: (Int) -> Unit,
    onNoteUp: (Int) -> Unit,
    onNoteCancel: (Int) -> Unit,
    onScrollSemitones: (Float) -> Unit,
) {
    val top = centerMidi + PitchMath.OPERATION_RADIUS
    val bottom = centerMidi - PitchMath.OPERATION_RADIUS
    val topNow = rememberUpdatedState(top)
    val downNow = rememberUpdatedState(onNoteDown)
    val upNow = rememberUpdatedState(onNoteUp)
    val cancelNow = rememberUpdatedState(onNoteCancel)
    val scrollNow = rememberUpdatedState(onScrollSemitones)
    Column(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                val slop = viewConfiguration.touchSlop
                val count = PitchMath.OPERATION_RADIUS * 2 + 1
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val rowH = (size.height / count.toFloat()).coerceAtLeast(1f)
                    val midi = midiAt(down.position.y, topNow.value, rowH, size.height.toFloat())
                    var scrolling = false
                    var sounding = false
                    var lastY = down.position.y
                    if (midi != null) {
                        downNow.value(midi)
                        sounding = true
                    }
                    val pointerId = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            change.consume()
                            if (sounding && midi != null) {
                                val inside = change.position.y in 0f..size.height.toFloat() &&
                                    change.position.x in 0f..size.width.toFloat()
                                if (inside) upNow.value(midi) else cancelNow.value(midi)
                            }
                            break
                        }
                        val travel = change.position.y - down.position.y
                        if (!scrolling && abs(travel) > slop) {
                            scrolling = true
                            if (sounding && midi != null) cancelNow.value(midi)
                            sounding = false
                        }
                        if (scrolling) {
                            scrollNow.value((change.position.y - lastY) / rowH)
                            lastY = change.position.y
                        }
                        change.consume()
                    }
                }
            }
            .drawWithContent {
                drawContent()
                val count = PitchMath.OPERATION_RADIUS * 2 + 1
                if (count <= 1 || size.height <= 0f) return@drawWithContent
                val rowH = size.height / count.toFloat()
                for (slot in 0 until count - 1) {
                    val lower = top - slot - 1
                    if (!isEfBoundary(lower)) continue
                    drawEfMark((slot + 1) * rowH, 0f, size.width)
                }
            },
    ) {
        for (midi in top downTo bottom) {
            NoteCell(
                midi = midi,
                selected = midi == selectedMidi,
            )
        }
    }
}

private fun midiAt(y: Float, topMidi: Int, rowH: Float, height: Float): Int? {
    if (y < 0f || y > height) return null
    val index = (y / rowH).toInt().coerceIn(0, PitchMath.OPERATION_RADIUS * 2)
    return topMidi - index
}

@Composable
private fun ColumnScope.NoteCell(
    midi: Int,
    selected: Boolean,
) {
    val background = when {
        selected -> Amber
        PitchMath.isC(midi) -> CBand
        PitchMath.isNatural(midi) -> Color.White.copy(alpha = 0.035f)
        else -> Color.Transparent
    }
    val color = when {
        selected -> Color.White
        PitchMath.isC(midi) -> Color(0xFFD6ECF0)
        PitchMath.isNatural(midi) -> TextPrimary
        else -> TextDim
    }
    Box(
        modifier = Modifier
            .weight(1f)
            .fillMaxWidth()
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = PitchMath.noteName(midi),
            color = color,
            fontSize = if (selected) 16.sp else 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}
