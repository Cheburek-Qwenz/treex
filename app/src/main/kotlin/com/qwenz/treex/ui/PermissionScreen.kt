package com.qwenz.treex.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.qwenz.treex.fs.Kind
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.ui.GlasmioButton

@Composable
fun PermissionScreen(onGrant: () -> Unit) {
    val colors = GlasmioTheme.colors
    GlasmioBackdropHost(sampledColor = colors.groupedBackground, modifier = Modifier.fillMaxSize()) {
        Column(Modifier.align(Alignment.CenterStart).padding(32.dp)) {
            KindIcon(Kind.Folder, Modifier.size(72.dp))
            Spacer(Modifier.height(20.dp))
            Text("Откройте Treex доступ к файлам", style = GlasmioTheme.textStyles.title1, color = colors.content)
            Spacer(Modifier.height(8.dp))
            Text(
                "Android покажет настройки. Включите там «Доступ ко всем файлам».",
                style = GlasmioTheme.textStyles.body,
                color = colors.secondaryContent,
            )
            Spacer(Modifier.height(24.dp))
            GlasmioButton(onClick = onGrant) { Text("Открыть настройки", color = colors.content) }
        }
    }
}
