package com.example.simplepodcast

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel

// Palette from the dark, near-black player layout: #070709 canvas, #121216 card, #DA5597 accent.
private val Canvas = Color(0xFF070709)
private val Rail = Color(0xFF0B0B0F)
private val CardHover = Color(0xFF18181E)
private val InkPrimary = Color(0xFFF4F4F6)
private val InkSecondary = Color(0xFFA1A1AA)
private val InkMuted = Color(0xFF71717A)
private val LineSubtle = Color(0x14FFFFFF)
private val Accent = Color(0xFFDA5597)
private val AccentContainer = Color(0xFF2B1521)
private val InactiveTrack = Color(0xFF2A2A30)

private val DarkPalette = darkColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    primaryContainer = AccentContainer,
    onPrimaryContainer = InkPrimary,
    secondary = InkSecondary,
    onSecondary = Canvas,
    secondaryContainer = CardHover,
    onSecondaryContainer = InkPrimary,
    background = Canvas,
    onBackground = InkPrimary,
    surface = Rail,
    onSurface = InkPrimary,
    surfaceVariant = CardHover,
    onSurfaceVariant = InkSecondary,
    outline = LineSubtle,
    outlineVariant = LineSubtle,
    error = Color(0xFFF87171),
    onError = Color.White
)

class MainActivity : ComponentActivity() {
    private val requestNotifications = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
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
    val cover = remember {
        BitmapFactory.decodeResource(context.resources, R.raw.cover).asImageBitmap()
    }
    var showPlayer by remember { mutableStateOf(false) }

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
                            state.feed.title.ifBlank { "三角铁" },
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    actions = {
                        IconButton(onClick = { vm.refresh() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新")
                        }
                    }
                )
            },
            bottomBar = {
                MiniPlayer(
                    state = state,
                    vm = vm,
                    onOpenPlayer = { showPlayer = true }
                )
            }
        ) { padding ->
            Column(modifier = Modifier.padding(padding).fillMaxSize()) {
                if (state.loading) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = Accent,
                        trackColor = LineSubtle
                    )
                }
                state.error?.let { msg ->
                    Text(
                        text = msg,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
                if (episodes.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("正在加载节目…", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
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
                                onToggle = { vm.toggleSort() }
                            )
                        }
                        itemsIndexed(episodes) { index, ep ->
                            EpisodeRow(
                                index = index + 1,
                                episode = ep,
                                isPlaying = state.playingGuid == ep.guid && state.isPlaying,
                                isCurrent = state.playingGuid == ep.guid,
                                savedPosition = vm.savedPosition(ep.guid),
                                onClick = {
                                    vm.onEpisodeClick(ep)
                                    showPlayer = true
                                }
                            )
                            HorizontalDivider(color = LineSubtle)
                        }
                    }
                }
            }
        }

        if (showPlayer) {
            PlayerScreen(
                state = state,
                vm = vm,
                cover = cover,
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
        Image(
            bitmap = cover,
            contentDescription = feed.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(76.dp)
                .clip(RoundedCornerShape(10.dp))
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                feed.title,
                style = MaterialTheme.typography.titleLarge,
                color = InkPrimary,
                maxLines = 1
            )
            val meta = listOfNotNull(
                feed.author.ifBlank { null },
                "共 ${feed.episodes.size} 期"
            ).joinToString(" · ")
            Text(
                meta,
                style = MaterialTheme.typography.labelMedium,
                color = InkSecondary
            )
            if (feed.description.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    feed.description,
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Rail)
            .padding(horizontal = 10.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Spacer(Modifier.width(6.dp))
        Text(
            "全部 $count 期",
            style = MaterialTheme.typography.labelMedium,
            color = InkMuted,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            onClick = onToggle,
            colors = ButtonDefaults.textButtonColors(contentColor = InkPrimary),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = if (descending) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                contentDescription = null,
                tint = Accent,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (descending) "最新在前" else "最早在前",
                style = MaterialTheme.typography.labelMedium
            )
        }
    }
    HorizontalDivider(color = LineSubtle)
}

