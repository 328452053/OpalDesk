package io.github.lengsukq.opaldesk.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Bundle
import android.os.Process
import android.os.UserManager
import android.widget.Toast
import io.github.lengsukq.opaldesk.R
import io.github.lengsukq.opaldesk.compositor.AppCatalogRepository
import io.github.lengsukq.opaldesk.l10n.packString
import io.github.lengsukq.opaldesk.prefs.AppPrefs
import io.github.lengsukq.opaldesk.prefs.OpalLocalePolicy
import io.github.lengsukq.opaldesk.protocol.AppProfileKey

/**
 * Standard Android launcher confirmation handler for {@link LauncherApps#ACTION_CONFIRM_PIN_SHORTCUT}.
 * Accepts pinned shortcut requests generically from browsers and apps when OpalDesk is the default HOME.
 */
class PinShortcutActivity : Activity() {
    private var dialog: AlertDialog? = null

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(OpalLocalePolicy.wrapContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            finish()
            return
        }
        val launcherApps = getSystemService(LauncherApps::class.java)
        val request = runCatching { launcherApps?.getPinItemRequest(intent) }.getOrNull()
        val info = request?.shortcutInfo
        if (launcherApps == null || request == null || !request.isValid
            || request.requestType != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT
            || info == null
        ) {
            fail()
            return
        }
        val pkg = info.`package`
        val shortcutId = info.id
        if (pkg.isNullOrBlank() || shortcutId.isNullOrBlank() || pkg == packageName) {
            fail()
            return
        }
        val label = info.shortLabel?.toString()?.trim()?.ifEmpty { null }
            ?: info.longLabel?.toString()?.trim()?.ifEmpty { null }
            ?: pkg
        val appLabel = runCatching {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString().trim()
        }.getOrNull().orEmpty().ifEmpty { pkg }
        val userId = resolveUserId(info.userHandle)
        val icon = runCatching { launcherApps.getShortcutIconDrawable(info, 0) }.getOrNull()

        val builder = AlertDialog.Builder(this)
            .setTitle(packString(R.string.pin_shortcut_title))
            .setMessage(packString(R.string.pin_shortcut_message, label, appLabel))
            .setPositiveButton(packString(R.string.pin_shortcut_add)) { _, _ ->
                val accepted = runCatching { request.accept() }.getOrDefault(false)
                if (accepted) {
                    val key = AppProfileKey.format(pkg, userId, shortcutId)
                    AppPrefs.addDesktopShortcutIfAbsent(this, key)
                    AppCatalogRepository.invalidateCatalog(pkg)
                    Toast.makeText(this, packString(R.string.pin_shortcut_added), Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, packString(R.string.pin_shortcut_failed), Toast.LENGTH_SHORT).show()
                }
                finish()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
        if (icon != null) {
            builder.setIcon(icon)
        }
        dialog = builder.show()
    }

    private fun resolveUserId(handle: android.os.UserHandle?): Int {
        if (handle == null || handle == Process.myUserHandle()) return 0
        val fromHash = handle.hashCode()
        if (fromHash in 1..9999) return fromHash
        val userManager = getSystemService(UserManager::class.java)
        val serial = userManager?.let { runCatching { it.getSerialNumberForUser(handle).toInt() }.getOrDefault(-1) } ?: -1
        return serial.coerceAtLeast(0)
    }

    private fun fail() {
        Toast.makeText(this, packString(R.string.pin_shortcut_failed), Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onDestroy() {
        dialog?.dismiss()
        dialog = null
        super.onDestroy()
    }
}
