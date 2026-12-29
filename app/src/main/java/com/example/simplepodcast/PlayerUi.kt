package com.example.simplepodcast

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas as ComposeCanvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Forward30
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import kotlinx.coroutines.launch
import kotlin.math.abs

@Stable
class ScrubState(initialMs: Long) {
    var pressing by mutableStateOf(false)
    var dragging by mutableStateOf(false)
    var scrubMs by mutableFloatStateOf(initialMs.toFloat())
    val active: Boolean get() = pressing || dragging
    val displayMs: Long get() = scrubMs.toLong().coerceAtLeast(0L)
}

@Composable
fun rememberScrubState(
    episodeKey: String?,
    positionMs: Long,
    durationMs: Long
): ScrubState {
    val scrubState = remember { ScrubState(positionMs) }
    val maxMs = durationMs.toFloat().coerceAtLeast(1f)
    LaunchedEffect(episodeKey, positionMs, durationMs, scrubState.dragging) {
        if (!scrubState.dragging) {
            scrubState.scrubMs = if (durationMs > 0L) {
                positionMs.toFloat().coerceIn(0f, maxMs)
            } else {
                0f
            }
        }
    }
    return scrubState
}

/**
 * Precision tactile audio scrub bar supporting tap-to-seek, horizontal scrubbing,
 * hover/press track expansion, and subtle haptic ticks.
 */
@Composable
fun AudioScrubBar(
    scrubState: ScrubState,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    enabled: Boolean = durationMs > 0L,
    activeTrackColor: Color = InkPrimary.copy(alpha = 0.88f),
    inactiveTrackColor: Color = Color(0x33FFFFFF),
    thumbColor: Color = InkPrimary,
    haloColor: Color = Accent
) {
    val haptic = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val maxMs = durationMs.toFloat().coerceAtLeast(1f)
    val fraction = if (durationMs > 0L) (scrubState.scrubMs / maxMs).coerceIn(0f, 1f) else 0f

    val trackHeight by animateDpAsState(
        targetValue = when {
            compact && scrubState.active -> 5.dp
            compact -> 2.5.dp
            scrubState.active -> 7.dp
            else -> 4.dp
        },
        animationSpec = if (reducedMotion) snap() else tween(140, easing = EaseOutExpo),
        label = "scrubTrackHeight"
    )
    val thumbRadius by animateDpAsState(
        targetValue = when {
            compact && scrubState.active -> 6.dp
            compact -> 0.dp
            scrubState.active -> 9.dp
            else -> 6.dp
        },
        animationSpec = if (reducedMotion) snap() else Springs.snap(),
        label = "scrubThumbRadius"
    )
    val haloAlpha by animateFloatAsState(
        targetValue = if (scrubState.active && !compact) 0.24f else 0f,
        animationSpec = if (reducedMotion) snap() else tween(140, easing = EaseOutExpo),
        label = "scrubHaloAlpha"
    )
    val animatedActiveColor by animateColorAsState(
        targetValue = if (!compact && scrubState.active) Accent else activeTrackColor,
        animationSpec = if (reducedMotion) snap() else tween(140),
        label = "scrubActiveColor"
    )

    val containerHeight = if (compact) 16.dp else 36.dp

    Box(
        modifier = modifier
            .height(containerHeight)
            .semantics(mergeDescendants = true) {
                progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f)
                if (enabled && durationMs > 0L) {
                    setProgress { targetFraction ->
                        val clamped = targetFraction.coerceIn(0f, 1f)
                        val targetMs = (clamped * maxMs).toLong().coerceIn(0L, durationMs)
                        scrubState.scrubMs = targetMs.toFloat()
                        onSeek(targetMs)
                        true
                    }
                }
            }
            .pointerInput(enabled, durationMs) {
                if (!enabled || durationMs <= 0L) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    fun xToMs(x: Float): Float = (x / width).coerceIn(0f, 1f) * maxMs

                    scrubState.pressing = true
                    val dragStart = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                        change.consume()
                    }
                    if (dragStart != null) {
                        scrubState.dragging = true
                        scrubState.scrubMs = xToMs(dragStart.position.x)
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        var lastHapticMs = scrubState.scrubMs
                        val completed = horizontalDrag(dragStart.id) { change ->
                            change.consume()
                            val next = xToMs(change.position.x)
                            if (abs(next - lastHapticMs) > maxMs * 0.025f) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                lastHapticMs = next
                            }
                            scrubState.scrubMs = next
                        }
                        if (completed) {
                            onSeek(scrubState.displayMs.coerceIn(0L, durationMs))
                        }
                        scrubState.dragging = false
                        scrubState.pressing = false
                    } else {
                        val upChange = currentEvent.changes.firstOrNull { it.id == down.id }
                        val movedVertically = upChange != null &&
                            abs(upChange.position.y - down.position.y) > viewConfiguration.touchSlop
                        if (upChange != null && !upChange.pressed && !upChange.isConsumed && !movedVertically) {
                            val target = xToMs(upChange.position.x).toLong().coerceIn(0L, durationMs)
                            scrubState.scrubMs = target.toFloat()
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSeek(target)
                        }
                        scrubState.pressing = false
                    }
                }
            }
    ) {
        ComposeCanvas(modifier = Modifier.fillMaxSize()) {
            val trackH = trackHeight.toPx()
            val thumbR = thumbRadius.toPx()
            val centerY = if (compact) (trackH / 2f).coerceAtLeast(thumbR.coerceAtLeast(1.5f)) else size.height / 2f
            val padX = if (compact) 0f else 6.dp.toPx()
            val usableW = (size.width - padX * 2f).coerceAtLeast(1f)
            val corner = CornerRadius(trackH / 2f, trackH / 2f)

            drawRoundRect(
                color = inactiveTrackColor,
                topLeft = Offset(padX, centerY - trackH / 2f),
                size = Size(usableW, trackH),
                cornerRadius = corner
            )
            val activeW = usableW * fraction
            if (activeW > 0f) {
                drawRoundRect(
                    color = animatedActiveColor,
                    topLeft = Offset(padX, centerY - trackH / 2f),
                    size = Size(activeW, trackH),
                    cornerRadius = corner
                )
            }
            if (thumbR > 0f) {
                val thumbX = padX + activeW
                if (haloAlpha > 0f) {
                    drawCircle(
                        color = haloColor.copy(alpha = haloAlpha),
                        radius = thumbR + 7.dp.toPx(),
                        center = Offset(thumbX, centerY)
                    )
                }
                drawCircle(
                    color = if (!compact && scrubState.active) InkPrimary else thumbColor,
                    radius = thumbR,
                    center = Offset(thumbX, centerY)
                )
            }
        }
    }
}

