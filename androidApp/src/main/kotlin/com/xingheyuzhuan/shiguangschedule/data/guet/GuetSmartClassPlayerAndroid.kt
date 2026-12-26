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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

private val BILI_ACCENT = Color(0xFF00A1D6)
private val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f)
private const val LONG_PRESS_BOOST_SPEED = 3.0f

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

@OptIn(UnstableApi::class)
private fun createSmartClassExoPlayer(context: Context): ExoPlayer {
    val dataSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(SMARTCLASS_PLAYER_UA)
        .setAllowCrossProtocolRedirects(true)
        .setDefaultRequestProperties(
            mapOf(
                "Referer" to "${GuetSmartClassClient.ORIGIN}/",
                "Origin" to GuetSmartClassClient.ORIGIN
            )
        )
    return ExoPlayer.Builder(context.applicationContext)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .build()
        .apply {
            playWhenReady = true
        }
}

/**
 * B 站风格原生 Compose 视频播放器（基于 Media3 ExoPlayer）：
 * - 跨半屏/全屏复用同一 ExoPlayer 实例，切换全屏零重载无缝续播；
 * - 单击显隐控制条、双击暂停/继续、长按 3.0x 倍速快进、左右滑动精准调进度；
 * - 7 档倍速弹出选择菜单（0.5x ~ 3.0x）；
 * - 内嵌 B 站风格 CC 字幕（复用平台 AI 语音全文，支持一键开关）。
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

    // 跨半屏/全屏复用同一个 ExoPlayer 实例，彻底杜绝切全屏重置播放
    val exoPlayer = remember(controller) {
        (controller.platformPlayer as? ExoPlayer) ?: createSmartClassExoPlayer(context).also { p ->
            controller.platformPlayer = p
            controller.onRelease = { p.release() }
        }
    }

    var errorMessage by remember(url) { mutableStateOf<String?>(null) }
    var isPlaying by remember(exoPlayer) { mutableStateOf(exoPlayer.isPlaying || exoPlayer.playWhenReady) }
    var isBuffering by remember(exoPlayer) { mutableStateOf(exoPlayer.playbackState == Player.STATE_BUFFERING) }
    var currentPosMs by remember(exoPlayer) { mutableLongStateOf(exoPlayer.currentPosition.coerceAtLeast(0L)) }
    var durationMs by remember(exoPlayer) { mutableLongStateOf(exoPlayer.duration.coerceAtLeast(0L)) }

    var isSliderSeeking by remember { mutableStateOf(false) }
    var sliderDraftMs by remember { mutableLongStateOf(0L) }

    // 左右滑动调进度状态
    var containerWidthPx by remember { mutableFloatStateOf(1f) }
    var isHorizontalDragging by remember { mutableStateOf(false) }
    var dragStartPosMs by remember { mutableLongStateOf(0L) }
    var dragDeltaMs by remember { mutableLongStateOf(0L) }

    // 长按 3.0x 快进状态
    var isLongPressBoosting by remember { mutableStateOf(false) }

    // 倍速菜单与 CC 字幕状态（挂在 controller 上跨全屏保持）
    var playbackSpeed by remember(controller) { mutableFloatStateOf(controller.currentSpeed) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var ccEnabled by remember(controller) { mutableStateOf(controller.ccEnabled) }
    var subtitles by remember(controller) { mutableStateOf(controller.subtitles) }

    var showControls by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableLongStateOf(0L) }

    // 仅当真正切换了新的流 URL 时才重新 prepare，切全屏时不重载
    LaunchedEffect(url, exoPlayer) {
        errorMessage = null
        if (url.isNotBlank() && controller.loadedUrl != url) {
            controller.loadedUrl = url
            isBuffering = true
            currentPosMs = 0L
            durationMs = 0L
            exoPlayer.setMediaItem(MediaItem.fromUri(url))
            exoPlayer.setPlaybackSpeed(playbackSpeed)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } else {
            currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            val dur = exoPlayer.duration
            if (dur > 0L) durationMs = dur
            isPlaying = exoPlayer.isPlaying
            isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING
        }
    }

    // 250ms 刷新一次进度条与 CC 字幕时间点
    LaunchedEffect(exoPlayer) {
        while (true) {
            if (!isSliderSeeking && !isHorizontalDragging) {
                currentPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            }
            val dur = exoPlayer.duration
            if (dur > 0L) durationMs = dur
            delay(250L)
        }
    }

    // 播放中无操作 3.5 秒自动收起控制浮层
    LaunchedEffect(showControls, isPlaying, isSliderSeeking, showSpeedMenu, interactionTick) {
        if (showControls && isPlaying && !isSliderSeeking && !showSpeedMenu) {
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
            val clamped = speed.coerceIn(0.5f, 3.0f)
            playbackSpeed = clamped
            controller.currentSpeed = clamped
            exoPlayer.setPlaybackSpeed(clamped)
        }
        controller.onSubtitlesChanged = { segs ->
            subtitles = segs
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
            // 若在长按快进中途视图销毁，先恢复倍速；不在此处 release ExoPlayer（由详情页离开时统一 release）
            if (isLongPressBoosting) {
                exoPlayer.setPlaybackSpeed(playbackSpeed)
            }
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

    val applySpeed: (Float) -> Unit = { speed ->
        playbackSpeed = speed
        controller.currentSpeed = speed
        exoPlayer.setPlaybackSpeed(speed)
        showSpeedMenu = false
        interactionTick++
    }

    val activeSubtitle = remember(subtitles, currentPosMs, ccEnabled) {
        if (!ccEnabled || subtitles.isEmpty()) null
        else GuetSmartClassParser.findActiveSubtitle(subtitles, (currentPosMs / 1000L).toInt())
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .onSizeChanged { sz ->
                if (sz.width > 0) containerWidthPx = sz.width.toFloat()
            }
            // 手势层 1：单击显隐 / 双击暂停继续 / 长按 3.0x 倍速快进（松手恢复原倍速）
            .pointerInput(isLive, playbackSpeed, showSpeedMenu) {
                detectTapGestures(
                    onTap = {
                        if (showSpeedMenu) {
                            showSpeedMenu = false
                        } else {
                            showControls = !showControls
                        }
                        interactionTick++
                    },
                    onDoubleTap = {
                        showSpeedMenu = false
                        togglePlayPause()
                        showControls = true
                    },
                    onLongPress = {
                        if (!isLive && !showSpeedMenu) {
                            isLongPressBoosting = true
                            exoPlayer.setPlaybackSpeed(LONG_PRESS_BOOST_SPEED)
                            if (!exoPlayer.isPlaying) exoPlayer.play()
                        }
                    },
                    onPress = {
                        try {
                            tryAwaitRelease()
                        } finally {
                            if (isLongPressBoosting) {
                                isLongPressBoosting = false
                                exoPlayer.setPlaybackSpeed(playbackSpeed)
                            }
                        }
                    }
                )
            }
            // 手势层 2：左右滑动调节播放进度（仅非直播且有总时长时生效）
            .pointerInput(isLive, durationMs) {
                if (isLive || durationMs <= 0L) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = {
                        showSpeedMenu = false
                        isHorizontalDragging = true
                        dragStartPosMs = exoPlayer.currentPosition.coerceAtLeast(0L)
                        dragDeltaMs = 0L
                    },
                    onHorizontalDrag = { _, dragAmount ->
                        // 划满屏幕宽度约对应 90 秒（长视频顺手，短视频不超过总时长）
                        val spanMs = minOf(90_000L, durationMs.coerceAtLeast(15_000L))
                        val delta = (dragAmount / containerWidthPx.coerceAtLeast(1f) * spanMs).toLong()
                        dragDeltaMs += delta
                    },
                    onDragEnd = {
                        if (isHorizontalDragging) {
                            val target = (dragStartPosMs + dragDeltaMs).coerceIn(0L, durationMs)
                            exoPlayer.seekTo(target)
                            currentPosMs = target
                            isHorizontalDragging = false
                            interactionTick++
                        }
                    },
                    onDragCancel = {
                        isHorizontalDragging = false
                    }
                )
            }
    ) {
        // 底层纯视频画面（复用同一 ExoPlayer 实例，切全屏仅重绑 PlayerView）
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
        if (isBuffering && errorMessage == null && !isHorizontalDragging) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 2.5.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(34.dp)
            )
        }

        // 顶部居中：长按 3.0x 快进提示胶囊
        AnimatedVisibility(
            visible = isLongPressBoosting,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = if (isFullscreen) 18.dp else 10.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(999.dp)
            ) {
                Text(
                    text = "» 3.0x 倍速播放中",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }

        // 画面中央：左右滑动调进度实时预览胶囊
        if (isHorizontalDragging && durationMs > 0L) {
            val previewMs = (dragStartPosMs + dragDeltaMs).coerceIn(0L, durationMs)
            val deltaSec = ((previewMs - dragStartPosMs) / 1000L)
            val sign = if (deltaSec >= 0) "+" else ""
            Surface(
                color = Color.Black.copy(alpha = 0.78f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "${formatPlayerTime(previewMs)} / ${formatPlayerTime(durationMs)}",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${sign}${deltaSec}s",
                        color = BILI_ACCENT,
                        fontSize = 12.sp
                    )
                }
            }
        }

        // 内嵌 B 站风格 CC 字幕条（位于画面底部居中，控制栏显示时自动避让）
        activeSubtitle?.let { seg ->
            Surface(
                color = Color.Black.copy(alpha = 0.62f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(
                        start = if (isFullscreen) 48.dp else 14.dp,
                        end = if (isFullscreen) 48.dp else 14.dp,
                        bottom = if (showControls) (if (isFullscreen) 58.dp else 46.dp) else (if (isFullscreen) 18.dp else 10.dp)
                    )
            ) {
                Text(
                    text = seg.text,
                    color = Color.White,
                    fontSize = if (isFullscreen) 15.sp else 12.sp,
                    lineHeight = if (isFullscreen) 20.sp else 16.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        // B 站风格渐变控制浮层
        AnimatedVisibility(
            visible = showControls && !showSpeedMenu,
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

                // 底部渐变控制栏：播放/暂停 + 进度条/时间 + CC字幕 + 倍速菜单 + 右下角全屏
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.80f))
                            )
                        )
                        .padding(
                            horizontal = if (isFullscreen) 16.dp else 6.dp,
                            vertical = if (isFullscreen) 10.dp else 4.dp
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable { togglePlayPause() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isPlaying) PauseIcon(Modifier.size(18.dp)) else PlayIcon(Modifier.size(18.dp))
                    }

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
                        val displayPos = if (isSliderSeeking) sliderDraftMs else currentPosMs
                        Text(
                            text = formatPlayerTime(displayPos),
                            color = Color.White,
                            fontSize = 11.sp
                        )
                        Slider(
                            value = displayPos.toFloat().coerceIn(0f, durationMs.toFloat()),
                            onValueChange = { v ->
                                isSliderSeeking = true
                                sliderDraftMs = v.toLong()
                                interactionTick++
                            },
                            onValueChangeFinished = {
                                exoPlayer.seekTo(sliderDraftMs)
                                currentPosMs = sliderDraftMs
                                isSliderSeeking = false
                                interactionTick++
                            },
                            valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = BILI_ACCENT,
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

                    // B 站风格 CC 字幕开关（当前场次有 AI 字幕时显示）
                    if (subtitles.isNotEmpty()) {
                        Spacer(Modifier.width(2.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    ccEnabled = !ccEnabled
                                    controller.ccEnabled = ccEnabled
                                    interactionTick++
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "字幕",
                                color = if (ccEnabled) BILI_ACCENT else Color.White.copy(alpha = 0.72f),
                                fontSize = 12.sp,
                                fontWeight = if (ccEnabled) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }

                    // 倍速选择菜单触发按钮
                    if (!isLive) {
                        Spacer(Modifier.width(2.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    showSpeedMenu = true
                                    interactionTick++
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            val label = if (playbackSpeed == 1.0f) "倍速" else "${playbackSpeed}x"
                            Text(
                                text = label,
                                color = if (playbackSpeed != 1.0f) BILI_ACCENT else Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    // 最右下角：标准全屏 / 退出全屏图标按钮
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable {
                                interactionTick++
                                onToggleFullscreen()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        FullscreenIcon(
                            isFullscreen = isFullscreen,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // 右侧弹出式 7 档倍速选择菜单（0.5x ~ 3.0x）
        AnimatedVisibility(
            visible = showSpeedMenu,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
                    .clickable { showSpeedMenu = false }
            ) {
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(if (isFullscreen) 136.dp else 108.dp)
                        .background(Color.Black.copy(alpha = 0.85f))
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "播放倍速",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                    SPEED_OPTIONS.forEach { sp ->
                        val selected = kotlin.math.abs(sp - playbackSpeed) < 0.05f
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { applySpeed(sp) }
                                .padding(vertical = if (isFullscreen) 10.dp else 7.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${sp}x",
                                color = if (selected) BILI_ACCENT else Color.White,
                                fontSize = if (isFullscreen) 15.sp else 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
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
            path.moveTo(pad, pad + len); path.lineTo(pad, pad); path.lineTo(pad + len, pad)
            path.moveTo(w - pad - len, pad); path.lineTo(w - pad, pad); path.lineTo(w - pad, pad + len)
            path.moveTo(pad, h - pad - len); path.lineTo(pad, h - pad); path.lineTo(pad + len, h - pad)
            path.moveTo(w - pad - len, h - pad); path.lineTo(w - pad, h - pad); path.lineTo(w - pad, h - pad - len)
        } else {
            val inPad = pad + len
            path.moveTo(pad, inPad); path.lineTo(inPad, inPad); path.lineTo(inPad, pad)
            path.moveTo(w - inPad, pad); path.lineTo(w - inPad, inPad); path.lineTo(w - pad, inPad)
            path.moveTo(pad, h - inPad); path.lineTo(inPad, h - inPad); path.lineTo(inPad, h - pad)
            path.moveTo(w - inPad, h - pad); path.lineTo(w - inPad, h - inPad); path.lineTo(w - pad, h - inPad)
        }
        drawPath(path, color = Color.White, style = stroke)
    }
}
