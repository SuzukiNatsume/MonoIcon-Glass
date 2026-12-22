package io.github.suzukinatsume.monoiconglass.config

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.roundToInt

/** Shared by the two desktop icon sets. Other theme surfaces have their own preferences. */
internal data class IconTint(val hue: Int, val strength: Int) {
    val renderKey: String get() = "tint-v1-${if (strength == 0) 0 else hue % 360}-$strength"

    companion object {
        private val mutablePreview = MutableStateFlow<IconTint?>(null)
        val preview: StateFlow<IconTint?> = mutablePreview.asStateFlow()

        fun setPreview(tint: IconTint?) {
            mutablePreview.value = tint
        }

        fun hueColorArgb(hue: Int): Int {
            val h = ((hue % 360) + 360) % 360 / 60f
            val x = (255f * (1f - abs(h % 2f - 1f))).roundToInt().coerceIn(0, 255)
            val (r, g, b) = when (h.toInt()) {
                0 -> Triple(255, x, 0)
                1 -> Triple(x, 255, 0)
                2 -> Triple(0, 255, x)
                3 -> Triple(0, x, 255)
                4 -> Triple(x, 0, 255)
                else -> Triple(255, 0, x)
            }
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        fun preferences(context: Context) = context.getSharedPreferences("icon_tint", Context.MODE_PRIVATE)

        fun read(context: Context): IconTint = with(preferences(context)) {
            IconTint(getInt("hue", 208).coerceIn(0, 360), getInt("strength", 60).coerceIn(0, 100))
        }

        fun write(context: Context, tint: IconTint) {
            preferences(context).edit {
                putInt("hue", tint.hue)
                putInt("strength", tint.strength)
            }
            mutablePreview.value = null
            ConfigManager.syncIconTintToRemote(tint)
        }
    }
}
