package io.github.suzukinatsume.monoiconglass.ui

import androidx.compose.runtime.compositionLocalOf

/**
 * UI language (Phase 13).
 *
 * The selected value is persisted by [io.github.suzukinatsume.monoiconglass.config.ConfigManager]
 * and applied to the Activity's configuration in `MainActivity.attachBaseContext`
 * (see [io.github.suzukinatsume.monoiconglass.ui.wrapLocale]).
 */
enum class AppLanguage(val id: String) {
    SYSTEM("system"),
    CHINESE("zh"),
    ENGLISH("en"),
    JAPANESE("ja");

    companion object {
        fun fromId(id: String?): AppLanguage =
            entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

/**
 * All user-visible strings of the settings UI, in one place so the language
 * switch can swap them without touching the screens.
 */
data class AppStrings(
    val overview: String,
    val moduleSettings: String,
    val iconStyle: String,
    val runtimeDiagnostics: String,
    val active: String,
    val inactive: String,
    val logs: String,
    val about: String,
    val masterSwitch: String,
    val masterSwitchSummary: String,
    val language: String,
    val languageSummary: String,
    val languageSystem: String,
    val languageChinese: String,
    val languageEnglish: String,
    val languageJapanese: String,
    val retry: String,
    val iconPreview: String,
    val iconPreviewLoading: String,
    val iconPreviewError: String,
    val iconPreviewEmpty: String,
    val iconPreviewUnavailable: String,
    val iconPreviewWallpaperThumbnail: String,
    val applyIcons: String,
    val iconsReady: String,
    val preparingIcons: String,
    val prepareFailed: String,
    val rootNeeded: String,
    val applyAction: String,
    val restarting: String,
    val restartDone: String,
    val restartFailed: String,
    val logsTitle: String,
    val logsEmpty: String,
    val logsExport: String,
    val logsExportSummary: String,
    val logsExportDone: String,
    val logsExportFailed: String,
    val aboutBody: String,
    val aboutScope: String,
    val aboutVersion: String,
    val aboutRepo: String,
    val back: String,
)

internal val ZH = AppStrings(
    overview = "主页",
    moduleSettings = "模块设置",
    iconStyle = "图标样式",
    runtimeDiagnostics = "运行诊断",
    active = "已激活",
    inactive = "未激活",
    logs = "日志",
    about = "关于",
    masterSwitch = "启用模块",
    masterSwitchSummary = "总开关：关闭后不再处理任何图标与液态玻璃效果",
    language = "语言",
    languageSummary = "设置页面的显示语言",
    languageSystem = "跟随系统",
    languageChinese = "简体中文",
    languageEnglish = "English",
    languageJapanese = "日本語",
    retry = "重试",
    iconPreview = "图标预览",
    iconPreviewLoading = "正在生成预览…",
    iconPreviewError = "无法生成图标预览",
    iconPreviewEmpty = "没有可用的图标示例",
    iconPreviewUnavailable = "暂时无法读取桌面壁纸，正在使用默认背景",
    iconPreviewWallpaperThumbnail = "无法获取动态壁纸画面，正在使用缩略图",
    applyIcons = "重启 SystemUI",
    iconsReady = "图标已就绪",
    preparingIcons = "正在准备图标…",
    prepareFailed = "准备失败",
    rootNeeded = "请授权 Root",
    applyAction = "重启 SystemUI",
    restarting = "重启中…",
    restartDone = "已重启 SystemUI",
    restartFailed = "重启失败：请授予 SukaIcon root 权限",
    logsTitle = "运行日志",
    logsEmpty = "暂无日志",
    logsExport = "导出日志",
    logsExportSummary = "将完整日志保存为 .txt 文件（无需存储权限）",
    logsExportDone = "日志已导出",
    logsExportFailed = "导出失败，请重试",
    aboutBody = "SukaIcon 为 HyperOS 4 提供 Liquid Glass 图标、iOS 27 液态玻璃通知与控制中心、以及系统强调色实时切换。",
    aboutScope = "作用域",
    aboutVersion = "版本",
    aboutRepo = "项目主页",
    back = "返回",
)

internal val EN = AppStrings(
    overview = "Home",
    moduleSettings = "Module settings",
    iconStyle = "Icon style",
    runtimeDiagnostics = "Diagnostics",
    active = "Active",
    inactive = "Inactive",
    logs = "Logs",
    about = "About",
    masterSwitch = "Enable module",
    masterSwitchSummary = "Master switch: disables icon theming and Liquid Glass effects when off",
    language = "Language",
    languageSummary = "Language used by the settings screen",
    languageSystem = "System default",
    languageChinese = "简体中文",
    languageEnglish = "English",
    languageJapanese = "日本語",
    retry = "Retry",
    iconPreview = "Icon preview",
    iconPreviewLoading = "Preparing preview…",
    iconPreviewError = "Could not render icon preview",
    iconPreviewEmpty = "No icon examples available",
    iconPreviewUnavailable = "The wallpaper image is unavailable. The preview uses the default background.",
    iconPreviewWallpaperThumbnail = "The live wallpaper frame is unavailable. The preview shows its thumbnail.",
    applyIcons = "Restart SystemUI",
    iconsReady = "Icons ready",
    preparingIcons = "Preparing…",
    prepareFailed = "Sync failed",
    rootNeeded = "Grant root access",
    applyAction = "Restart SystemUI",
    restarting = "Restarting…",
    restartDone = "SystemUI restarted",
    restartFailed = "Restart failed — grant SukaIcon root access",
    logsTitle = "Runtime logs",
    logsEmpty = "No logs yet",
    logsExport = "Export logs",
    logsExportSummary = "Save the full log as a .txt file (no storage permission needed)",
    logsExportDone = "Log exported",
    logsExportFailed = "Export failed — please try again",
    aboutBody = "SukaIcon brings Liquid Glass icons, iOS 27 shade & Control Center glass, and live system accent switching to HyperOS 4.",
    aboutScope = "Scope",
    aboutVersion = "Version",
    aboutRepo = "Project page",
    back = "Back",
)

/** Japanese strings. Translated from [EN]; every field is set explicitly. */
internal val JA: AppStrings = EN.copy(
    overview = "概要",
    moduleSettings = "設定",
    iconStyle = "スタイル",
    runtimeDiagnostics = "実行時診断",
    active = "有効",
    inactive = "無効",
    logs = "ログ",
    about = "情報",
    masterSwitch = "モジュールを有効にする",
    masterSwitchSummary = "マスタースイッチ。オフ時はアイコンと Liquid Glass 効果を無効にします",
    language = "言語",
    languageSummary = "設定画面の表示言語",
    languageSystem = "システムに従う",
    languageChinese = "简体中文",
    languageEnglish = "English",
    languageJapanese = "日本語",
    retry = "再試行",
    iconPreview = "アイコンプレビュー",
    iconPreviewLoading = "プレビューを準備しています…",
    iconPreviewError = "アイコンプレビューを表示できません",
    iconPreviewEmpty = "表示できるアイコン例がありません",
    iconPreviewUnavailable = "壁紙画像を取得できないため、既定の背景でプレビューしています。",
    iconPreviewWallpaperThumbnail = "ライブ壁紙のフレームを取得できないため、サムネイルを表示しています。",
    applyIcons = "SystemUI 再起動",
    iconsReady = "準備完了",
    preparingIcons = "準備中…",
    prepareFailed = "準備失敗",
    rootNeeded = "Root 権限が必要です",
    applyAction = "SystemUI を再起動",
    restarting = "再起動中…",
    restartDone = "SystemUI を再起動しました",
    restartFailed = "再起動に失敗しました。SukaIconにroot権限を許可してください",
    logsTitle = "実行時ログ",
    logsEmpty = "ログはまだありません",
    logsExport = "ログを書き出す",
    logsExportSummary = "完全なログを.txtファイルとして保存します（ストレージ権限は不要）",
    logsExportDone = "ログを書き出しました",
    logsExportFailed = "書き出しに失敗しました。再試行してください",
    aboutBody = "SukaIcon は HyperOS 4 に Liquid Glass アイコン、iOS 27 風の通知・コントロールセンターガラス、システムアクセントカラー切替を提供します。",
    aboutScope = "スコープ",
    aboutVersion = "バージョン",
    aboutRepo = "プロジェクトページ",
    back = "戻る",
)

/**
 * Strings for [language], resolving [AppLanguage.SYSTEM] to the given system
 * locale. Chinese wins over Japanese if a caller reports both.
 */
fun stringsFor(
    language: AppLanguage,
    systemIsChinese: Boolean,
    systemIsJapanese: Boolean = false,
): AppStrings = when (language) {
    AppLanguage.CHINESE -> ZH
    AppLanguage.ENGLISH -> EN
    AppLanguage.JAPANESE -> JA
    AppLanguage.SYSTEM -> when {
        systemIsChinese -> ZH
        systemIsJapanese -> JA
        else -> EN
    }
}

/** Language of a strings set, for screens that keep their own per-language tables. */
enum class UiLanguage { CHINESE, JAPANESE, ENGLISH }

/** Resolves which [UiLanguage] these strings are. Anything unrecognised is English. */
val AppStrings.uiLanguage: UiLanguage
    get() = when (this) {
        ZH -> UiLanguage.CHINESE
        JA -> UiLanguage.JAPANESE
        else -> UiLanguage.ENGLISH
    }

/** Current UI strings; provided by the app root and read by every screen. */
val LocalStrings = compositionLocalOf { ZH }
