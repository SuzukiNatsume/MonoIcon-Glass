package io.github.suzukinatsume.monoiconglass.hook

import java.io.File
import org.junit.Assert.*
import org.junit.Test
import io.github.suzukinatsume.monoiconglass.hook.SettingsTargets.Page

class SettingsTargetsTest {
    @Test fun recommendedScopeMatchesHosts() {
        assertFalse(SettingsTargets.eligible("com.miui.home"))
        assertTrue(ThemeIconEntries.validPackage("com.miui.home"))
        assertEquals(SettingsTargets.recommended, File("src/main/resources/META-INF/xposed/scope.list").readLines().toSet())
        assertEquals(SettingsTargets.recommended, Regex("<item>([^<]+)</item>").findAll(
            File("src/main/res/values/arrays.xml").readText()).map { it.groupValues[1] }.toSet())
    }

    @Test fun lockPageAlsoOpensInSubSettings() {
        val pkg = SettingsTargets.SETTINGS
        val host = "$pkg.SubSettings"
        val lock = "$pkg.security.MiuiSecurityAndPrivacySettings"
        assertEquals(Page.LOCK, SettingsTargets.page(pkg, host, lock))
        assertEquals(Page.LOCK, SettingsTargets.page(pkg, "$pkg.MiuiSecuritySettingsActivity"))
        assertNull(SettingsTargets.page(pkg, host, "$pkg.wifi.WifiSettings"))
        assertNull(SettingsTargets.page(pkg, host, lock + "Detail"))
        assertNull(SettingsTargets.page("other", host, lock))
        assertNull(SettingsTargets.page(pkg, "$pkg.OtherActivity", lock))
    }

    @Test fun onlyExactPages() {
        for (page in Page.entries) {
            assertEquals(page, SettingsTargets.page(page.host, page.activity))
            assertNull(SettingsTargets.page("other", page.activity))
            assertNull(SettingsTargets.page(page.host, page.activity + "Detail"))
        }
        for (activity in listOf("SubSettings", "WifiSettings", "BluetoothSettings", "ManageApplications"))
            assertNull(SettingsTargets.page(SettingsTargets.SETTINGS, "com.android.settings.$activity"))
        assertNull(SettingsTargets.page(SettingsTargets.PRIVACY, "com.miui.appmanager.AppManagerMainActivity"))
        assertNull(MenuCatalog.lookup(Page.USER, "Profile"))
        assertNull(MenuCatalog.lookup(Page.HOME, "Unknown account"))
    }

    @Test fun soundCardsHomeShortcutsAndSecurityTabs() {
        assertEquals("SOUND_bell", MenuCatalog.ringtone("ringtone_notification"))
        assertEquals("SOUND_music", MenuCatalog.ringtone("ringtone_call"))
        assertEquals("SOUND_clock", MenuCatalog.ringtone("ringtone_alarm"))
        assertNull(MenuCatalog.ringtone("ringtone_settings_card"))
        assertEquals("HOME_access", MenuCatalog.lookup(Page.HOME, "Accessibility"))
        assertEquals("HOME_google", MenuCatalog.lookup(Page.HOME, "Google services"))
        assertNull(MenuCatalog.lookup(Page.USAGE, "Google services"))
        // Privacy & Security: both Privacy and Security tabs (EN + ZH)
        assertEquals("SECURITY_record", MenuCatalog.lookup(Page.SECURITY, "Recordings"))
        assertEquals("SECURITY_activity", MenuCatalog.lookup(Page.SECURITY, "Health and activity"))
        assertEquals("SECURITY_activity", MenuCatalog.lookup(Page.SECURITY, "运动健康"))
        assertEquals("SECURITY_other", MenuCatalog.lookup(Page.SECURITY, "Other permissions"))
        assertEquals("SECURITY_finddev", MenuCatalog.lookup(Page.SECURITY, "Find device"))
        assertEquals("SECURITY_sos", MenuCatalog.lookup(Page.SECURITY, "Emergency SOS"))
        assertEquals("SECURITY_sos", MenuCatalog.lookup(Page.SECURITY, "SOS紧急求助"))
        assertEquals("SECURITY_smarthome", MenuCatalog.lookup(Page.SECURITY, "Alerts from smart home devices"))
        assertEquals("SECURITY_medical", MenuCatalog.lookup(Page.SECURITY, "医疗急救卡"))
        assertNull(MenuCatalog.lookup(Page.SECURITY, "Additional settings"))
    }

    @Test fun completeArtwork() {
        assertEquals(Page.entries.toSet(), MenuCatalog.pages.keys)
        val keys = MenuCatalog.pages.values.flatMap { it.values }.toSet() +
            setOf("LOCK_print", "LOCK_plus", "SOUND_bell", "SOUND_music", "SOUND_clock")
        for (key in keys)
            for (mode in listOf("LIGHT", "LIGHT_DAY", "DARK", "COLOR_DARK"))
                assertTrue("${mode}_$key", File("src/main/assets/menu/${mode}_$key.png").length() > 128)
    }
}
