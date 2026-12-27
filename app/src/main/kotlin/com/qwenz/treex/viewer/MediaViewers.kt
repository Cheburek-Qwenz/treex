package com.qwenz.treex.viewer

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioSlider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private fun clock(millis: Int): String {
    val total = millis.coerceAtLeast(0) / 1000
    val minutes = total / 60
    val seconds = (total % 60).toString().padStart(2, '0')
    return if (minutes >= 60) "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}:$seconds" else "$minutes:$seconds"
}

@Composable
private fun Timeline(position: Int, duration: Int, ink: Color, seek: (Int) -> Unit) {
    var dragged by remember { mutableStateOf<Float?>(null) }
    Column(Modifier.fillMaxWidth()) {
        GlasmioSlider(
            value = dragged ?: (position.toFloat() / duration.coerceAtLeast(1)),
            onValueChange = { dragged = it },
            onValueChangeFinished = {
                dragged?.let { seek((it * duration).toInt()) }
                dragged = null
            },
        )
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(clock(position), style = GlasmioTheme.textStyles.caption1, color = ink)
            Text(clock(duration), style = GlasmioTheme.textStyles.caption1, color = ink)
        }
    }
}

@Composable
fun VideoViewer(activity: ViewerActivity, item: Item) {
    var player by remember { mutableStateOf<VideoView?>(null) }
    var duration by remember { mutableIntStateOf(0) }
    var position by remember { mutableIntStateOf(0) }
    var playing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var bare by remember { mutableStateOf(false) }

    LaunchedEffect(player) {
        while (true) {
            val video = player
            if (video != null && activity.foreground && duration > 0) {
                playing = video.isPlaying
                if (playing) position = video.currentPosition
            }
            delay(250)
        }
    }
    // The picture surface is lost in the background: come back paused where we left.
    LaunchedEffect(activity.foreground) {
        if (!activity.foreground) {
            player?.pause()
            playing = false
        } else if (position > 0) {
            player?.seekTo(position)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { context ->
                FrameLayout(context).apply {
                    val video = VideoView(context)
                    addView(video, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
                    video.setOnPreparedListener {
                        duration = it.duration
                        video.start()
                    }
                    video.setOnCompletionListener { position = duration }
                    video.setOnErrorListener { _, _, _ ->
                        failed = true
                        true
                    }
                    video.setVideoURI(item.uri)
                    player = video
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        Box(Modifier.fillMaxSize().clickable(interactionSource = null, indication = null) { bare = !bare })
        if (failed) {
            Text("Этот формат видео телефон не играет", Modifier.align(Alignment.Center), color = Color.White)
        }
        if (!bare) {
            ViewerBar(activity, item, Color.White, Modifier.background(Color.Black.copy(alpha = .45f)))
            Column(
                Modifier.align(Alignment.BottomCenter).background(Color.Black.copy(alpha = .45f))
                    .navigationBarsPadding().padding(horizontal = 24.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Timeline(position, duration, Color.White) {
                    player?.seekTo(it)
                    position = it
                }
                RoundButton(if (playing) "pause.fill" else "play.fill", if (playing) "Пауза" else "Играть", size = 60.dp, ink = Color.White) {
                    val video = player ?: return@RoundButton
                    if (video.isPlaying) video.pause() else video.start()
                    playing = video.isPlaying
                }
            }
        }
    }
}

private class Tags(val title: String?, val artist: String?, val cover: ImageBitmap?)

@Composable
fun AudioViewer(activity: ViewerActivity, playlist: Playlist) {
    val context = LocalContext.current
    var index by remember { mutableIntStateOf(playlist.start) }
    val item = playlist.items[index]
    val player = remember { MediaPlayer() }
    var ready by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) { onDispose { player.release() } }
    LaunchedEffect(item.uri) {
        ready = false
        failed = false
        position = 0
        playing = false
        runCatching {
            player.reset()
            player.setOnPreparedListener {
                ready = true
                playing = true
                it.start()
            }
            player.setOnCompletionListener {
                if (index < playlist.items.lastIndex) index++ else playing = false
            }
            player.setOnErrorListener { _, _, _ ->
                failed = true
                true
            }
            player.setDataSource(context, item.uri)
            player.prepareAsync()
        }.onFailure { failed = true }
    }
    LaunchedEffect(Unit) {
        while (true) {
            if (ready) {
                position = player.currentPosition
                playing = player.isPlaying
            }
            delay(250)
        }
    }
    val tags by produceState<Tags?>(null, item.uri) {
        value = null
        value = withContext(Dispatchers.IO) {
            val reader = MediaMetadataRetriever()
            try {
                reader.setDataSource(context, item.uri)
                val cover = reader.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
                Tags(
                    reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
                    reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                    cover?.asImageBitmap(),
                )
            } catch (_: RuntimeException) {
                null
            } finally {
                reader.release()
            }
        }
    }
    val colors = GlasmioTheme.colors
    Column(Modifier.fillMaxSize().background(colors.groupedBackground), horizontalAlignment = Alignment.CenterHorizontally) {
        ViewerBar(activity, item)
        Column(
            Modifier.weight(1f).fillMaxWidth().navigationBarsPadding().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(260.dp).clip(RoundedCornerShape(28.dp)).background(colors.elevatedBackground),
                contentAlignment = Alignment.Center,
            ) {
                val cover = tags?.cover
                if (cover != null) Image(cover, null, Modifier.fillMaxSize())
                else SfIcon("music.note", null, tint = colors.accent, size = 96.dp)
            }
            Text(
                tags?.title ?: item.name.substringBeforeLast('.'),
                style = GlasmioTheme.textStyles.title2,
                color = colors.content,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
            Text(
                if (failed) "Этот формат телефон не играет" else tags?.artist.orEmpty(),
                style = GlasmioTheme.textStyles.subheadline,
                color = colors.secondaryContent,
            )
            Timeline(position, if (ready) player.duration else 0, colors.secondaryContent) {
                if (ready) {
                    player.seekTo(it)
                    position = it
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundButton("backward.fill", "Предыдущий", size = 52.dp, enabled = index > 0) { index-- }
                RoundButton(if (playing) "pause.fill" else "play.fill", if (playing) "Пауза" else "Играть", size = 72.dp, enabled = ready) {
                    if (player.isPlaying) player.pause() else player.start()
                    playing = player.isPlaying
                }
                RoundButton("forward.fill", "Следующий", size = 52.dp, enabled = index < playlist.items.lastIndex) { index++ }
            }
        }
    }
}
