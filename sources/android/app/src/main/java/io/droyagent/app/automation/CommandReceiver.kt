package io.droyagent.app.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.droyagent.androiduse.PortalAccessibilityBridge

/**
 * Internal-only (non-exported) command receiver for launching apps or running
 * sandboxed JavaScript from within Droy. Never exported to external apps.
 */
class CommandReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == null) return
        when (intent.action) {
            AutomationActions.ACTION_OPEN_APP -> {
                val packageName = intent.getStringExtra(AutomationActions.EXTRA_PACKAGE_NAME) ?: return
                val launched = PortalAccessibilityBridge.launchPackageFromService(context, packageName)
                if (!launched) {
                    Log.w(TAG, "Unable to launch package: $packageName")
                }
            }
            AutomationActions.ACTION_RUN_CODE -> {
                val code = intent.getStringExtra(AutomationActions.EXTRA_JS_CODE) ?: return
                val pendingResult = goAsync()
                CodeRunner.runJavaScript(context, code) { result ->
                    val reply = Intent(AutomationActions.ACTION_AGENT_REPLY).apply {
                        setPackage(context.packageName)
                        if (result.ok) {
                            putExtra(AutomationActions.EXTRA_REPLY, result.output)
                        } else {
                            putExtra(AutomationActions.EXTRA_ERROR, result.error ?: "js_error")
                        }
                    }
                    context.sendBroadcast(reply)
                    pendingResult.finish()
                }
            }
        }
    }

    companion object {
        private const val TAG = "DroyCommandReceiver"
    }
}
