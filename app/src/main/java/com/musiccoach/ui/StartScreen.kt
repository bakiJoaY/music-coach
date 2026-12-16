package com.musiccoach.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musiccoach.ui.theme.Amber
import com.musiccoach.ui.theme.Bg
import com.musiccoach.ui.theme.TextPrimary

@Composable
fun StartScreen(
    onStart: () -> Unit,
    onHistory: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "音乐教练",
                color = Color(0xFF8F887E),
                fontSize = 15.sp,
                letterSpacing = 4.sp,
            )
            Spacer(Modifier.height(28.dp))
            PillButton(
                label = "开始",
                filled = true,
                onClick = onStart,
            )
            Spacer(Modifier.height(16.dp))
            PillButton(
                label = "浏览历史",
                filled = false,
                onClick = onHistory,
            )
        }
    }
}

@Composable
private fun PillButton(
    label: String,
    filled: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(27.dp)
    Box(
        modifier = Modifier
            .width(300.dp)
            .height(54.dp)
            .clip(shape)
            .background(if (filled) Amber else Color.Transparent)
            .border(
                width = if (filled) 0.dp else 1.dp,
                color = if (filled) Color.Transparent else Color(0xFF8C8378),
                shape = shape,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (filled) Color.White else TextPrimary,
            fontSize = if (filled) 18.sp else 16.sp,
            fontWeight = if (filled) FontWeight.Medium else FontWeight.Normal,
        )
    }
}
