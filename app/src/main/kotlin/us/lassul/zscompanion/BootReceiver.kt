package us.lassul.zscompanion

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Starts polling after a boot and after an app update (an update kills the service). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> PollService.start(context)
        }
    }
}