/** Docked bottom console with cover thumbnail, top hairline scrub bar, and swipe-up reveal. */
@Composable
fun MiniPlayer(
    state: UiState,
    vm: PodcastViewModel,
    cover: ImageBitmap,
    onOpenPlayer: () -> Unit
) {
    val current = state.feed.episodes.firstOrNull { it.guid == state.playingGuid }
    val durationMs = state.durationMs.takeIf { it > 0L }
        ?: parseDurationMs(current?.duration.orEmpty())
    val scrubState = rememberScrubState(state.playingGuid, state.positionMs, durationMs)
    val displayPos = if (current != null && durationMs > 0L) scrubState.displayMs else state.positionMs

    val haptic = LocalHapticFeedback.current
    val reducedMotion = rememberReducedMotion()
    val density = LocalDensity.current
    val swipeUpThresholdPx = with(density) { 26.dp.toPx() }

    val thumbScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1f else 0.94f,
        animationSpec = if (reducedMotion) snap() else Springs.snap(),
        label = "miniThumbScale"
    )
    val speedInteraction = remember { MutableInteractionSource() }
    val playInteraction = remember { MutableInteractionSource() }
    val speedCustom = abs(state.speed - 1f) > 0.01f

    Surface(color = Rail, shadowElevation = 0.dp) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(current != null) {
                        if (current == null) return@pointerInput
                        var dySum = 0f
                        var opened = false
                        detectVerticalDragGestures(
                            onDragStart = {
                                dySum = 0f
                                opened = false
                            },
                            onVerticalDrag = { _, dragAmount ->
                                dySum += dragAmount
                                if (!opened && dySum < -swipeUpThresholdPx) {
                                    opened = true
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onOpenPlayer()
                                }
                            }
                        )
                    }
                    .clickable(enabled = current != null, onClick = onOpenPlayer)
                    .padding(start = 14.dp, end = 12.dp, top = 13.dp, bottom = 11.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .graphicsLayer {
                            scaleX = thumbScale
                            scaleY = thumbScale
                        }
                        .clip(RoundedCornerShape(10.dp))
                        .border(0.5.dp, LineSubtle, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    EpisodeArtwork(
                        imageUrl = current?.imageUrl?.ifBlank { state.feed.imageUrl },
                        fallbackCover = cover,
                        contentDescription = current?.title ?: "三角铁",
                        modifier = Modifier.fillMaxSize().alpha(if (current != null) 1f else 0.65f)
                    )
                    if (state.isBuffering && current != null) {
                        Box(
                            modifier = Modifier.fillMaxSize().background(Color(0x66070709)),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = Accent,
                                strokeWidth = 2.dp
                            )
                        }
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    AnimatedContent(
                        targetState = current,
                        contentKey = { it?.guid ?: "none" },
                        transitionSpec = {
                            if (reducedMotion) {
                                fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                            } else {
                                (fadeIn(tween(200, easing = EaseOutExpo)) +
                                    slideInVertically(tween(200, easing = EaseOutExpo)) { it / 3 })
                                    .togetherWith(
                                        fadeOut(tween(130, easing = EaseInExit)) +
                                            slideOutVertically(tween(130, easing = EaseInExit)) { -it / 3 }
                                    )
                            }
                        },
                        label = "miniTitle"
                    ) { ep ->
                        Text(
                            text = ep?.title ?: "选择一集开始收听",
                            style = MaterialTheme.typography.titleSmall,
                            color = if (ep != null) InkPrimary else InkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Spacer(Modifier.height(2.dp))

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = formatTime(displayPos),
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = if (scrubState.active) InkPrimary else InkSecondary
                        )
                        Text(
                            text = " / ${formatTime(durationMs)}",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = InkMuted
                        )
                        if (state.sleepSecondsLeft > 0) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                imageVector = Icons.Default.Bedtime,
                                contentDescription = null,
                                tint = Accent,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(Modifier.width(2.dp))
                            Text(
                                text = formatTime(state.sleepSecondsLeft * 1000L),
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = Accent
                            )
                        }
                    }
                }

                Spacer(Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (speedCustom) AccentContainer else CardHover,
                    modifier = Modifier
                        .pressScale(speedInteraction, pressedScale = 0.92f)
                        .clip(RoundedCornerShape(8.dp))
                        .border(0.5.dp, LineSubtle, RoundedCornerShape(8.dp))
                        .clickable(
                            interactionSource = speedInteraction,
                            indication = null
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            vm.cycleSpeed()
                        }
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = state.speed,
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(tween(100)) togetherWith fadeOut(tween(100))
                                } else {
                                    (fadeIn(tween(160, easing = EaseOutExpo)) +
                                        scaleIn(tween(160, easing = EaseOutExpo), initialScale = 0.88f))
                                        .togetherWith(fadeOut(tween(110, easing = EaseInExit)))
                                }
                            },
                            label = "miniSpeed"
                        ) { spd ->
                            Text(
                                text = formatSpeed(spd),
                                style = MaterialTheme.typography.labelMedium.tabular(),
                                color = if (speedCustom) Accent else InkSecondary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }

                Spacer(Modifier.width(8.dp))

                Surface(
                    shape = CircleShape,
                    color = if (current != null && state.isPlaying) Accent else CardHover,
                    modifier = Modifier
                        .size(40.dp)
                        .pressScale(playInteraction, pressedScale = 0.90f)
                        .clip(CircleShape)
                        .border(
                            0.5.dp,
                            if (current != null && state.isPlaying) Accent else LineSubtle,
                            CircleShape
                        )
                        .clickable(
                            interactionSource = playInteraction,
                            indication = null
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            vm.togglePlay()
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        AnimatedContent(
                            targetState = state.isPlaying,
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(tween(100)) togetherWith fadeOut(tween(100))
                                } else {
                                    (fadeIn(tween(160, easing = EaseOutExpo)) +
                                        scaleIn(tween(160, easing = EaseOutExpo), initialScale = 0.78f))
                                        .togetherWith(
                                            fadeOut(tween(100, easing = EaseInExit)) +
                                                scaleOut(tween(100, easing = EaseInExit), targetScale = 0.78f)
                                        )
                                }
                            },
                            label = "miniPlayIcon"
                        ) { playing ->
                            Icon(
                                imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playing) "暂停" else "播放",
                                tint = if (current != null && playing) Color.White else Accent,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }
            }

            // Top hairline divider / scrubbable track overlaid cleanly without pushing the row down
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
            ) {
                HorizontalDivider(color = LineSubtle)
                if (current != null && durationMs > 0L) {
                    AudioScrubBar(
                        scrubState = scrubState,
                        durationMs = durationMs,
                        onSeek = { vm.seekTo(it) },
                        compact = true,
                        activeTrackColor = Accent,
                        inactiveTrackColor = InactiveTrack,
                        thumbColor = Accent,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (state.isBuffering && current != null) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = Accent,
                        trackColor = Color.Transparent
                    )
                }
            }
        }
    }
}

