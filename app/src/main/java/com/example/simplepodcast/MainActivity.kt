package com.example.simplepodcast

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    private val requestNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            MaterialTheme(colorScheme = DarkPalette) {
                val vm: PodcastViewModel = viewModel(
                    factory = object : ViewModelProvider.Factory {
                        @Suppress("UNCHECKED_CAST")
                        override fun <T : ViewModel> create(modelClass: Class<T>): T =
                            PodcastViewModel(application) as T
                    }
                )
                PodcastScreen(vm)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastScreen(vm: PodcastViewModel) {
    val state by vm.ui.collectAsState()
    val episodes = state.sortedEpisodes
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val coverPair = remember {
        val raw = BitmapFactory.decodeResource(context.resources, R.raw.cover)
        val blurredFallback = Bitmap.createScaledBitmap(raw, 24, 24, true).asImageBitmap()
        raw.asImageBitmap() to blurredFallback
    }
    val cover = coverPair.first
    val blurredCover = coverPair.second
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    val reducedMotion = rememberReducedMotion()
    val refreshInteraction = remember { MutableInteractionSource() }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Canvas,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Canvas,
                        titleContentColor = InkPrimary,
                        actionIconContentColor = InkSecondary
                    ),
                    title = {
                        Text(
                            text = state.feed.title.ifBlank { "三角铁" },
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.refresh(isManual = true)
                            },
                            interactionSource = refreshInteraction,
                            modifier = Modifier.pressScale(refreshInteraction, 0.90f)
                        ) {
                            AnimatedContent(
                                targetState = state.loading && episodes.isNotEmpty(),
                                transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(150)) },
                                label = "refreshState"
                            ) { refreshing ->
                                if (refreshing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = Accent,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(Icons.Default.Refresh, contentDescription = "刷新")
                                }
                            }
                        }
                    }
                )
            },
            bottomBar = {
                MiniPlayer(
                    state = state,
                    vm = vm,
                    cover = cover,
                    onOpenPlayer = { showPlayer = true }
                )
            }
        ) { padding ->
            Column(modifier = Modifier.padding(padding).fillMaxSize()) {
                if (state.loading && episodes.isEmpty()) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = Accent,
                        trackColor = LineSubtle
                    )
                }
                state.error?.let { msg ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0x26F87171))
                            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = msg,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { vm.dismissError() },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "关闭提示",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
                if (episodes.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                if (state.loading) "正在加载节目…" else "暂无可用节目",
                                style = MaterialTheme.typography.titleMedium,
                                color = InkPrimary
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "若长时间无响应，点右上角刷新重试",
                                style = MaterialTheme.typography.bodySmall,
                                color = InkSecondary
                            )
                        }
                    }
                } else {
                    LazyColumn {
                        item {
                            FeedHeader(feed = state.feed, cover = cover)
                            SortBar(
                                count = episodes.size,
                                descending = state.sortDescending,
                                onToggle = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    vm.toggleSort()
                                }
                            )
                        }
                        itemsIndexed(episodes, key = { index, ep -> "${ep.guid}#$index" }) { index, ep ->
                            EpisodeRow(
                                index = index + 1,
                                episode = ep,
                                feedImageUrl = state.feed.imageUrl,
                                fallbackCover = cover,
                                isPlaying = state.playingGuid == ep.guid && state.isPlaying,
                                isCurrent = state.playingGuid == ep.guid,
                                savedPosition = state.savedPositions[ep.guid] ?: 0L,
                                onRowClick = {
                                    vm.onEpisodeRowClick(ep)
                                    showPlayer = true
                                },
                                onPlayClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    vm.onEpisodePlayButtonClick(ep)
                                }
                            )
                            HorizontalDivider(color = LineSubtle)
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showPlayer,
            enter = if (reducedMotion) {
                fadeIn(tween(120))
            } else {
                slideInVertically(tween(340, easing = EaseOutExpo)) { it } +
                    fadeIn(tween(200, easing = EaseOutExpo))
            },
            exit = if (reducedMotion) {
                fadeOut(tween(120))
            } else {
                slideOutVertically(tween(220, easing = EaseInExit)) { it } +
                    fadeOut(tween(170, easing = EaseInExit))
            }
        ) {
            PlayerScreen(
                state = state,
                vm = vm,
                cover = cover,
                blurredCover = blurredCover,
                onBack = { showPlayer = false }
            )
        }
    }
}

