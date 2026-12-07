package ua.pidkrylom

import android.accessibilityservice.AccessibilityService
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/**
 * Бубо на варті: служба спеціальних можливостей бачить, який додаток відкрито,
 * і закриває його, якщо так вирішили батьки. Також раз на 15 с забирає правила
 * з сервера і раз на хвилину надсилає час використання.
 */
class GuardService : AccessibilityService() {

    companion object {
        @Volatile var running = false

        private const val POLL_MS = 15_000L
        private const val REPORT_MS = 60_000L

        /** Ніколи не блокуємо: системна панель, дзвінки, екстрені виклики */
        private val ALWAYS_ALLOWED = setOf(
            "com.android.systemui", "android",
            "com.android.phone", "com.android.server.telecom", "com.android.incallui",
            "com.android.dialer", "com.google.android.dialer", "com.samsung.android.dialer",
            "com.samsung.android.incallui", "com.android.emergency", "com.google.android.apps.safetyhub",
        )

        /** Екрани, з яких можна вимкнути захист */
        private val SETTINGS = setOf(
            "com.android.settings", "com.samsung.android.settings", "com.miui.securitycenter",
            "com.android.packageinstaller", "com.google.android.packageinstaller",
            "com.samsung.android.packageinstaller", "com.google.android.permissioncontroller",
        )

        /** Рядок адреси в популярних браузерах */
        private val URL_BARS = mapOf(
            "com.android.chrome" to listOf("com.android.chrome:id/url_bar"),
            "com.chrome.beta" to listOf("com.chrome.beta:id/url_bar"),
            "com.brave.browser" to listOf("com.brave.browser:id/url_bar"),
            "com.microsoft.emmx" to listOf("com.microsoft.emmx:id/url_bar"),
            "com.opera.browser" to listOf("com.opera.browser:id/url_field"),
            "com.opera.mini.native" to listOf("com.opera.mini.native:id/url_field"),
            "org.mozilla.firefox" to listOf("org.mozilla.firefox:id/mozac_browser_toolbar_url_view"),
            "com.sec.android.app.sbrowser" to listOf("com.sec.android.app.sbrowser:id/location_bar_edit_text"),
            "com.yandex.browser" to listOf("com.yandex.browser:id/bro_omnibar_address_title_text"),
            "com.mi.globalbrowser" to listOf("com.mi.globalbrowser:id/url"),
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var prefs: Prefs

    @Volatile private var rules = Rules(null)
    @Volatile private var usage: Map<String, Long> = emptyMap()
    private var homes: Set<String> = emptySet()
    private var currentPkg = ""
    private var lastBlockAt = 0L
    private var lastContentCheck = 0L
    private var lastReportAt = 0L
    private var wasLocked = false
    private var connectedAt = 0L

    private val tick = object : Runnable {
        override fun run() {
            io.execute { sync() }
            handler.postDelayed(this, POLL_MS)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        connectedAt = System.currentTimeMillis()
        prefs = Prefs(this)
        rules = Rules.fromString(prefs.rulesJson)
        wasLocked = rules.locked
        homes = Usage.homePackages(this)
        handler.post(tick)
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacksAndMessages(null)
        io.shutdownNow()
        super.onDestroy()
    }

    override fun onInterrupt() {}

    // ---------- Синхронізація з сервером ----------

    private fun sync() {
        val token = prefs.token ?: return
        try {
            val r = Api.poll(token)
            if (r.optString("error") == "unknown_device") {
                // Батьки видалили дитину на сайті — захист знято
                prefs.clearChild()
                rules = Rules(null)
                return
            }
            prefs.rulesJson = r.toString()
            if (r.optString("name").isNotEmpty()) prefs.childName = r.optString("name")
            rules = Rules(r)
        } catch (_: Exception) {
            // Немає інтернету — працюємо за останніми відомими правилами
        }

        usage = Usage.todayByApp(this)

        if (rules.locked && !wasLocked) lockScreenNow()
        wasLocked = rules.locked

        val now = System.currentTimeMillis()
        if (now - lastReportAt > REPORT_MS) {
            lastReportAt = now
            runCatching { report(token) }
        }
        handler.post { if (currentPkg.isNotEmpty()) enforce(currentPkg) }
    }

    private fun report(token: String) {
        val apps = JSONArray()
        for ((pkg, label) in Usage.launcherApps(this)) {
            apps.put(JSONObject().put("package", pkg).put("label", label).put("used", minutes(pkg)))
        }
        val ok = Usage.hasUsageAccess(this) && Usage.isAdminActive(this)
        Api.report(token, totalMinutes(), apps, ok)
    }

    private fun minutes(pkg: String): Int = ((usage[pkg] ?: 0L) / 60_000L).toInt()

    private fun totalMinutes(): Int =
        (usage.filterKeys { it != packageName && it !in homes && it !in ALWAYS_ALLOWED }
            .values.sum() / 60_000L).toInt()

    private fun lockScreenNow() {
        if (!Usage.isAdminActive(this)) return
        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        handler.post { runCatching { dpm.lockNow() } }
    }

    // ---------- Блокування ----------

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (prefs.token == null) return

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (pkg != packageName) currentPkg = pkg
            if (enforce(pkg)) return
        }

        val now = System.currentTimeMillis()
        if (now - lastContentCheck < 700) return
        if (pkg in URL_BARS || pkg in SETTINGS) {
            lastContentCheck = now
            if (pkg in URL_BARS) checkUrl(pkg)
            if (pkg in SETTINGS) protectSettings()
        }
    }

    /** true — додаток заблоковано */
    private fun enforce(pkg: String): Boolean {
        val reason = reasonFor(pkg) ?: return false
        block(reason, pkg)
        return true
    }

    private fun reasonFor(pkg: String): String? {
        if (pkg == packageName || pkg in ALWAYS_ALLOWED || pkg in homes) return null
        if (!rules.linked) return null
        val r = rules
        if (r.locked) return "Батьки заблокували телефон."
        if (r.isNightNow()) return "Нічний режим. Час відпочити й поспати!"
        val daily = r.dailyLimitMin
        if (daily != null && totalMinutes() >= daily) return "Час у телефоні на сьогодні закінчився."
        if (pkg in r.blocked) return "Цей додаток заблокували батьки."
        val limit = r.limits[pkg]
        if (limit != null && minutes(pkg) >= limit) return "Ліміт часу для цього додатку на сьогодні закінчився."
        return null
    }

    private fun block(reason: String, pkg: String) {
        val now = System.currentTimeMillis()
        if (now - lastBlockAt < 800) return
        lastBlockAt = now
        performGlobalAction(GLOBAL_ACTION_HOME)
        val label = Usage.launcherApps(this)[pkg] ?: ""
        startActivity(
            Intent(this, BlockActivity::class.java)
                .putExtra(BlockActivity.EXTRA_REASON, reason)
                .putExtra(BlockActivity.EXTRA_APP, label)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        )
    }

    private fun checkUrl(pkg: String) {
        if (rules.sites.isEmpty()) return
        val root = rootInActiveWindow ?: return
        for (id in URL_BARS[pkg].orEmpty()) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id) ?: continue
            for (node in nodes) {
                val text = node.text?.toString()?.trim().orEmpty()
                if (text.isEmpty() || node.isFocused) continue
                val host = hostOf(text) ?: continue
                if (rules.isSiteBlocked(host)) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    block("Сайт $host заборонили батьки.", "")
                    return
                }
            }
        }
    }

    private fun hostOf(text: String): String? {
        val withScheme = if (text.contains("://")) text else "https://$text"
        val host = runCatching { Uri.parse(withScheme).host }.getOrNull() ?: return null
        return if (host.contains('.')) host else null
    }

    /** Не даємо вимкнути захист у налаштуваннях, поки телефон під'єднано до батьків */
    private fun protectSettings() {
        // Хвилина на завершення налаштування, щоб не заважати одразу після увімкнення
        if (System.currentTimeMillis() - connectedAt < 60_000L) return
        if (!rules.linked || !Usage.isAdminActive(this) || !Usage.hasUsageAccess(this)) return
        val root = rootInActiveWindow ?: return
        val found = root.findAccessibilityNodeInfosByText(getString(R.string.app_name))
        if (!found.isNullOrEmpty() && found.any { it.isVisibleToUser }) {
            block("Налаштування захисту можуть змінювати лише батьки.", "")
        }
    }
}