/** Full-screen dark acoustic player with pull-to-dismiss, breathing artwork, and precision scrubbing. */
@Composable
fun PlayerScreen(
    state: UiState,
    vm: PodcastViewModel,
    cover: ImageBitmap,
    blurredCover: ImageBitmap,
    onBack: () -> Unit
) {
    val current = state.sortedEpisodes.firstOrNull { it.guid == state.playingGuid }
        ?: state.feed.episodes.firstOrNull { it.guid == state.playingGuid }
    val currentIndex = state.sortedEpisodes.indexOfFirst { it.guid == state.playingGuid }
    val totalCount = state.sortedEpisodes.size
    val canPrev = currentIndex > 0
    val canNext = currentIndex in 0 until state.sortedEpisodes.lastIndex

    val durationMs = state.durationMs.takeIf { it > 0L }
        ?: parseDurationMs(current?.duration.orEmpty())
    val scrubState = rememberScrubState(state.playingGuid, state.positionMs, durationMs)
    var showQueue by rememberSaveable { mutableStateOf(false) }

    val reducedMotion = rememberReducedMotion()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 140.dp.toPx() }
    val dragOffsetY = remember { Animatable(0f) }

    // One-shot staggered reveal on open (content stays directly accessible when reducedMotion).
    var entered by remember { mutableStateOf(reducedMotion) }
    LaunchedEffect(Unit) { entered = true }
    val artEnterAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = if (reducedMotion) snap() else tween(260, easing = EaseOutExpo),
        label = "artEnterAlpha"
    )
    val controlsEnterOffset by animateFloatAsState(
        targetValue = if (entered) 0f else with(density) { 18.dp.toPx() },
        animationSpec = if (reducedMotion) snap() else tween(320, delayMillis = 45, easing = EaseOutExpo),
        label = "controlsEnterOffset"
    )

    val artPlaybackScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1f else 0.93f,
        animationSpec = if (reducedMotion) snap() else Springs.glide(),
        label = "artPlaybackScale"
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (state.isPlaying) 0.16f else 0.05f,
        animationSpec = if (reducedMotion) snap() else tween(360, easing = EaseOutExpo),
        label = "glowAlpha"
    )

    val nestedScrollConnection = remember(dismissThresholdPx, reducedMotion) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && dragOffsetY.value > 0f && available.y < 0f) {
                    val consumed = available.y.coerceAtLeast(-dragOffsetY.value)
                    scope.launch { dragOffsetY.snapTo((dragOffsetY.value + consumed).coerceAtLeast(0f)) }
                    return Offset(0f, consumed)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && !showQueue) {
                    val next = (dragOffsetY.value + available.y).coerceAtLeast(0f)
                    scope.launch { dragOffsetY.snapTo(next) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (dragOffsetY.value > 0f) {
                    if (dragOffsetY.value > dismissThresholdPx || available.y > 900f) {
                        onBack()
                    } else {
                        if (reducedMotion) dragOffsetY.snapTo(0f) else dragOffsetY.animateTo(0f, Springs.glide())
                    }
                    return available
                }
                return Velocity.Zero
            }
        }
    }

    BackHandler {
        if (showQueue) showQueue = false else onBack()
    }

    val pullFade = (1f - dragOffsetY.value / (dismissThresholdPx * 3.5f)).coerceIn(0.45f, 1f)
    val pullScale = (1f - dragOffsetY.value / 4500f).coerceIn(0.95f, 1f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationY = dragOffsetY.value
                alpha = pullFade
            }
            .background(Canvas)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {}
    ) {
        BlurredEpisodeBackdrop(
            imageUrl = current?.imageUrl?.ifBlank { state.feed.imageUrl },
            fallbackCover = cover,
            fallbackBlurred = blurredCover,
            modifier = Modifier.fillMaxSize()
        )
        Box(Modifier.fillMaxSize().background(Color(0xB3070709)))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
        ) {
            // Top bar with drag handle + collapse chevron + show title + track index
            val headerInteraction = remember { MutableInteractionSource() }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .pointerInput(showQueue, dismissThresholdPx, reducedMotion) {
                        if (showQueue) return@pointerInput
                        val tracker = VelocityTracker()
                        detectVerticalDragGestures(
                            onDragStart = { tracker.resetTracking() },
                            onVerticalDrag = { change, dragAmount ->
                                change.consume()
                                tracker.addPosition(change.uptimeMillis, change.position)
                                val next = (dragOffsetY.value + dragAmount).coerceAtLeast(0f)
                                scope.launch { dragOffsetY.snapTo(next) }
                            },
                            onDragEnd = {
                                val vy = tracker.calculateVelocity().y
                                if (dragOffsetY.value > dismissThresholdPx || vy > 900f) {
                                    onBack()
                                } else {
                                    scope.launch {
                                        if (reducedMotion) dragOffsetY.snapTo(0f)
                                        else dragOffsetY.animateTo(0f, Springs.glide())
                                    }
                                }
                            },
                            onDragCancel = {
                                scope.launch {
                                    if (reducedMotion) dragOffsetY.snapTo(0f)
                                    else dragOffsetY.animateTo(0f, Springs.glide())
                                }
                            }
                        )
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    interactionSource = headerInteraction,
                    modifier = Modifier.size(44.dp).pressScale(headerInteraction, 0.90f)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "收起",
                        tint = InkPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .width(34.dp)
                            .height(3.5.dp)
                            .clip(CircleShape)
                            .background(Color(0x33FFFFFF))
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (state.isPlaying) Accent else InkMuted)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = state.feed.title.ifBlank { "三角铁" },
                            style = MaterialTheme.typography.labelMedium,
                            color = InkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Box(
                    modifier = Modifier.width(44.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    if (currentIndex >= 0 && totalCount > 0) {
                        Text(
                            text = "${currentIndex + 1}/$totalCount",
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            color = InkMuted,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .nestedScroll(nestedScrollConnection)
            ) {
                val isLandscape = maxWidth > maxHeight * 1.15f && maxHeight < 460.dp
                if (isLandscape) {
                    val artSize = min(216.dp, (maxHeight - 28.dp).coerceAtLeast(110.dp))
                    Row(
                        modifier = Modifier.fillMaxSize().padding(bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.graphicsLayer { alpha = artEnterAlpha },
                            contentAlignment = Alignment.Center
                        ) {
                            PlayerArtwork(
                                imageUrl = current?.imageUrl?.ifBlank { state.feed.imageUrl },
                                fallbackCover = cover,
                                artSize = artSize,
                                glowAlpha = glowAlpha,
                                scale = artPlaybackScale * pullScale
                            )
                        }
                        Spacer(Modifier.width(20.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState())
                                .graphicsLayer { translationY = controlsEnterOffset },
                            verticalArrangement = Arrangement.Center
                        ) {
                            PlayerEpisodeInfo(
                                episode = current,
                                trackDirection = state.trackDirection,
                                reducedMotion = reducedMotion,
                                textAlign = TextAlign.Start,
                                compact = true
                            )
                            Spacer(Modifier.height(6.dp))
                            PlayerControlConsole(
                                state = state,
                                current = current,
                                durationMs = durationMs,
                                canPrev = canPrev,
                                canNext = canNext,
                                showQueue = showQueue,
                                scrubState = scrubState,
                                reducedMotion = reducedMotion,
                                compact = true,
                                vm = vm,
                                onOpenQueue = { showQueue = true }
                            )
                        }
                    }
                } else {
                    val artSize = min(
                        268.dp,
                        min(maxWidth - 16.dp, (maxHeight * 0.40f).coerceAtLeast(120.dp))
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = maxHeight)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(Modifier.height(8.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { alpha = artEnterAlpha },
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            PlayerArtwork(
                                imageUrl = current?.imageUrl?.ifBlank { state.feed.imageUrl },
                                fallbackCover = cover,
                                artSize = artSize,
                                glowAlpha = glowAlpha,
                                scale = artPlaybackScale * pullScale
                            )
                            Spacer(Modifier.height(18.dp))
                            PlayerEpisodeInfo(
                                episode = current,
                                trackDirection = state.trackDirection,
                                reducedMotion = reducedMotion,
                                textAlign = TextAlign.Center,
                                compact = false
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer { translationY = controlsEnterOffset }
                        ) {
                            PlayerControlConsole(
                                state = state,
                                current = current,
                                durationMs = durationMs,
                                canPrev = canPrev,
                                canNext = canNext,
                                showQueue = showQueue,
                                scrubState = scrubState,
                                reducedMotion = reducedMotion,
                                compact = false,
                                vm = vm,
                                onOpenQueue = { showQueue = true }
                            )
                        }
                    }
                }
            }
        }

        // Animated right-edge queue drawer with backdrop fade & swipe-right dismiss
        AnimatedVisibility(
            visible = showQueue,
            enter = fadeIn(tween(if (reducedMotion) 120 else 220, easing = EaseOutExpo)),
            exit = fadeOut(tween(if (reducedMotion) 100 else 150, easing = EaseInExit))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { showQueue = false }
            )
        }

        AnimatedVisibility(
            visible = showQueue,
            enter = if (reducedMotion) {
                fadeIn(tween(120))
            } else {
                slideInHorizontally(tween(280, easing = EaseOutExpo)) { it } +
                    fadeIn(tween(180, easing = EaseOutExpo))
            },
            exit = if (reducedMotion) {
                fadeOut(tween(120))
            } else {
                slideOutHorizontally(tween(190, easing = EaseInExit)) { it } +
                    fadeOut(tween(140, easing = EaseInExit))
            }
        ) {
            Row(Modifier.fillMaxSize()) {
                Spacer(Modifier.weight(1f))
                QueueDrawer(
                    episodes = state.sortedEpisodes,
                    playingGuid = state.playingGuid,
                    savedPositions = state.savedPositions,
                    fallbackCover = cover,
                    feedImageUrl = state.feed.imageUrl,
                    onPick = { ep ->
                        vm.onQueueItemClick(ep)
                        showQueue = false
                    },
                    onClose = { showQueue = false }
                )
            }
        }
    }
}

@Composable
private fun PlayerArtwork(
    imageUrl: String?,
    fallbackCover: ImageBitmap,
    artSize: androidx.compose.ui.unit.Dp,
    glowAlpha: Float,
    scale: Float
) {
    Box(
        modifier = Modifier.size(artSize + 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Accent.copy(alpha = glowAlpha),
                            Color.Transparent
                        )
                    )
                )
        )
        EpisodeArtwork(
            imageUrl = imageUrl,
            fallbackCover = fallbackCover,
            contentDescription = "三角铁",
            modifier = Modifier
                .size(artSize)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(RoundedCornerShape(20.dp))
                .border(1.dp, LineSubtle, RoundedCornerShape(20.dp))
        )
    }
}