@Composable
fun EpisodeRow(
    index: Int,
    episode: Episode,
    isPlaying: Boolean,
    isCurrent: Boolean,
    savedPosition: Long,
    onClick: () -> Unit
) {
    val bg = if (isCurrent) AccentContainer else Canvas
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "$index",
            style = MaterialTheme.typography.labelMedium,
            color = if (isCurrent) Accent else InkMuted,
            modifier = Modifier.width(32.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                episode.title,
                style = MaterialTheme.typography.titleSmall,
                color = InkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            val meta = listOfNotNull(
                episode.pubDate.ifBlank { null },
                episode.duration.ifBlank { null }
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = InkSecondary
                )
            }
            if (episode.description.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    episode.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (savedPosition > 0L) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "上次听到 ${formatTime(savedPosition)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Accent
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
            contentDescription = null,
            tint = if (isCurrent) Accent else InkSecondary,
            modifier = Modifier.size(22.dp).align(Alignment.CenterVertically)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MiniPlayer(state: UiState, vm: PodcastViewModel, onOpenPlayer: () -> Unit) {
    val current = state.feed.episodes.firstOrNull { it.guid == state.playingGuid }
    val durationMs = state.durationMs.takeIf { it > 0L }
        ?: parseDuration(current?.duration.orEmpty())
    var scrub by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(state.positionMs, durationMs, dragging) {
        if (!dragging && durationMs > 0L) scrub = state.positionMs.toFloat()
    }
    Surface(color = Rail, shadowElevation = 0.dp) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider(color = LineSubtle)
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable(onClick = onOpenPlayer)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            current?.title ?: "选择一集开始收听",
                            style = MaterialTheme.typography.titleSmall,
                            color = InkPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${formatTime(state.positionMs)} / ${formatTime(durationMs)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = InkSecondary
                        )
                    }
                    TextButton(
                        onClick = { vm.cycleSpeed() },
                        colors = ButtonDefaults.textButtonColors(contentColor = InkSecondary)
                    ) { Text("${state.speed}x") }
                    IconButton(onClick = { vm.togglePlay() }) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (state.isPlaying) "暂停" else "播放",
                            tint = Accent
                        )
                    }
                }
                if (current != null && durationMs > 0L) {
                    Slider(
                        value = scrub.coerceIn(0f, durationMs.toFloat().coerceAtLeast(1f)),
                        onValueChange = {
                            dragging = true
                            scrub = it
                        },
                        onValueChangeFinished = {
                            vm.seekTo(scrub.toLong())
                            dragging = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = Accent,
                            activeTrackColor = Accent,
                            inactiveTrackColor = InactiveTrack
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/** Full-screen player: blurred album art, draggable progress, and 5 aligned controls. */
@Composable
fun PlayerScreen(
    state: UiState,
    vm: PodcastViewModel,
    cover: ImageBitmap,
    onBack: () -> Unit
) {
    val current = state.sortedEpisodes.firstOrNull { it.guid == state.playingGuid }
    val durationMs = state.durationMs.takeIf { it > 0L }
        ?: parseDuration(current?.duration.orEmpty())
    var scrub by remember { mutableFloatStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    LaunchedEffect(state.positionMs, durationMs, dragging) {
        if (!dragging && durationMs > 0L) scrub = state.positionMs.toFloat()
    }

    Box(Modifier.fillMaxSize().background(Canvas)) {
        Image(
            bitmap = cover,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .blur(48.dp)
                .alpha(0.45f)
        )
        Box(Modifier.fillMaxSize().background(Color(0xB3070709)))

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(56.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "返回", tint = InkPrimary)
                }
                Text("正在播放", style = MaterialTheme.typography.titleMedium, color = InkPrimary)
            }

            Spacer(Modifier.weight(1f))

            Image(
                bitmap = cover,
                contentDescription = "三角铁",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(260.dp)
                    .align(Alignment.CenterHorizontally)
                    .clip(RoundedCornerShape(18.dp))
            )

            Spacer(Modifier.height(28.dp))

            Text(
                current?.title ?: "选择一集开始收听",
                style = MaterialTheme.typography.titleLarge,
                color = InkPrimary,
                maxLines = 2,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
            val meta = listOfNotNull(
                current?.pubDate?.ifBlank { null },
                current?.duration?.ifBlank { null }
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    meta,
                    style = MaterialTheme.typography.labelMedium,
                    color = InkSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.weight(1f))

            Column(Modifier.fillMaxWidth()) {
                if (current != null && durationMs > 0L) {
                    Slider(
                        value = scrub.coerceIn(0f, durationMs.toFloat().coerceAtLeast(1f)),
                        onValueChange = {
                            dragging = true
                            scrub = it
                        },
                        onValueChangeFinished = {
                            vm.seekTo(scrub.toLong())
                            dragging = false
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = InkPrimary,
                            activeTrackColor = InkPrimary.copy(alpha = 0.8f),
                            inactiveTrackColor = Color(0x40FFFFFF)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    Spacer(Modifier.height(16.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(formatTime(scrub.toLong()), style = MaterialTheme.typography.labelMedium, color = InkSecondary)
                    Text(formatTime(durationMs), style = MaterialTheme.typography.labelMedium, color = InkSecondary)
                }

                Spacer(Modifier.height(28.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        TextButton(
                            onClick = { vm.cycleSpeed() },
                            colors = ButtonDefaults.textButtonColors(contentColor = InkPrimary)
                        ) {
                            Text("${state.speed}x", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        IconButton(onClick = { vm.playAdjacent(-1) }) {
                            Icon(
                                Icons.Default.SkipPrevious,
                                contentDescription = "上一集",
                                tint = InkPrimary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        Surface(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .clickable { vm.togglePlay() },
                            color = Accent
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (state.isPlaying) "暂停" else "播放",
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp)
                                )
                            }
                        }
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        IconButton(onClick = { vm.playAdjacent(1) }) {
                            Icon(
                                Icons.Default.SkipNext,
                                contentDescription = "下一集",
                                tint = InkPrimary,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        IconButton(onClick = { showQueue = true }) {
                            Icon(
                                Icons.Default.QueueMusic,
                                contentDescription = "播放队列",
                                tint = InkSecondary,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
        }

        if (showQueue) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000))
                    .clickable { showQueue = false }
            )
            Row(Modifier.fillMaxSize()) {
                Spacer(Modifier.weight(1f))
                QueueDrawer(
                    episodes = state.sortedEpisodes,
                    playingGuid = state.playingGuid,
                    savedPosition = { vm.savedPosition(it) },
                    onPick = { ep ->
                        vm.play(ep)
                        showQueue = false
                    },
                    onClose = { showQueue = false }
                )
            }
        }
    }
}

@Composable
fun QueueDrawer(
    episodes: List<Episode>,
    playingGuid: String?,
    savedPosition: (String) -> Long,
    onPick: (Episode) -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth(0.86f)
            .background(Rail)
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
            Text("${episodes.size} 期", style = MaterialTheme.typography.labelSmall, color = InkMuted)
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "关闭队列", tint = InkSecondary)
            }
        }
        HorizontalDivider(color = LineSubtle)
        LazyColumn {
            itemsIndexed(episodes) { index, ep ->
                val pos = savedPosition(ep.guid)
                val isCurrent = ep.guid == playingGuid
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isCurrent) AccentContainer else Canvas)
                        .clickable { onPick(ep) }
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            "$index",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isCurrent) Accent else InkMuted,
                            modifier = Modifier.width(28.dp)
                        )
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
                                Text(meta, style = MaterialTheme.typography.labelSmall, color = InkSecondary)
                            }
                            if (pos > 0L) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "上次听到 ${formatTime(pos)}",
                                    style = MaterialTheme.typography.labelSmall,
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

private fun formatTime(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

/** Parses RSS itunes:duration values such as "2:37:20" into milliseconds. */
private fun parseDuration(raw: String): Long {
    val parts = raw.trim().split(":").mapNotNull { it.toLongOrNull() }
    return when (parts.size) {
        3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000L
        2 -> (parts[0] * 60 + parts[1]) * 1000L
        1 -> parts[0] * 1000L
        else -> 0L
    }
}
