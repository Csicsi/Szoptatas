package hu.csicsi.szoptatas

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability

/**
 * Google Play in-app updates (phone only; Wear OS has no such API).
 * Works only for the build installed from Play (internal testing counts),
 * not for sideloaded APKs. Play may need a few hours to offer a new release.
 */
object Updates {
    private const val KEY_SNOOZED_VERSION = "update_snoozed_version"
    private const val KEY_SNOOZED_AT = "update_snoozed_at"
    private const val SNOOZE_MS = 6L * 60 * 60 * 1000
    private const val AUTO_CHECK_EVERY_MS = 30L * 60 * 1000
    private const val REQUEST = 77

    private var lastAutoCheck = 0L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("feeding", Context.MODE_PRIVATE)

    fun versionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
    } catch (e: Exception) {
        "?"
    }

    /**
     * [manual]: from the menu, always answers via [report]. Otherwise (on app start)
     * at most every 30 min, silent unless there is an update, and "Később" mutes
     * that version for 6 h.
     */
    fun check(activity: Activity, manual: Boolean, report: (String) -> Unit) {
        val now = System.currentTimeMillis()
        if (!manual) {
            if (now - lastAutoCheck < AUTO_CHECK_EVERY_MS) return
            lastAutoCheck = now
        }
        val mgr = try {
            AppUpdateManagerFactory.create(activity)
        } catch (e: Exception) {
            if (manual) report(L.t("Frissítés nem ellenőrizhető", "Update-Prüfung nicht möglich", "Can't check for updates"))
            return
        }
        if (manual) report(L.t("Frissítés keresése…", "Suche nach Updates…", "Checking for updates…"))
        mgr.appUpdateInfo
            .addOnSuccessListener { info ->
                if (activity.isFinishing) return@addOnSuccessListener
                when (info.updateAvailability()) {
                    // an update started earlier was interrupted: continue it
                    UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS -> start(activity, mgr, info)
                    UpdateAvailability.UPDATE_AVAILABLE -> {
                        if (!manual && snoozed(activity, info.availableVersionCode())) return@addOnSuccessListener
                        ask(activity, mgr, info)
                    }
                    else -> if (manual) {
                        report(L.t("Ez a legújabb verzió", "Neueste Version installiert", "Up to date") + " (${versionName(activity)})")
                    }
                }
            }
            .addOnFailureListener {
                // typical for sideloaded builds: Play doesn't know this install
                if (manual) report(L.t("Csak Play-ből telepítve működik", "Nur bei Installation aus Play", "Only works when installed from Play"))
            }
    }

    private fun snoozed(ctx: Context, version: Int): Boolean {
        val p = prefs(ctx)
        return p.getInt(KEY_SNOOZED_VERSION, -1) == version &&
            System.currentTimeMillis() - p.getLong(KEY_SNOOZED_AT, 0L) < SNOOZE_MS
    }

    private fun ask(activity: Activity, mgr: AppUpdateManager, info: AppUpdateInfo) {
        AlertDialog.Builder(activity)
            .setTitle(L.t("Új verzió érhető el", "Neue Version verfügbar", "New version available"))
            .setMessage(L.t(
                "Telepítsem most? Pár másodperc, utána a Noel újraindul.",
                "Jetzt installieren? Dauert ein paar Sekunden, dann startet Noel neu.",
                "Install now? Takes a few seconds, then Noel restarts.",
            ))
            .setPositiveButton(L.t("Frissítés", "Aktualisieren", "Update")) { _, _ -> start(activity, mgr, info) }
            .setNegativeButton(L.t("Később", "Später", "Later")) { _, _ ->
                prefs(activity).edit()
                    .putInt(KEY_SNOOZED_VERSION, info.availableVersionCode())
                    .putLong(KEY_SNOOZED_AT, System.currentTimeMillis())
                    .apply()
            }
            .show()
    }

    /** Play's own full-screen update; the app restarts when it is installed. */
    @Suppress("DEPRECATION")
    private fun start(activity: Activity, mgr: AppUpdateManager, info: AppUpdateInfo) {
        if (!info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)) return
        try {
            mgr.startUpdateFlowForResult(info, activity, AppUpdateOptions.defaultOptions(AppUpdateType.IMMEDIATE), REQUEST)
        } catch (e: Exception) {
            // Play UI not available: nothing to do, the store will update it later
        }
    }
}
