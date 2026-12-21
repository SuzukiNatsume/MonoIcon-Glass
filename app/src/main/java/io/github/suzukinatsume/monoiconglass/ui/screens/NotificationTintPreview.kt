package io.github.suzukinatsume.monoiconglass.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import io.github.suzukinatsume.monoiconglass.hook.NotificationGlass
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun NotificationTintPreview(percent: Int, backgroundBlur: Int, label: String, wallpaper: android.graphics.Bitmap?) {
    val dark = MiuixTheme.colorScheme.onSurface.luminance() > .5f
    val ink = if (dark) Color.White else Color.Black
    val tint = if (dark) Color(0xffeef3f8) else Color.White
    val opacity = NotificationGlass.opacity(.10f, percent, dark)
    val sky = Brush.linearGradient(listOf(Color(0xff88caff), Color(0xff315194), Color(0xffffbc72)))
    @Composable fun Backdrop(modifier: Modifier) {
        if (wallpaper != null && !wallpaper.isRecycled) {
            Image(wallpaper.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop)
        } else Box(modifier.background(sky))
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
        .height(122.dp).clip(RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
        val width = maxWidth
        val backdropRadius = backgroundBlur * .06f
        Backdrop(Modifier.fillMaxSize().blur(backdropRadius.dp))
        Box(Modifier.fillMaxWidth(.82f).height(48.dp).clip(CircleShape)
            .border(1.dp, Color.White.copy(alpha = .42f), CircleShape), contentAlignment = Alignment.Center) {
            Backdrop(Modifier.requiredSize(width, 122.dp).blur((backdropRadius + 10f * NotificationGlass.clarityScale(percent)).dp))
            Row(Modifier.fillMaxSize().background(tint.copy(alpha = opacity)).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.foundation.Image(Icons.Rounded.Search, null, Modifier.size(20.dp),
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(ink))
                Text(label, color = ink)
            }
        }
    }
}
