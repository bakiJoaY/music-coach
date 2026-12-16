package com.musiccoach.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.musiccoach.audio.PitchMath
import com.musiccoach.session.CoachSession
import com.musiccoach.ui.theme.Amber
import com.musiccoach.ui.theme.Bg
import com.musiccoach.ui.theme.TextMuted
import com.musiccoach.ui.theme.TextPrimary
import kotlinx.coroutines.delay

@Composable
fun UseScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val session = remember { CoachSession(context.applicationContext) }
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { ok ->
        granted = ok
        Log.i("MusicCoach", "RECORD_AUDIO granted=$ok")
    }

    DisposableEffect(session) {
        onDispose { session.close() }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, granted) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (granted) session.start()
                Lifecycle.Event.ON_STOP -> session.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (granted && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            session.start()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            session.stop()
        }
    }

    LaunchedEffect(Unit) {
        if (!granted) launcher.launch(Manifest.permission.RECORD_AUDIO)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        when {
            !granted -> PermissionPane(
                message = "需要麦克风才能听你的音高",
                detail = "请允许录音。拒绝后可以回到开始界面。",
                primary = "重新申请",
                onPrimary = { launcher.launch(Manifest.permission.RECORD_AUDIO) },
                onBack = onBack,
            )
            session.micError != null -> PermissionPane(
                message = session.micError ?: "无法打开麦克风",
                detail = "请确认没有别的应用占用麦克风。",
                primary = "重试",
                onPrimary = { session.start() },
                onBack = onBack,
            )
            else -> PracticePane(session = session)
        }
    }
}

@Composable
private fun PracticePane(session: CoachSession) {
    var operationCenter by remember { mutableIntStateOf(PitchMath.OPERATION_DEFAULT_CENTER) }
    var pitchCenter by remember { mutableIntStateOf(PitchMath.DEFAULT_CENTER) }
    var selectedMidi by remember { mutableStateOf<Int?>(null) }
    var scrolling by remember { mutableStateOf(false) }
    var scrollRemainder by remember { mutableFloatStateOf(0f) }
    var operationRemainder by remember { mutableFloatStateOf(0f) }
    val pinnedState = remember { mutableStateOf<Long?>(null) }
    val returnState = remember { mutableStateOf<Long?>(null) }
    var pinnedNowMs by pinnedState
    var returnAt by returnState
    val viewOffsetMs = pinnedNowMs?.let { pin ->
        (session.pitch.nowMs - pin).toFloat().coerceAtLeast(0f)
    } ?: 0f
    val onPanMs = remember(session) {
        { delta: Float ->
            returnState.value = null
            val now = session.pitch.nowMs
            val oldest = session.pitch.samples.firstOrNull()?.timeMs ?: now
            val base = pinnedState.value ?: now
            val next = base - delta.toLong()
            pinnedState.value = when {
                next >= now - 30L -> null
                next < oldest -> oldest
                else -> next
            }
        }
    }
    val onPanEnd = remember(session) {
        {
            if (session.listening && pinnedState.value != null) {
                returnState.value = SystemClock.uptimeMillis() + PitchMath.LIVE_RETURN_MS
            }
        }
    }
    val scrollingNow = rememberUpdatedState(scrolling)
    val listeningNow = rememberUpdatedState(session.listening)
    val pinnedNow = rememberUpdatedState(pinnedNowMs)
    val pitchCenterNow = rememberUpdatedState(pitchCenter)

    LaunchedEffect(session) {
        snapshotFlow { session.followMidi }
            .collect { midi ->
                if (!scrollingNow.value && listeningNow.value && pinnedNow.value == null && midi != null) {
                    pitchCenter = PitchMath.stickyCenter(pitchCenterNow.value, midi)
                }
            }
    }

    // 回看时没在唱就停住；继续唱了才回到最右侧。
    val singing = session.followMidi != null

    LaunchedEffect(returnAt, singing) {
        val deadline = returnAt ?: return@LaunchedEffect
        if (!singing) return@LaunchedEffect
        val wait = deadline - SystemClock.uptimeMillis()
        if (wait > 0) delay(wait)
        if (session.listening && session.followMidi != null) {
            pinnedState.value = null
            returnState.value = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxSize()) {
            PitchStage(
                session = session,
                pitchCenter = pitchCenter,
                viewOffsetMs = viewOffsetMs,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                onPanMs = onPanMs,
                onPanEnd = onPanEnd,
                onScrollActive = { scrolling = it },
                onScrollSemitones = { delta ->
                    scrollRemainder += delta
                    val steps = scrollRemainder.toInt()
                    if (steps != 0) {
                        scrollRemainder -= steps
                        pitchCenter = (pitchCenter + steps).coerceIn(
                            PitchMath.CENTER_MIN,
                            PitchMath.CENTER_MAX,
                        )
                    }
                },
            )
            NoteColumn(
                centerMidi = operationCenter,
                selectedMidi = selectedMidi,
                modifier = Modifier
                    .width(56.dp)
                    .fillMaxHeight(),
                onNoteDown = { midi ->
                    selectedMidi = midi
                    session.noteDown(midi)
                },
                onNoteUp = { midi ->
                    session.noteUp(midi)
                },
                onNoteCancel = { midi ->
                    session.noteCancel(midi)
                },
                onScrollSemitones = { delta ->
                    operationRemainder += delta
                    val steps = operationRemainder.toInt()
                    if (steps != 0) {
                        operationRemainder -= steps
                        operationCenter = (operationCenter + steps).coerceIn(
                            PitchMath.OPERATION_CENTER_MIN,
                            PitchMath.OPERATION_CENTER_MAX,
                        )
                    }
                },
            )
        }
        RangeScroller(
            centerMidi = operationCenter,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, bottom = 8.dp)
                .width(48.dp)
                .fillMaxHeight(0.5f * 2f / 3f)
                .clip(RoundedCornerShape(18.dp)),
            onCenterChange = { operationCenter = it },
        )
        ListenButton(
            listening = session.listening,
            onClick = {
                returnAt = null
                if (session.listening) {
                    session.pauseListening()
                } else {
                    pinnedNowMs = null
                    session.resumeListening()
                }
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp),
        )
    }
}

@Composable
private fun ListenButton(
    listening: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(Color(0xFF1C1A18))
            .border(2.dp, Amber, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (listening) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    Modifier
                        .width(4.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(Amber),
                )
                Box(
                    Modifier
                        .width(4.dp)
                        .height(16.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(Amber),
                )
            }
        } else {
            Canvas(Modifier.size(18.dp)) {
                val path = Path().apply {
                    moveTo(size.width * 0.2f, 0f)
                    lineTo(size.width, size.height / 2f)
                    lineTo(size.width * 0.2f, size.height)
                    close()
                }
                drawPath(path, Amber)
            }
        }
    }
}

@Composable
private fun PermissionPane(
    message: String,
    detail: String,
    primary: String,
    onPrimary: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text = message, color = TextPrimary, fontSize = 20.sp)
        Spacer(Modifier.height(10.dp))
        Text(text = detail, color = TextMuted, fontSize = 14.sp)
        Spacer(Modifier.height(28.dp))
        Box(
            modifier = Modifier
                .width(180.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Amber)
                .clickable(onClick = onPrimary),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = primary, color = Color.White, fontSize = 16.sp)
        }
        Spacer(Modifier.height(12.dp))
        Box(
            modifier = Modifier
                .width(180.dp)
                .height(48.dp)
                .clip(RoundedCornerShape(24.dp))
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "回到开始", color = Amber, fontSize = 16.sp)
        }
    }
}