@Composable
private fun PlayerEpisodeInfo(
    episode: Episode?,
    trackDirection: Int,
    reducedMotion: Boolean,
    textAlign: TextAlign,
    compact: Boolean
) {
    val align = if (textAlign == TextAlign.Start) Alignment.Start else Alignment.CenterHorizontally
    AnimatedContent(
        targetState = episode,
        contentKey = { it?.guid ?: "none" },
        transitionSpec = { directionalSlideSpec(trackDirection, reducedMotion) },
        label = "playerEpisodeTitle"
    ) { ep ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = align
        ) {
            Text(
                text = ep?.title ?: "选择一集开始收听",
                style = (if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                    .copy(fontWeight = FontWeight.SemiBold),
                color = InkPrimary,
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = textAlign,
                modifier = Modifier.fillMaxWidth()
            )
            val meta = listOfNotNull(
                ep?.pubDate?.ifBlank { null },
                ep?.duration?.ifBlank { null }
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(if (compact) 3.dp else 6.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = InkSecondary,
                    textAlign = textAlign,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun PlayerControlConsole(
    state: UiState,
    current: Episode?,
    durationMs: Long,
    canPrev: Boolean,
    canNext: Boolean,
    showQueue: Boolean,
    scrubState: ScrubState,
    reducedMotion: Boolean,
    compact: Boolean,
    vm: PodcastViewModel,
    onOpenQueue: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    Column(modifier = Modifier.fillMaxWidth()) {
        if (current != null && durationMs > 0L) {
            AudioScrubBar(
                scrubState = scrubState,
                durationMs = durationMs,
                onSeek = { vm.seekTo(it) },
                compact = false,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            Spacer(Modifier.height(if (compact) 12.dp else 20.dp))
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatTime(
                    if (current != null && durationMs > 0L) scrubState.displayMs else state.positionMs
                ),
                style = MaterialTheme.typography.labelMedium.tabular(),
                color = if (scrubState.active) InkPrimary else InkSecondary
            )
            val centerHint = when {
                scrubState.dragging -> "松手跳转"
                state.isBuffering -> "缓冲中…"
                else -> ""
            }
            if (centerHint.isNotEmpty()) {
                Text(
                    text = centerHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (scrubState.dragging) Accent else InkMuted
                )
            }
            Text(
                text = formatTime(durationMs),
                style = MaterialTheme.typography.labelMedium.tabular(),
                color = InkSecondary
            )
        }

        Spacer(Modifier.height(if (compact) 10.dp else 20.dp))

        val prevInteraction = remember { MutableInteractionSource() }
        val rewInteraction = remember { MutableInteractionSource() }
        val playInteraction = remember { MutableInteractionSource() }
        val fwdInteraction = remember { MutableInteractionSource() }
        val nextInteraction = remember { MutableInteractionSource() }
        val mainBtnSize = if (compact) 56.dp else 68.dp
        val mainIconSize = if (compact) 28.dp else 34.dp

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.playAdjacent(-1)
                    },
                    enabled = canPrev,
                    interactionSource = prevInteraction,
                    modifier = Modifier.pressScale(prevInteraction, 0.88f, enabled = canPrev)
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipPrevious,
                        contentDescription = "上一集",
                        tint = InkPrimary.copy(alpha = if (canPrev) 1f else 0.32f),
                        modifier = Modifier.size(if (compact) 26.dp else 30.dp)
                    )
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.seekBy(-10_000L)
                    },
                    enabled = current != null && durationMs > 0L,
                    interactionSource = rewInteraction,
                    modifier = Modifier.pressScale(
                        rewInteraction,
                        0.88f,
                        enabled = current != null && durationMs > 0L
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Replay10,
                        contentDescription = "后退10秒",
                        tint = InkSecondary.copy(alpha = if (current != null && durationMs > 0L) 1f else 0.32f),
                        modifier = Modifier.size(if (compact) 24.dp else 28.dp)
                    )
                }
            }
            Box(Modifier.weight(1.25f), contentAlignment = Alignment.Center) {
                Surface(
                    modifier = Modifier
                        .size(mainBtnSize)
                        .pressScale(playInteraction, pressedScale = 0.90f)
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = playInteraction,
                            indication = null
                        ) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            vm.togglePlay()
                        },
                    color = Accent
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (state.isBuffering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(mainBtnSize - 8.dp),
                                color = Color.White.copy(alpha = 0.72f),
                                strokeWidth = 2.dp
                            )
                        }
                        AnimatedContent(
                            targetState = state.isPlaying,
                            transitionSpec = {
                                if (reducedMotion) {
                                    fadeIn(tween(100)) togetherWith fadeOut(tween(100))
                                } else {
                                    (fadeIn(tween(160, easing = EaseOutExpo)) +
                                        scaleIn(tween(160, easing = EaseOutExpo), initialScale = 0.75f))
                                        .togetherWith(
                                            fadeOut(tween(100, easing = EaseInExit)) +
                                                scaleOut(tween(100, easing = EaseInExit), targetScale = 0.75f)
                                        )
                                }
                            },
                            label = "playerMainPlayIcon"
                        ) { playing ->
                            Icon(
                                imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (playing) "暂停" else "播放",
                                tint = Color.White,
                                modifier = Modifier.size(mainIconSize)
                            )
                        }
                    }
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.seekBy(30_000L)
                    },
                    enabled = current != null && durationMs > 0L,
                    interactionSource = fwdInteraction,
                    modifier = Modifier.pressScale(
                        fwdInteraction,
                        0.88f,
                        enabled = current != null && durationMs > 0L
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Forward30,
                        contentDescription = "前进30秒",
                        tint = InkSecondary.copy(alpha = if (current != null && durationMs > 0L) 1f else 0.32f),
                        modifier = Modifier.size(if (compact) 24.dp else 28.dp)
                    )
                }
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                IconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.playAdjacent(1)
                    },
                    enabled = canNext,
                    interactionSource = nextInteraction,
                    modifier = Modifier.pressScale(nextInteraction, 0.88f, enabled = canNext)
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "下一集",
                        tint = InkPrimary.copy(alpha = if (canNext) 1f else 0.32f),
                        modifier = Modifier.size(if (compact) 26.dp else 30.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(if (compact) 12.dp else 22.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val speedCustom = abs(state.speed - 1f) > 0.01f
            UtilityPill(
                icon = Icons.Default.Speed,
                label = formatSpeed(state.speed),
                active = speedCustom,
                contentDescription = "切换倍速",
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    vm.cycleSpeed()
                },
                modifier = Modifier.weight(1f)
            )
            val sleepActive = state.sleepSecondsLeft > 0
            UtilityPill(
                icon = Icons.Default.Bedtime,
                label = if (sleepActive) formatTime(state.sleepSecondsLeft * 1000L) else "定时",
                active = sleepActive,
                contentDescription = "睡眠定时",
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    vm.cycleSleepTimer()
                },
                modifier = Modifier.weight(1f)
            )
            UtilityPill(
                icon = Icons.AutoMirrored.Filled.QueueMusic,
                label = "队列",
                active = showQueue,
                contentDescription = "播放队列",
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onOpenQueue()
                },
                modifier = Modifier.weight(1f)
            )
        }

        if (!compact) {
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun UtilityPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val reducedMotion = rememberReducedMotion()
    val bg by animateColorAsState(
        targetValue = if (active) AccentContainer else CardHover,
        animationSpec = if (reducedMotion) snap() else tween(160, easing = EaseOutExpo),
        label = "pillBg"
    )
    val fg by animateColorAsState(
        targetValue = if (active) Accent else InkSecondary,
        animationSpec = if (reducedMotion) snap() else tween(160, easing = EaseOutExpo),
        label = "pillFg"
    )

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        modifier = modifier
            .height(42.dp)
            .pressScale(interactionSource, pressedScale = 0.94f)
            .clip(RoundedCornerShape(12.dp))
            .border(0.5.dp, if (active) Accent.copy(alpha = 0.35f) else LineSubtle, RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClickLabel = contentDescription,
                onClick = onClick
            )
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = fg,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.tabular(),
                color = if (active) Accent else InkPrimary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

private fun directionalSlideSpec(direction: Int, reducedMotion: Boolean): ContentTransform {
    if (reducedMotion) {
        return fadeIn(tween(120)) togetherWith fadeOut(tween(120))
    }
    val dir = if (direction >= 0) 1 else -1
    return (slideInHorizontally(tween(240, easing = EaseOutExpo)) { width -> dir * width / 5 } +
        fadeIn(tween(220, easing = EaseOutExpo)))
        .togetherWith(
            slideOutHorizontally(tween(160, easing = EaseInExit)) { width -> -dir * width / 5 } +
                fadeOut(tween(140, easing = EaseInExit))
        )
}

@Composable
fun QueueDrawer(
    episodes: List<Episode>,
    playingGuid: String?,
    savedPositions: Map<String, Long>,
    fallbackCover: ImageBitmap,
    feedImageUrl: String,
    onPick: (Episode) -> Unit,
    onClose: () -> Unit
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotion()
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 100.dp.toPx() }
    val dragX = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        val idx = episodes.indexOfFirst { it.guid == playingGuid }
        if (idx > 0) {
            listState.scrollToItem((idx - 2).coerceAtLeast(0))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth(0.86f)
            .graphicsLayer { translationX = dragX.value }
            .background(Rail)
            .pointerInput(dismissThresholdPx, reducedMotion) {
                val tracker = VelocityTracker()
                detectHorizontalDragGestures(
                    onDragStart = { tracker.resetTracking() },
                    onHorizontalDrag = { change, dragAmount ->
                        if (dragX.value > 0f || dragAmount > 0f) {
                            change.consume()
                            tracker.addPosition(change.uptimeMillis, change.position)
                            val next = (dragX.value + dragAmount).coerceAtLeast(0f)
                            scope.launch { dragX.snapTo(next) }
                        }
                    },
                    onDragEnd = {
                        val vx = tracker.calculateVelocity().x
                        if (dragX.value > dismissThresholdPx || vx > 800f) {
                            onClose()
                        } else {
                            scope.launch {
                                if (reducedMotion) dragX.snapTo(0f) else dragX.animateTo(0f, Springs.glide())
                            }
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            if (reducedMotion) dragX.snapTo(0f) else dragX.animateTo(0f, Springs.glide())
                        }
                    }
                )
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {}
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "播放队列",
                style = MaterialTheme.typography.titleMedium,
                color = InkPrimary,
                modifier = Modifier.weight(1f).padding(start = 8.dp)
            )
            Text(
                "${episodes.size} 期",
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = InkMuted
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "关闭队列", tint = InkSecondary)
            }
        }
        HorizontalDivider(color = LineSubtle)
        LazyColumn(state = listState) {
            itemsIndexed(episodes, key = { index, ep -> "${ep.guid}#$index" }) { index, ep ->
                val pos = savedPositions[ep.guid] ?: 0L
                val isCurrent = ep.guid == playingGuid
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isCurrent) AccentContainer else Canvas)
                        .clickable { onPick(ep) }
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${index + 1}",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = if (isCurrent) Accent else InkMuted,
                            modifier = Modifier.width(30.dp)
                        )
                        EpisodeArtwork(
                            imageUrl = ep.imageUrl.ifBlank { feedImageUrl },
                            fallbackCover = fallbackCover,
                            contentDescription = ep.title,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(0.5.dp, LineSubtle, RoundedCornerShape(8.dp))
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                ep.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = InkPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            val meta = listOfNotNull(
                                ep.pubDate.ifBlank { null },
                                ep.duration.ifBlank { null }
                            ).joinToString(" · ")
                            if (meta.isNotBlank()) {
                                Text(
                                    meta,
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = InkSecondary
                                )
                            }
                            if (pos > 0L) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "上次听到 ${formatTime(pos)}",
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = Accent
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = LineSubtle)
            }
        }
    }
}
