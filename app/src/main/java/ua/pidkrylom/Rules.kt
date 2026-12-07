package ua.pidkrylom

import org.json.JSONObject
import java.util.Calendar

/** Правила, які встановили батьки (відповідь child_poll). */
class Rules(json: JSONObject?) {
    val linked: Boolean = json?.optBoolean("linked") ?: false
    val name: String = json?.optString("name").orEmpty()
    val parentName: String = json?.optString("parent_name").takeUnless { it.isNullOrEmpty() || it == "null" } ?: ""
    val parentRole: String = json?.optString("parent_role").takeUnless { it.isNullOrEmpty() || it == "null" } ?: "dad"
    private val locked: Boolean = json?.optBoolean("locked") ?: false
    /** До якого часу заблоковано (мс), null — поки батьки не розблокують */
    val lockedUntilMs: Long? = json?.let { if (it.isNull("locked_until_ms") || !it.has("locked_until_ms")) null else it.optLong("locked_until_ms") }
    val dailyLimitMin: Int? = json?.let { if (it.isNull("daily_limit_min") || !it.has("daily_limit_min")) null else it.optInt("daily_limit_min") }
    val nightEnabled: Boolean = json?.optBoolean("night_enabled") ?: false
    val nightStartText: String = json?.optString("night_start")?.ifEmpty { null } ?: "21:00"
    val nightEndText: String = json?.optString("night_end")?.ifEmpty { null } ?: "07:00"
    private val nightStart: Int = minutesOf(nightStartText)
    private val nightEnd: Int = minutesOf(nightEndText)
    val approveInstalls: Boolean = json?.optBoolean("approve_installs") ?: false
    /** Батьки дали ще часу для всього телефону — до цього моменту (мс) */
    val freeUntilMs: Long? = json?.let { if (it.isNull("free_until_ms") || !it.has("free_until_ms")) null else it.optLong("free_until_ms") }
    /** Батьки дозволили встановлювати додатки — до цього моменту (мс) */
    val installUntilMs: Long? = json?.let { if (it.isNull("install_until_ms") || !it.has("install_until_ms")) null else it.optLong("install_until_ms") }
    val pendingTime: Boolean = json?.optBoolean("pending_time") ?: false
    val removeRequested: Boolean = json?.optBoolean("remove_requested") ?: false
    val blocked: Set<String>
    val pending: Set<String>
    val limits: Map<String, Int>
    val labels: Map<String, String>
    /** Додатковий час для окремих додатків: пакет → до коли (мс) */
    val appFreeUntil: Map<String, Long>
    val sites: List<String>

    init {
        val b = mutableSetOf<String>()
        val p = mutableSetOf<String>()
        val l = mutableMapOf<String, Int>()
        val lab = mutableMapOf<String, String>()
        val free = mutableMapOf<String, Long>()
        val apps = json?.optJSONArray("apps")
        if (apps != null) {
            for (i in 0 until apps.length()) {
                val a = apps.getJSONObject(i)
                val pkg = a.optString("package")
                if (a.optBoolean("blocked")) b += pkg
                if (a.optBoolean("pending")) p += pkg
                if (!a.isNull("limit_min") && a.has("limit_min")) l[pkg] = a.optInt("limit_min")
                a.optString("label").takeIf { it.isNotEmpty() && it != "null" }?.let { lab[pkg] = it }
                if (a.has("free_until_ms") && !a.isNull("free_until_ms")) free[pkg] = a.optLong("free_until_ms")
            }
        }
        blocked = b
        pending = p
        limits = l
        labels = lab
        appFreeUntil = free
        val s = mutableListOf<String>()
        val arr = json?.optJSONArray("sites")
        if (arr != null) for (i in 0 until arr.length()) s += arr.optString(i).lowercase()
        sites = s
    }

    fun isPhoneFree(): Boolean = (freeUntilMs ?: 0L) > System.currentTimeMillis()
    fun isAppFree(pkg: String): Boolean = (appFreeUntil[pkg] ?: 0L) > System.currentTimeMillis()
    fun installWindow(): Boolean = (installUntilMs ?: 0L) > System.currentTimeMillis()

    /** Заблоковано зараз (з урахуванням часу блокування) */
    fun isLockedNow(): Boolean = locked && (lockedUntilMs == null || lockedUntilMs > System.currentTimeMillis())

    fun isNightNow(): Boolean {
        if (!nightEnabled) return false
        val c = Calendar.getInstance()
        val now = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        return if (nightStart <= nightEnd) now in nightStart until nightEnd else now >= nightStart || now < nightEnd
    }

    /** Чи заборонено цей хост, напр. "m.tiktok.com" підпадає під "tiktok.com" */
    fun isSiteBlocked(host: String): Boolean {
        val h = host.lowercase().removePrefix("www.")
        return sites.any { d -> h == d || h.endsWith(".$d") }
    }

    companion object {
        private fun minutesOf(hhmm: String): Int {
            val p = hhmm.split(":")
            return (p.getOrNull(0)?.toIntOrNull() ?: 0) * 60 + (p.getOrNull(1)?.toIntOrNull() ?: 0)
        }

        fun fromString(s: String?): Rules = Rules(s?.let { runCatching { JSONObject(it) }.getOrNull() })
    }
}
