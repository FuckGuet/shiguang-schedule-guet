package com.xingheyuzhuan.shiguangschedule.data.guet

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private const val SMARTCLASS_PLAYER_UA =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

private val SPEED_OPTIONS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

internal fun registerGuetSmartClassPlayerSlot() {
    GuetSmartClassPlayerSlotRegistry.playerSlot = { url, isLive, title, controller, isFullscreen, onToggleFullscreen, modifier ->
        GuetSmartClassMedia3Player(
            url = url,
            isLive = isLive,
            title = title,
            controller = controller,
            isFullscreen = isFullscreen,
            onToggleFullscreen = onToggleFullscreen,
            modifier = modifier
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * B 站风格清爽原生 Compose 视频播放器（基于 Media3 ExoPlayer）：
 * - 单击画面显隐半透明渐变控制栏，播放中 3.5 秒自动隐藏；双击画面暂停/继续；
 * - 顶部渐变栏：全屏返回按钮 + 课程标题 + 直播标识；
 * - 底部渐变栏：最左播放/暂停 + 中间进度条/时间 + 右侧倍速切换 + 右下角全屏/退出全屏图标。
 */
@OptIn(UnstableApi::class)
@Composable
private fun GuetSmartClassMedia3Player(
    url: String,
    isLive: Boolean,
    title: String,
    controller: GuetSmartClassPlayerController,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var errorMessage by remember(url) { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(true) }
    var isBuffering by remember { mutableStateOf(true) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }
    var seekDraftMs by remember { mutableLongStateOf(0L) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var showControls by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableLongStateOf(0L) }

    val exoPlayer = remember(context) {
        val dataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(SMARTCLASS_PLAYER_UA)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(
                mapOf(
                    "Referer" to "${GuetSmartClassClient.ORIGIN}/",
                    "Origin" to GuetSmartClassClient.ORIGIN
                )
            )
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .build()
            .apply {
                playWhenReady = true
            }
    }

    LaunchedEffect(url) {
        errorMessage = null
        isBuffering = true
        currentPosMs = 0L
        durationMs = 0L
        if (url.isNotBlank()) {
            exoPlayer.setMediaItem(MediaItem.fromUri(url))
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    // 轮询更新进度条与当前时长
    LaunchedEffect(exoPlayer) {
        while (true) {
            if (!isSeeking) {
                currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            val dur = exoPlayer.duration
            if (dur > 0L) durationMs = dur
            delay(400L)
        }
    }

    // 播放中无操作 3.5 秒自动收起控制浮层
    LaunchedEffect(showControls, isPlaying, isSeeking, interactionTick) {
        if (showControls && isPlaying && !isSeeking) {
            delay(3_500L)
            showControls = false
        }
    }

    DisposableEffect(exoPlayer, controller) {
        controller.onSeekRequest = { posMs ->
            if (!isLive) {
                exoPlayer.seekTo(posMs)
                currentPosMs = posMs
                exoPlayer.playWhenReady = true
                showControls = true
                interactionTick++
            }
        }
        controller.onSpeedRequest = { speed ->
            val clamped = speed.coerceIn(0.5f, 2.5f)
            playbackSpeed = clamped
            exoPlayer.setPlaybackSpeed(clamped)
        }
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                errorMessage = "播放失败（${error.errorCodeName}），可切换其他机位或点击重试"
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    errorMessage = null
                    val dur = exoPlayer.duration
                    if (dur > 0L) durationMs = dur
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            controller.onSeekRequest = null
            controller.onSpeedRequest = null
            exoPlayer.removeListener(listener)
        }
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                exoPlayer.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            exoPlayer.release()
        }
    }

    DisposableEffect(isFullscreen, view) {
        val activity = context.findActivity()
        val window = activity?.window
        val insetsController = window?.let { WindowCompat.getInsetsController(it, view) }
        if (isFullscreen) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            insetsController?.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController?.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            insetsController?.show(WindowInsetsCompat.Type.systemBars())
        }
        onDispose {
            if (isFullscreen) {
                activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                insetsController?.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    val togglePlayPause = {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            exoPlayer.play()
        }
        interactionTick++
    }

    val cycleSpeed = {
        val idx = SPEED_OPTIONS.indexOfFirst { kotlin.math.abs(it - playbackSpeed) < 0.05f }
        val next = SPEED_OPTIONS[(idx + 1) % SPEED_OPTIONS.size]
        playbackSpeed = next
        exoPlayer.setPlaybackSpeed(next)
        interactionTick++
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        showControls = !showControls
                        interactionTick++
                    },
                    onDoubleTap = {
                        togglePlayPause()
                        showControls = true
                    }
                )
            }
    ) {
        // 底层纯视频画面（关闭默认丑陋控制器）
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    keepScreenOn = true
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            update = { pv ->
                if (pv.player !== exoPlayer) {
                    pv.player = exoPlayer
                }
            }
        )

        // 中央缓冲指示器
        if (isBuffering && errorMessage == null) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.5.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(34.dp)
            )
        }

        // B 站风格渐变控制浮层
        AnimatedVisibility(
            visible = showControls,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(Modifier.fillMaxSize()) {
                // 顶部渐变栏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                            )
                        )
                        .padding(
                            horizontal = if (isFullscreen) 18.dp else 10.dp,
                            vertical = if (isFullscreen) 12.dp else 8.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isFullscreen) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable { onToggleFullscreen() },
                            contentAlignment = Alignment.Center
                        ) {
                            BackArrowIcon(modifier = Modifier.size(20.dp))
                        }
                    }
                    Text(
                        text = title.ifBlank { "智慧课堂" },
                        color = Color.White,
                        fontSize = if (isFullscreen) 15.sp else 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (isLive) {
                        Surface(
                            color = Color(0xFF2E7D32).copy(alpha = 0.88f),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                text = "LIVE",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                // 底部渐变控制栏（经典 B 站布局：播放/暂停 + 进度条/时长 + 倍速 + 右下角全屏）
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))
                            )
                        )
                        .padding(
                            horizontal = if (isFullscreen) 16.dp else 8.dp,
                            vertical = if (isFullscreen) 10.dp else 4.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 播放 / 暂停按钮
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable { togglePlayPause() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isPlaying) {
                            PauseIcon(modifier = Modifier.size(18.dp))
                        } else {
                            PlayIcon(modifier = Modifier.size(18.dp))
                        }
                    }

                    // 中间进度条或直播状态
                    if (isLive || durationMs <= 0L) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (isLive) Color(0xFF4CAF50) else Color.White.copy(alpha = 0.6f))
                            )
                            Text(
                                text = if (isLive) "正在直播" else formatPlayerTime(currentPosMs),
                                color = Color.White.copy(alpha = 0.9f),
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        val displayPos = if (isSeeking) seekDraftMs else currentPosMs
                        Text(
                            text = formatPlayerTime(displayPos),
                            color = Color.White,
                            fontSize = 11.sp
                        )
                        Slider(
                            value = displayPos.toFloat().coerceIn(0f, durationMs.toFloat()),
                            onValueChange = { v ->
                                isSeeking = true
                                seekDraftMs = v.toLong()
                                interactionTick++
                            },
                            onValueChangeFinished = {
                                exoPlayer.seekTo(seekDraftMs)
                                currentPosMs = seekDraftMs
                                isSeeking = false
                                interactionTick++
                            },
                            valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = Color(0xFF00A1D6),
                                inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(28.dp)
                                .padding(horizontal = 4.dp)
                        )
                        Text(
                            text = formatPlayerTime(durationMs),
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 11.sp
                        )
                    }

                    // 非直播提供倍速切换按钮
                    if (!isLive) {
                        Spacer(Modifier.width(4.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { cycleSpeed() }
                                .padding(horizontal = 7.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val label = if (playbackSpeed == 1.0f) "倍速" else "${playbackSpeed}x"
                            Text(
                                text = label,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // 最右下角：标准全屏 / 退出全屏图标按钮
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable {
                                interactionTick++
                                onToggleFullscreen()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        FullscreenIcon(
                            isFullscreen = isFullscreen,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        }

        // 错误提示与重试
        errorMessage?.let { msg ->
            Surface(
                color = Color.Black.copy(alpha = 0.80f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(16.dp)
            ) {
                TextButton(
                    onClick = {
                        errorMessage = null
                        isBuffering = true
                        exoPlayer.prepare()
                        exoPlayer.playWhenReady = true
                    },
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(text = "$msg\n点此重试", color = Color.White, fontSize = 13.sp)
                }
            }
        }
    }
}

private fun formatPlayerTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    fun pad(v: Long) = if (v < 10L) "0$v" else "$v"
    return if (h > 0L) "${pad(h)}:${pad(m)}:${pad(s)}" else "${pad(m)}:${pad(s)}"
}

@Composable
private fun PlayIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val path = Path().apply {
            moveTo(size.width * 0.22f, size.height * 0.14f)
            lineTo(size.width * 0.86f, size.height * 0.50f)
            lineTo(size.width * 0.22f, size.height * 0.86f)
            close()
        }
        drawPath(path, color = Color.White)
    }
}

@Composable
private fun PauseIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val barW = size.width * 0.24f
        val barH = size.height * 0.72f
        val top = size.height * 0.14f
        val r = CornerRadius(barW * 0.35f, barW * 0.35f)
        drawRoundRect(Color.White, Offset(size.width * 0.18f, top), Size(barW, barH), r)
        drawRoundRect(Color.White, Offset(size.width * 0.58f, top), Size(barW, barH), r)
    }
}

