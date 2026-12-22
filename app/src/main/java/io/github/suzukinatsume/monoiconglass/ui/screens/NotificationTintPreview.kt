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
import androidx.compose.runtime.remember
import kotlin.math.roundToInt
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
internal fun NotificationTintPreview(
    adjustment: Int,
    backgroundBlur: Int,
    glassBlurPercent: Int,
    label: String,
    wallpaper: android.graphics.Bitmap?,
) {
    val dark = MiuixTheme.colorScheme.onSurface.luminance() > .5f
    val ink = if (dark) Color.White else Color.Black
    val tint = if (dark) Color(0xffeef3f8) else Color.White
    val opacity = NotificationGlass.opacity(.10f, adjustment, dark)
    val sky = remember { Brush.linearGradient(listOf(Color(0xff88caff), Color(0xff315194), Color(0xffffbc72))) }
    val image = remember(wallpaper) { wallpaper?.takeUnless { it.isRecycled }?.asImageBitmap() }
    fun previewRadius(radius: Float) = (radius * 2f).roundToInt() / 2f
    @Composable fun Backdrop(modifier: Modifier) {
        if (image != null && wallpaper?.isRecycled == false) {
            Image(image, null, modifier, contentScale = ContentScale.Crop)
        } else Box(modifier.background(sky))
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)
        .height(122.dp).clip(RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
        val width = maxWidth
        val backdropRadius = backgroundBlur * .06f
        Backdrop(Modifier.fillMaxSize().blur(previewRadius(backdropRadius).dp))
        Box(Modifier.fillMaxWidth(.82f).height(48.dp).clip(CircleShape)
            .border(1.dp, Color.White.copy(alpha = .42f), CircleShape), contentAlignment = Alignment.Center) {
            val glassRadius = 10f * glassBlurPercent / 100f * NotificationGlass.clarityScale(adjustment)
            Backdrop(Modifier.requiredSize(width, 122.dp)
                .blur(previewRadius(backdropRadius + glassRadius).dp))
            Row(Modifier.fillMaxSize().background(tint.copy(alpha = opacity)).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                androidx.compose.foundation.Image(Icons.Rounded.Search, null, Modifier.size(20.dp),
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(ink))
                Text(label, color = ink)
            }
        }
    }
}
