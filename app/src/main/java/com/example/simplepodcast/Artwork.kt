package com.example.simplepodcast

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest

/**
 * Loads per-episode artwork via Coil with an instant local cover fallback
 * so offline launches and list scrolling never flash blank frames.
 */
@Composable
fun EpisodeArtwork(
    imageUrl: String?,
    fallbackCover: ImageBitmap,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    val fallbackPainter = remember(fallbackCover) { BitmapPainter(fallbackCover) }
    val url = imageUrl?.takeIf { it.isNotBlank() }
    if (url == null) {
        Image(
            bitmap = fallbackCover,
            contentDescription = contentDescription,
            contentScale = contentScale,
            modifier = modifier
        )
    } else {
        val request = remember(context, url) {
            ImageRequest.Builder(context)
                .data(url)
                .crossfade(180)
                .build()
        }
        AsyncImage(
            model = request,
            contentDescription = contentDescription,
            placeholder = fallbackPainter,
            error = fallbackPainter,
            fallback = fallbackPainter,
            contentScale = contentScale,
            modifier = modifier
        )
    }
}

/** Blurred backdrop derived from the active episode artwork (or local cover fallback). */
@Composable
fun BlurredEpisodeBackdrop(
    imageUrl: String?,
    fallbackCover: ImageBitmap,
    fallbackBlurred: ImageBitmap,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val url = imageUrl?.takeIf { it.isNotBlank() }
    val isSOrAbove = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val baseCover = if (isSOrAbove) fallbackCover else fallbackBlurred
    val fallbackPainter = remember(baseCover) { BitmapPainter(baseCover) }
    val visualModifier = if (isSOrAbove) {
        modifier.blur(48.dp).alpha(0.45f)
    } else {
        modifier.alpha(0.45f)
    }

    if (url == null) {
        Image(
            bitmap = baseCover,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = visualModifier
        )
    } else {
        val request = remember(context, url, isSOrAbove) {
            ImageRequest.Builder(context)
                .data(url)
                .apply {
                    if (!isSOrAbove) size(24, 24)
                }
                .crossfade(280)
                .build()
        }
        AsyncImage(
            model = request,
            contentDescription = null,
            placeholder = fallbackPainter,
            error = fallbackPainter,
            fallback = fallbackPainter,
            contentScale = ContentScale.Crop,
            modifier = visualModifier
        )
    }
}