@Composable
private fun BackArrowIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = size.minDimension * 0.12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val path = Path().apply {
            moveTo(size.width * 0.65f, size.height * 0.18f)
            lineTo(size.width * 0.30f, size.height * 0.50f)
            lineTo(size.width * 0.65f, size.height * 0.82f)
        }
        drawPath(path, color = Color.White, style = stroke)
    }
}

@Composable
private fun FullscreenIcon(isFullscreen: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val stroke = Stroke(width = size.minDimension * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val w = size.width
        val h = size.height
        val pad = w * 0.12f
        val len = w * 0.26f
        val path = Path()
        if (!isFullscreen) {
            // 四角向外展开图标
            path.moveTo(pad, pad + len); path.lineTo(pad, pad); path.lineTo(pad + len, pad)
            path.moveTo(w - pad - len, pad); path.lineTo(w - pad, pad); path.lineTo(w - pad, pad + len)
            path.moveTo(pad, h - pad - len); path.lineTo(pad, h - pad); path.lineTo(pad + len, h - pad)
            path.moveTo(w - pad - len, h - pad); path.lineTo(w - pad, h - pad); path.lineTo(w - pad, h - pad - len)
        } else {
            // 四角向内收缩图标
            val inPad = pad + len
            path.moveTo(pad, inPad); path.lineTo(inPad, inPad); path.lineTo(inPad, pad)
            path.moveTo(w - inPad, pad); path.lineTo(w - inPad, inPad); path.lineTo(w - pad, inPad)
            path.moveTo(pad, h - inPad); path.lineTo(inPad, h - inPad); path.lineTo(inPad, h - pad)
            path.moveTo(w - inPad, h - pad); path.lineTo(w - inPad, h - inPad); path.lineTo(w - pad, h - inPad)
        }
        drawPath(path, color = Color.White, style = stroke)
    }
}