@Composable
fun FeedHeader(feed: PodcastFeed, cover: ImageBitmap) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.Top
    ) {
        EpisodeArtwork(
            imageUrl = feed.imageUrl,
            fallbackCover = cover,
            contentDescription = feed.title.ifBlank { "三角铁" },
            modifier = Modifier
                .size(80.dp)
                .clip(RoundedCornerShape(14.dp))
                .border(0.5.dp, LineSubtle, RoundedCornerShape(14.dp))
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = feed.title.ifBlank { "三角铁" },
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (feed.author.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = CardHover,
                        modifier = Modifier.border(0.5.dp, LineSubtle, RoundedCornerShape(6.dp))
                    ) {
                        Text(
                            text = feed.author,
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSecondary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = "共 ${feed.episodes.size} 期",
                    style = MaterialTheme.typography.labelMedium.tabular(),
                    color = InkSecondary
                )
            }
            if (feed.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = feed.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun SortBar(count: Int, descending: Boolean, onToggle: () -> Unit) {
    val sortInteraction = remember { MutableInteractionSource() }
    val reducedMotion = rememberReducedMotion()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Rail)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "全部 $count 期",
            style = MaterialTheme.typography.labelMedium.tabular(),
            color = InkMuted,
            modifier = Modifier.weight(1f)
        )
        Surface(
            shape = RoundedCornerShape(9.dp),
            color = CardHover,
            modifier = Modifier
                .pressScale(sortInteraction, pressedScale = 0.94f)
                .clip(RoundedCornerShape(9.dp))
                .border(0.5.dp, LineSubtle, RoundedCornerShape(9.dp))
                .clickable(
                    interactionSource = sortInteraction,
                    indication = null,
                    onClickLabel = if (descending) "切换为最早在前" else "切换为最新在前",
                    onClick = onToggle
                )
        ) {
            AnimatedContent(
                targetState = descending,
                transitionSpec = {
                    if (reducedMotion) {
                        fadeIn(tween(100)) togetherWith fadeOut(tween(100))
                    } else {
                        (fadeIn(tween(160, easing = EaseOutExpo)) +
                            scaleIn(tween(160, easing = EaseOutExpo), initialScale = 0.92f))
                            .togetherWith(fadeOut(tween(100, easing = EaseInExit)))
                    }
                },
                label = "sortPill"
            ) { desc ->
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (desc) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (desc) "最新在前" else "最早在前",
                        style = MaterialTheme.typography.labelMedium,
                        color = InkPrimary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
    HorizontalDivider(color = LineSubtle)
}

@Composable
fun EpisodeRow(
    index: Int,
    episode: Episode,
    feedImageUrl: String,
    fallbackCover: ImageBitmap,
    isPlaying: Boolean,
    isCurrent: Boolean,
    savedPosition: Long,
    onRowClick: () -> Unit,
    onPlayClick: () -> Unit
) {
    val reducedMotion = rememberReducedMotion()
    val playInteraction = remember { MutableInteractionSource() }
    val bg by animateColorAsState(
        targetValue = if (isCurrent) AccentContainer else Canvas,
        animationSpec = if (reducedMotion) snap() else tween(180, easing = EaseOutExpo),
        label = "rowBg"
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .clickable(onClick = onRowClick)
            .padding(start = 10.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(34.dp)
                .clip(CircleShape)
                .background(if (isCurrent) Accent else Color.Transparent)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "$index",
            style = MaterialTheme.typography.labelMedium.tabular(),
            color = if (isCurrent) Accent else InkMuted,
            modifier = Modifier.width(28.dp)
        )
        EpisodeArtwork(
            imageUrl = episode.imageUrl.ifBlank { feedImageUrl },
            fallbackCover = fallbackCover,
            contentDescription = episode.title,
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(0.5.dp, LineSubtle, RoundedCornerShape(10.dp))
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = episode.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = InkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val meta = listOfNotNull(
                episode.pubDate.ifBlank { null },
                episode.duration.ifBlank { null }
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = InkSecondary
                )
            }
            if (episode.description.isNotBlank()) {
                Spacer(Modifier.height(3.dp))
                Text(
                    text = episode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (savedPosition > 0L) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = "上次听到 ${formatTime(savedPosition)}",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = Accent
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Surface(
            shape = CircleShape,
            color = if (isPlaying) Accent else CardHover,
            modifier = Modifier
                .size(36.dp)
                .pressScale(playInteraction, pressedScale = 0.90f)
                .clip(CircleShape)
                .border(
                    0.5.dp,
                    if (isPlaying) Accent else LineSubtle,
                    CircleShape
                )
                .clickable(
                    interactionSource = playInteraction,
                    indication = null,
                    onClickLabel = if (isPlaying) "暂停" else "播放",
                    onClick = onPlayClick
                )
        ) {
            Box(contentAlignment = Alignment.Center) {
                AnimatedContent(
                    targetState = isPlaying,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(tween(100)) togetherWith fadeOut(tween(100))
                        } else {
                            (fadeIn(tween(150, easing = EaseOutExpo)) +
                                scaleIn(tween(150, easing = EaseOutExpo), initialScale = 0.78f))
                                .togetherWith(
                                    fadeOut(tween(100, easing = EaseInExit)) +
                                        scaleOut(tween(100, easing = EaseInExit), targetScale = 0.78f)
                                )
                        }
                    },
                    label = "rowPlayIcon"
                ) { playing ->
                    Icon(
                        imageVector = if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (playing) "暂停" else "播放",
                        tint = if (playing) Color.White else if (isCurrent) Accent else InkSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}
