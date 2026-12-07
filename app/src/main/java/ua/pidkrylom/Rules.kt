package ua.pidkrylom

import org.json.JSONObject
import java.util.Calendar

/** Правила, які встановили батьки (відповідь child_poll). */
class Rules(json: JSONObject?) {
    val linked: Boolean = json?.optBoolean("linked") ?: false
    val name: String = json?.optString("name").orEmpty()
    val parentName: String = json?.optString("parent_name").takeUnless { it.isNullOrEmpty() || it == "null" } ?: ""
    val parentRole: String = json?.optString("parent_role").takeUnless { it.isNullOrEmpty() || it == "null" } ?: "dad"
    val locked: Boolean = json?.optBoolean("locked") ?: false
    val dailyLimitMin: Int? = json?.let { if (it.isNull("daily_limit_min")) null else it.optInt("daily_limit_min") }
    val nightEnabled: Boolean = json?.optBoolean("night_enabled") ?: false
    private val nightStart: Int = minutesOf(json?.optString("night_start") ?: "21:00")
    private val nightEnd: Int = minutesOf(json?.optString("night_end") ?: "07:00")
    val blocked: Set<String>
    val limits: Map<String, Int>
    val sites: List<String>

    init {
        val b = mutableSetOf<String>()
        val l = mutableMapOf<String, Int>()
        val apps = json?.optJSONArray("apps")
        if (apps != null) {
            for (i in 0 until apps.length()) {
                val a = apps.getJSONObject(i)
                val pkg = a.optString("package")
                if (a.optBoolean("blocked")) b += pkg
                if (!a.isNull("limit_min")) l[pkg] = a.optInt("limit_min")
            }
        }
        blocked = b
        limits = l
        val s = mutableListOf<String>()
        val arr = json?.optJSONArray("sites")
        if (arr != null) for (i in 0 until arr.length()) s += arr.optString(i).lowercase()
        sites = s
    }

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
