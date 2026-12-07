package ua.pidkrylom

import android.content.Context
import android.telecom.TelecomManager

/** Коли телефон недоступний: блокування батьків, нічний режим, шкільний час або вичерпаний ліміт. */
enum class PhoneLock(val title: String) {
    LOCKED("Час відпочити!"),
    NIGHT("Нічний режим"),
    SCHOOL("Шкільний час"),
    DAILY("Час на сьогодні закінчився");

    companion object {
        fun reason(rules: Rules, totalMin: Int): PhoneLock? {
            if (!rules.linked) return null
            if (rules.isPhoneFree()) return null
            if (rules.isLockedNow()) return LOCKED
            if (rules.isNightNow()) return NIGHT
            if (rules.isSchoolNow()) return SCHOOL
            val daily = rules.dailyLimitMin
            if (daily != null && totalMin >= daily) return DAILY
            return null
        }

        /** Які додатки все ж можна відкрити в цьому режимі */
        fun allowed(reason: PhoneLock, rules: Rules): Set<String> = when (reason) {
            LOCKED -> emptySet()
            NIGHT -> if (rules.unlimitedAtNight) rules.unlimited else emptySet()
            SCHOOL, DAILY -> rules.unlimited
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

        /** Хвилини на екрані сьогодні, без головного екрана, «Під Крилом» і «завжди дозволених» */
        fun totalMinutes(context: Context, usage: Map<String, Long>, homes: Set<String>, rules: Rules? = null): Int =
            (usage.filterKeys {
                it != context.packageName && it !in homes && it !in GuardService.ALWAYS_ALLOWED &&
                    (rules == null || it !in rules.unlimited)
            }.values.sum() / 60_000L).toInt()
    }
}
