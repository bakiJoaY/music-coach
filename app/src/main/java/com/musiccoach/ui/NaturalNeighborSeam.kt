package com.musiccoach.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.musiccoach.ui.theme.CBand

/** True when [lowerMidi] is E, so the next semitone up is F. */
internal fun isEfBoundary(lowerMidi: Int): Boolean {
    return Math.floorMod(lowerMidi, 12) == 4
}

/** E|F locator, same color as the C-row background, from [startX] to [endX]. */
internal fun DrawScope.drawEfMark(y: Float, startX: Float, endX: Float) {
    if (startX >= endX) return
    drawLine(
        color = CBand,
        start = Offset(startX, y),
        end = Offset(endX, y),
        strokeWidth = 2.dp.toPx(),
    )
}
