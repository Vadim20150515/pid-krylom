package ua.pidkrylom

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout

/**
 * Батьки попросили питати дозволу на нові додатки:
 * магазин не відкривається, поки батьки не дозволять встановлення.
 */
class StoreActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showAsk()
    }

    private fun page(build: (LinearLayout) -> Unit) {
        val (root, col) = Ui.screen(this)
        col.addView(Ui.header(this))
        build(col)
        setContentView(root)
        Ui.animateIn(col)
    }

    private fun showAsk() {
        val rules = Rules.fromString(Prefs(this).rulesJson)
        val who = if (rules.parentRole == "mom") "Мама просила" else "Тато просив"
        page { col ->
            col.addView(Ui.owl(this, 110))
            col.addView(Ui.bubble(this, "Спершу спитаймо батьків", "$who, щоб нові додатки встановлювали лише з дозволу. Напиши, що хочеш встановити."))
            Ask.store(this, col, onSent = { showSent() }, onGranted = { showGranted() })
            col.addView(Ui.quiet(this, "Не зараз") { goHome() })
        }
    }

    private fun showSent() {
        page { col ->
            col.addView(Ui.owl(this))
            col.addView(Ui.bubble(this, "Запит надіслано!", "Якщо батьки дозволять, я скажу сповіщенням, і в тебе буде 30 хвилин, щоб встановити додаток."))
            col.addView(Ui.spacer(this))
            col.addView(Ui.primary(this, "Добре") { goHome() })
        }
    }

    private fun showGranted() {
        page { col ->
            col.addView(Ui.owl(this))
            col.addView(Ui.bubble(this, "Дозволено!", "У тебе 30 хвилин, щоб встановити додаток."))
            col.addView(Ui.spacer(this))
            col.addView(Ui.primary(this, "Відкрити магазин") {
                packageManager.getLaunchIntentForPackage("com.android.vending")?.let { startActivity(it) }
                finish()
            })
        }
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        goHome()
    }
}
