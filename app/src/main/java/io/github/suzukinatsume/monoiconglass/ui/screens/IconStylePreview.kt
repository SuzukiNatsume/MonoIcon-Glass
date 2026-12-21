// Preview card styling follows KernelSU ColorPaletteScreenMiuix, GPL-3.0-or-later.
// Source revision: 2fe188310309bd7a7c9b5a80beed6f14469c6cd2.
package io.github.suzukinatsume.monoiconglass.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.view.WindowManager
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.suzukinatsume.monoiconglass.theme.wallpaper.WallpaperSnapshot
import io.github.suzukinatsume.monoiconglass.theme.wallpaper.WallpaperSourceRepository
import io.github.suzukinatsume.monoiconglass.theme.wallpaper.WallpaperStatus
import io.github.suzukinatsume.monoiconglass.ui.LocalStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class RenderedStylePreview(
    val examples: List<IconStyleExample>,
    val icons: List<ImageBitmap>,
    val sourceToken: Any,
)
private data class PreviewRegion(val left: Float, val top: Float, val displayWidth: Int, val displayHeight: Int)

@Composable
fun IconStylePreview(
    previewKey: String,
    loadExamples: suspend (Context) -> List<IconStyleExample>,
    modifier: Modifier = Modifier,
    wallpaperSnapshot: WallpaperSnapshot? = null,
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val repositorySnapshot by WallpaperSourceRepository.state.collectAsState()
    val wallpaper = wallpaperSnapshot ?: repositorySnapshot
    var reload by remember { mutableIntStateOf(0) }
    val sourceToken = remember(context, previewKey, reload) { Any() }
    var rendered by remember(context, previewKey, reload) { mutableStateOf<RenderedStylePreview?>(null) }
    var loading by remember(context, previewKey, reload) { mutableStateOf(true) }
    var failed by remember(context, previewKey, reload) { mutableStateOf(false) }

    LaunchedEffect(context, wallpaperSnapshot == null) {
        if (wallpaperSnapshot == null) WallpaperSourceRepository.init(context)
    }
    LaunchedEffect(context, sourceToken) {
        try {
            val loaded = loadExamples(context)
            currentCoroutineContext().ensureActive()
            rendered = if (loaded.isEmpty()) null else RenderedStylePreview(
                examples = loaded,
                icons = loaded.map { it.bitmap.asImageBitmap() },
                sourceToken = sourceToken,
            )
            failed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
    val actualWallpaper = wallpaper.bitmap

    Column(
        modifier = modifier.testTag("icon-style-preview"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = strings.iconPreview,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        WallpaperPreviewCard(actualWallpaper, "icon-preview-wallpaper") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val preview = rendered?.takeIf { it.sourceToken === sourceToken }
                Crossfade(targetState = preview != null, animationSpec = tween(180), label = "preview-ready") { ready ->
                    if (!ready || preview == null) {
                        Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = when {
                                    failed -> strings.iconPreviewError
                                    !loading -> strings.iconPreviewEmpty
                                    else -> strings.iconPreviewLoading
                                },
                                style = MiuixTheme.textStyles.footnote1,
                                color = if (actualWallpaper != null) Color.White else MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            preview.examples.zip(preview.icons).chunked(3).forEachIndexed { rowIndex, row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    row.forEachIndexed { columnIndex, (example, icon) ->
                                        val name = example.label ?: (strings.iconPreview + " " + (rowIndex * 3 + columnIndex + 1))
                                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Image(icon, name, Modifier.size(64.dp).testTag("icon-preview-${example.identity}"))
                                            Text(
                                                text = example.label.orEmpty(),
                                                style = MiuixTheme.textStyles.footnote1.copy(
                                                    shadow = if (actualWallpaper != null) Shadow(Color.Black, Offset(0f, 1f), 3f) else null,
                                                ),
                                                color = if (actualWallpaper != null) Color.White else MiuixTheme.colorScheme.onSurface,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                                modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
                                            )
                                        }
                                    }
                                    repeat(3 - row.size) { Box(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (failed) {
            TextButton(
                text = strings.retry,
                onClick = { reload++ },
                modifier = Modifier.fillMaxWidth(),
            )
        } else if (!loading) {
            WallpaperPreviewNote(wallpaper.status)
        }
    }
}

/** Draw the same display-relative crop behind either preview's content. */
@Composable
internal fun WallpaperPreviewCard(
    bitmap: Bitmap?,
    imageTag: String,
    content: @Composable BoxScope.() -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val wallpaperPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    var region by remember { mutableStateOf<PreviewRegion?>(null) }

    Card(
        modifier = Modifier.fillMaxWidth().animateContentSize(
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        ),
        insideMargin = PaddingValues(0.dp),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().onGloballyPositioned { coordinates ->
                val position = coordinates.positionInWindow()
                val windowLocation = IntArray(2)
                view.rootView.getLocationOnScreen(windowLocation)
                val bounds = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
                region = PreviewRegion(
                    position.x + windowLocation[0] - bounds.left,
                    position.y + windowLocation[1] - bounds.top,
                    bounds.width(), bounds.height(),
                )
            },
        ) {
            val viewport = region
            if (bitmap != null && viewport != null) {
                Canvas(Modifier.matchParentSize().testTag(imageTag)) {
                    val projection = wallpaperPreviewProjection(
                        bitmap.width, bitmap.height,
                        viewport.displayWidth, viewport.displayHeight, viewport.left, viewport.top,
                    )
                    drawContext.canvas.nativeCanvas.drawBitmap(
                        bitmap, null, RectF(projection.left, projection.top, projection.right, projection.bottom),
                        wallpaperPaint,
                    )
                }
            }
            content()
        }
    }
}

@Composable
internal fun WallpaperPreviewNote(status: WallpaperStatus) {
    val strings = LocalStrings.current
    val note = when (status) {
        WallpaperStatus.THUMBNAIL -> strings.iconPreviewWallpaperThumbnail
        WallpaperStatus.UNAVAILABLE -> strings.iconPreviewUnavailable
        WallpaperStatus.LOADING, WallpaperStatus.READY -> return
    }
    Text(
        text = note,
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}
