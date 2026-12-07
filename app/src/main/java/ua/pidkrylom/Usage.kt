package ua.pidkrylom

import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import java.util.Calendar

/** Час використання, список додатків і перевірка дозволів. */
object Usage {

    fun hasUsageAccess(context: Context): Boolean {
        val ops = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun adminComponent(context: Context) = ComponentName(context, AdminReceiver::class.java)

    fun isAdminActive(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        return dpm.isAdminActive(adminComponent(context))
    }

    fun isGuardEnabled(context: Context): Boolean {
        if (GuardService.running) return true
        val enabled = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.contains("${context.packageName}/", ignoreCase = true)
    }

    fun allGranted(context: Context) =
        hasUsageAccess(context) && isAdminActive(context) && isGuardEnabled(context)

    private fun startOfToday(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    /** Мілісекунди на екрані за сьогодні по кожному додатку */
    fun todayByApp(context: Context): Map<String, Long> {
        if (!hasUsageAccess(context)) return emptyMap()
        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(startOfToday(), now) ?: return emptyMap()
        val started = HashMap<String, Long>()
        val total = HashMap<String, Long>()
        val e = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            when (e.eventType) {
                // 1 = ACTIVITY_RESUMED (MOVE_TO_FOREGROUND), 2 = ACTIVITY_PAUSED (MOVE_TO_BACKGROUND)
                1 -> started[pkg] = e.timeStamp
                2 -> started.remove(pkg)?.let { s -> total[pkg] = (total[pkg] ?: 0L) + (e.timeStamp - s) }
            }
        }
        // Додаток, відкритий просто зараз
        started.forEach { (pkg, s) -> if (now - s < 6 * 3600_000L) total[pkg] = (total[pkg] ?: 0L) + (now - s) }
        return total
    }

    /** Додатки з іконкою на головному екрані: пакет → назва */
    fun launcherApps(context: Context): Map<String, String> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val result = sortedMapOf<String, String>()
        @Suppress("DEPRECATION")
        for (ri in pm.queryIntentActivities(intent, 0)) {
            val pkg = ri.activityInfo.packageName
            if (pkg == context.packageName) continue
            result[pkg] = ri.loadLabel(pm).toString()
        }
        return result
    }

    /** Пакети головного екрана (лаунчера) — їх ніколи не блокуємо */
    fun homePackages(context: Context): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        @Suppress("DEPRECATION")
        return context.packageManager.queryIntentActivities(intent, 0).map { it.activityInfo.packageName }.toSet()
    }
}
