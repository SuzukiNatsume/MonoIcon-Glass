package io.github.suzukinatsume.monoiconglass.hook

import android.content.Context

internal object SettingsTargets {
    const val SETTINGS = "com.android.settings"
    const val PERSONAL = "com.android.thememanager"
    const val FEEDBACK = "com.miui.bugreport"
    const val ACCOUNT = "com.xiaomi.account"
    const val CLOUD = "com.miui.cloudservice"
    const val PRIVACY = "com.miui.securitycenter"
    const val HEALTH = "com.xiaomi.misettings"

    enum class Page(val host: String, val activity: String) {
        HOME(SETTINGS, "$SETTINGS.MiuiSettings"),
        SOUND(SETTINGS, "$SETTINGS.MiuiSoundSettingsActivity"),
        LOCK(SETTINGS, "$SETTINGS.MiuiSecuritySettingsActivity"),
        CUSTOM(PERSONAL, "$PERSONAL.settings.personalize.activity.PersonalizeActivity"),
        HELP(FEEDBACK, "com.miui.feedback.HomeActivity"),
        USER(ACCOUNT, "$ACCOUNT.ui.AccountSettingsActivity"),
        SYNC(CLOUD, "$CLOUD.ui.MiCloudMainActivity"),
        SECURITY(PRIVACY, "com.miui.permcenter.privacycenter.PrivacySafetyActivity"),
        USAGE(HEALTH, "$HEALTH.features.HomePage")
    }

    val hosts = Page.entries.mapTo(linkedSetOf()) { it.host }
    val recommended = hosts + setOf("system", "com.android.systemui")
    fun eligible(pkg: String) = pkg in hosts

    const val SUB_SETTINGS = "$SETTINGS.SubSettings"

    fun page(pkg: String, activity: String, fragment: String? = null): Page? {
        // The Settings home shortcut can open the same lock page in a generic host.
        if (pkg == SETTINGS && activity == SUB_SETTINGS &&
            fragment == "$SETTINGS.security.MiuiSecurityAndPrivacySettings") return Page.LOCK
        return Page.entries.firstOrNull { it.host == pkg && it.activity == activity }
    }

    fun packages(context: Context) = hosts.filter {
        runCatching { context.packageManager.getApplicationInfo(it, 0).enabled }.getOrDefault(false)
    }
}
