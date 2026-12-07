package ua.pidkrylom

import android.content.Context
import android.telecom.TelecomManager

/** Коли весь телефон недоступний: блокування батьків, нічний режим або вичерпаний денний ліміт. */
enum class PhoneLock(val title: String) {
    LOCKED("Час відпочити!"),
    NIGHT("Нічний режим"),
    DAILY("Час на сьогодні закінчився");

    companion object {
        fun reason(rules: Rules, totalMin: Int): PhoneLock? {
            if (!rules.linked) return null
            if (rules.isPhoneFree()) return null
            if (rules.isLockedNow()) return LOCKED
            if (rules.isNightNow()) return NIGHT
            val daily = rules.dailyLimitMin
            if (daily != null && totalMin >= daily) return DAILY
            return null
        }

        /** Додатки для дзвінків, які працюють навіть тоді, коли телефон заблоковано */
        fun callApps(context: Context): Set<String> {
            val set = mutableSetOf(
                "com.android.dialer", "com.google.android.dialer", "com.samsung.android.dialer",
                "com.android.contacts", "com.google.android.contacts", "com.samsung.android.contacts",
                "com.android.phone", "com.android.server.telecom", "com.android.incallui",
                "com.samsung.android.incallui", "com.android.emergency",
            )
            runCatching {
                val tm = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
                tm.defaultDialerPackage?.let { set += it }
            }
            return set
        }

        /** Хвилини на екрані сьогодні, без головного екрана й самого «Під Крилом» */
        fun totalMinutes(context: Context, usage: Map<String, Long>, homes: Set<String>): Int =
            (usage.filterKeys { it != context.packageName && it !in homes && it !in GuardService.ALWAYS_ALLOWED }
                .values.sum() / 60_000L).toInt()
    }
}
