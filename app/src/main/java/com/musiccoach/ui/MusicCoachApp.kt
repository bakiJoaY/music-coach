package com.musiccoach.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

private const val Start = "start"
private const val Practice = "practice"

@Composable
fun MusicCoachApp() {
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Start) }
    BackHandler(enabled = screen == Practice) {
        screen = Start
    }
    when (screen) {
        Practice -> UseScreen(onBack = { screen = Start })
        else -> StartScreen(
            onStart = { screen = Practice },
            onHistory = {
                Toast.makeText(context, "历史功能稍后可用", Toast.LENGTH_SHORT).show()
            },
        )
    }
}
