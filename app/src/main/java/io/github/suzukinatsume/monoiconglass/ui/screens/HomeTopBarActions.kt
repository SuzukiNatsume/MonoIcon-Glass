package io.github.suzukinatsume.monoiconglass.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suzukinatsume.monoiconglass.hook.ApplyPhase
import io.github.suzukinatsume.monoiconglass.hook.UserThemeOperation
import io.github.suzukinatsume.monoiconglass.hook.HyperOs4ThemeSync
import io.github.suzukinatsume.monoiconglass.ui.LocalStrings
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun HomeTopBarActions(modifier: Modifier = Modifier) {
    val ticket by HyperOs4ThemeSync.applyState.collectAsState()
    val restarting by HyperOs4ThemeSync.restartingSystemUi.collectAsState()
    val status by HyperOs4ThemeSync.status.collectAsState()
    val strings = LocalStrings.current
    val context = LocalContext.current.applicationContext
    val busy = restarting || ticket.phase == ApplyPhase.APPLYING
    val operation by UserThemeOperation.busy.collectAsState()
    val enabled = !busy && operation == null
    val primary = MiuixTheme.colorScheme.primary
    Row(verticalAlignment = Alignment.CenterVertically) {
        val hint = when {
            busy -> strings.restarting
            ticket.phase == ApplyPhase.READY -> strings.iconsReady
            ticket.phase == ApplyPhase.PREPARING -> strings.preparingIcons
            ticket.phase == ApplyPhase.FAILED -> if ("ROOT_REQUIRED" in status) strings.rootNeeded else strings.prepareFailed
            else -> null
        }
        if (hint != null) Text(hint, fontSize = 12.sp, maxLines = 1,
            modifier = Modifier.padding(end = 8.dp))
        Box(modifier.heightIn(min = 48.dp).clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = strings.applyAction) {
                HyperOs4ThemeSync.restartSystemUiNow { success ->
                    Toast.makeText(context, if (success) strings.restartDone else strings.restartFailed,
                        Toast.LENGTH_SHORT).show()
                }
            }, contentAlignment = Alignment.Center) {
            Text(strings.applyIcons, color = primary.copy(alpha = if (enabled) 1f else 0.4f),
                fontSize = 13.sp, maxLines = 1,
                modifier = Modifier.background(primary.copy(alpha = if (enabled) 0.14f else 0.06f), CircleShape)
                    .padding(horizontal = 14.dp, vertical = 7.dp))
        }
    }
}
