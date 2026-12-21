package io.github.suzukinatsume.monoiconglass.hook

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Ensures HyperOS system accent overlays and Monet settings are reconciled immediately on boot
 * without depending on SystemUI broadcasts (which may be delayed by HyperOS Greezer).
 */
class BootAccentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) {
            HyperOs4ThemeSync.enqueue(context.applicationContext, HyperOs4ThemeSync.SCAN)
        }
    }
}
