package io.github.suzukinatsume.monoiconglass

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.*
import io.github.suzukinatsume.monoiconglass.config.ConfigManager
import io.github.suzukinatsume.monoiconglass.hook.*
import io.github.suzukinatsume.monoiconglass.theme.render.GlassDrawable
import io.github.suzukinatsume.monoiconglass.theme.render.GlassMode
import io.github.suzukinatsume.monoiconglass.ui.settings.InstalledAppsPermission
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine

class ModuleSettingsActivity : Activity() {
    private val ui = MainScope()
    private val supported by lazy { HyperOs4Environment.isSupported(this) }
    private val sync = HyperOs4ThemeSync
    private val config = ConfigManager
    private lateinit var permission: Button
    private lateinit var restore: Button
    private val connection get() = (application as GlassIconApplication).service
    private fun dp(x: Int) = (x * resources.displayMetrics.density).toInt()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(48), dp(24), dp(48))
        }
        setContentView(ScrollView(this).apply {
            setBackgroundColor(0xfff2f5fa.toInt())
            addView(body)
        })
        fun label(value: String, size: Float = 15f) = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(0xff24354d.toInt())
            setPadding(0, dp(10), 0, dp(10))
            body.addView(this)
        }
        fun action(title: String, block: () -> Unit) = Button(this).apply {
            text = title
            isAllCaps = false
            setOnClickListener { block() }
            body.addView(this, -1, -2)
        }
        label("GlassIcon", 32f).setTypeface(null, Typeface.BOLD)
        val status = label("")
        val preview = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xff164a68.toInt(), 0xff62a3bd.toInt(), 0xffbaa4dc.toInt())).apply {
                cornerRadius = dp(22).toFloat()
            }
            body.addView(this, -1, dp(130))
        }
        fun renderPreview() {
            preview.removeAllViews()
            val mode = config.mode().resolve(resources.configuration.isNightModeActive)
            for (id in listOf(android.R.drawable.ic_menu_camera, android.R.drawable.ic_menu_search,
                    android.R.drawable.ic_menu_compass)) {
                val source = getDrawable(id) ?: continue
                preview.addView(ImageView(this).apply {
                    setPadding(dp(6), dp(6), dp(6), dp(6))
                    setImageDrawable(GlassDrawable.from(source, 192, mode))
                }, dp(82), dp(82))
            }
        }
        renderPreview()
        label("图标外观", 19f).setTypeface(null, Typeface.BOLD)
        val modes = RadioGroup(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(modes)
        GlassMode.entries.forEach { mode ->
            modes.addView(RadioButton(this).apply {
                id = View.generateViewId()
                text = when (mode) {
                    GlassMode.AUTO -> "自动"
                    GlassMode.COLOR_DARK -> "暗色"
                    GlassMode.LIGHT -> "透明亮色"
                    GlassMode.DARK -> "透明暗色"
                }
                isChecked = config.mode() == mode
                setOnClickListener {
                    config.setMode(mode)
                    renderPreview()
                    if (config.isEnabledFromUi()) sync.enqueue(this@ModuleSettingsActivity, sync.STYLE)
                }
            }, RadioGroup.LayoutParams(-1, dp(46)))
        }
        label("自动模式在透明亮色和透明暗色之间跟随系统切换。仅替换桌面主题图标，卸载前请先恢复原主题。")
        permission = action("授权读取应用列表") { InstalledAppsPermission.openSettings(this) }
        val apply = action("应用或刷新图标") {
            if (!InstalledAppsPermission.isGranted(this)) {
                InstalledAppsPermission.openSettings(this)
                return@action
            }
            config.setEnabled(true)
            sync.markForReconcile(this)
            sync.requestIconRefresh(this)
        }
        restore = action("停用并恢复原主题图标") {
            config.setEnabled(false)
            sync.enqueue(this, sync.MODULE_SWITCH)
        }
        val adopt = action("在当前主题上重新应用") {
            config.setEnabled(true)
            sync.acceptCurrentTheme(this)
        }
        val recover = action("从备份恢复原主题") { sync.recoverOriginal(this) }
        label("需要 HyperOS 4 主用户、Root 授权及 LSPosed 的系统框架和系统界面作用域。", 13f)
        ui.launch {
            combine(sync.status, sync.conflict, sync.canRecoverOriginal, connection) { value, conflict, backup, service ->
                val report = ThemeSyncReport.parse(value)
                val message = when (report.state) {
                    "active" -> "图标已应用"
                    "inactive" -> "已停用，原主题可用"
                    "working" -> "正在同步主题…"
                    "waiting" -> "尚未应用"
                    "conflict", "rejected" -> "系统主题发生变化，同步已暂停"
                    else -> "同步未完成"
                }
                status.text = when {
                    !supported -> "当前系统或用户不支持 HyperOS 4 主题同步"
                    else -> listOf(if (service == null) "LSPosed 未连接" else "LSPosed 已连接",
                        message, report.cause).filter { it.isNotBlank() }.joinToString("\n")
                }
                apply.isEnabled = supported && !conflict && service != null
                restore.isEnabled = supported
                adopt.visibility = if (conflict && service != null) View.VISIBLE else View.GONE
                recover.visibility = if (backup) View.VISIBLE else View.GONE
            }.collect {}
        }
    }

    override fun onResume() {
        super.onResume()
        permission.visibility = if (InstalledAppsPermission.isGranted(this)) View.GONE else View.VISIBLE
    }

    override fun onDestroy() {
        ui.cancel()
        super.onDestroy()
    }
}
