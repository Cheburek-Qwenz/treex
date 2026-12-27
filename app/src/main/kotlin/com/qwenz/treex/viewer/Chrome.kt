package com.qwenz.treex.viewer

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.qwenz.treex.docs.mimeOf
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.icons.SfIcon

@Composable
fun RoundButton(
    icon: String,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    ink: Color = GlasmioTheme.colors.content,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier.size(size).alpha(if (enabled) 1f else .35f).clip(CircleShape)
            .background(ink.copy(alpha = .12f)).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SfIcon(icon, label, tint = ink, size = size * .42f)
    }
}

/** Back, name and the way out to another app, the same in every viewer. */
@Composable
fun ViewerBar(
    activity: Activity,
    item: Item,
    ink: Color = GlasmioTheme.colors.content,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = { activity.finish() },
    extra: @Composable () -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundButton("chevron.backward", "Назад", ink = ink, onClick = onBack)
        Text(
            item.name,
            Modifier.weight(1f).padding(horizontal = 4.dp),
            style = GlasmioTheme.textStyles.headline,
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
        )
        extra()
        RoundButton("square.and.arrow.up", "Отправить", ink = ink) { send(activity, item, Intent.ACTION_SEND) }
        RoundButton("arrow.up.forward.app", "Открыть в другом приложении", ink = ink) {
            send(activity, item, Intent.ACTION_VIEW)
        }
    }
}

private fun send(context: Context, item: Item, action: String) {
    runCatching {
        val uri: Uri = item.file?.let { FileProvider.getUriForFile(context, "${context.packageName}.files", it) } ?: item.uri
        val mime = mimeOf(item.name)
        val intent = Intent(action).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (action == Intent.ACTION_SEND) {
            intent.setType(mime).putExtra(Intent.EXTRA_STREAM, uri)
        } else {
            intent.setDataAndType(uri, mime)
        }
        intent.clipData = ClipData.newRawUri(null, uri)
        context.startActivity(Intent.createChooser(intent, null))
    }.onFailure { if (it !is ActivityNotFoundException && it !is IllegalArgumentException) throw it }
}
