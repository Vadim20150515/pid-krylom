package ua.pidkrylom

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * Дитина встановила новий додаток, а батьки попросили питати дозволу.
 * Три кнопки: «Добре», «Ввести код», «Спитати в повідомленні».
 */
class InstallActivity : Activity() {

    companion object {
        const val EXTRA_PACKAGE = "package"
        const val EXTRA_LABEL = "label"
    }

    private val io = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private var pkg = ""
    private var label = ""

    /** Батьки могли вирішити на сайті — перевіряємо кожні 3 с */
    private val watch = object : Runnable {
        override fun run() {
            val rules = Rules.fromString(prefs.rulesJson)
            if (pkg !in rules.pending) {
                if (pkg in rules.blocked) showResult(false) else showResult(true)
                return
            }
            handler.postDelayed(this, 3000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        readIntent(intent)
        showMain()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readIntent(intent)
        showMain()
    }

    private fun readIntent(i: Intent) {
        pkg = i.getStringExtra(EXTRA_PACKAGE).orEmpty()
        label = i.getStringExtra(EXTRA_LABEL).orEmpty().ifEmpty { "Новий додаток" }
    }

    override fun onResume() {
        super.onResume()
        handler.postDelayed(watch, 3000)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(watch)
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun page(build: (LinearLayout) -> Unit) {
        val (root, col) = Ui.screen(this)
        col.addView(Ui.header(this))
        build(col)
        setContentView(root)
        Ui.animateIn(col)
    }

    private fun showMain() {
        val rules = Rules.fromString(prefs.rulesJson)
        val who = if (rules.parentRole == "mom") "Мама просила" else "Тато просив"
        page { col ->
            col.addView(Ui.owl(this, 130))
            col.addView(Ui.bubble(this, "Ого, новий додаток: $label!", "$who, щоб нові додатки спершу дозволяли батьки. Поки що $label спить."))
            col.addView(Ui.spacer(this))
            col.addView(Ui.primary(this, "Добре") { goHome() })
            col.addView(Ui.secondary(this, "Ввести код") { showCode() })
            col.addView(Ui.secondary(this, "Спитати в повідомленні") { showAsk() })
        }
    }

    private fun showCode() {
        page { col ->
            col.addView(Ui.owl(this, 110))
            col.addView(Ui.bubble(this, "Введи код батьків", "Попроси тата чи маму ввести свій код батьків або сказати його тобі."))
            col.addView(Ui.label(this, "Код"))
            val code = Ui.input(this, "Код батьків", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD).apply {
                textSize = 26f; gravity = Gravity.CENTER; letterSpacing = 0.2f
            }
            col.addView(code)
            col.addView(Ui.primary(this, "Підтвердити") {
                val c = code.text.toString().filter { it.isDigit() }
                if (c.length < 4) { toast("Код має щонайменше 4 цифри"); return@primary }
                val token = prefs.token ?: return@primary
                io.execute {
                    val r = runCatching { Api.redeem(token, pkg, c) }.getOrNull()
                    runOnUiThread {
                        when {
                            r == null -> toast("Немає інтернету. Спробуй ще раз.")
                            r.optBoolean("ok") -> { GuardService.instance?.syncSoon(); showResult(true) }
                            r.optString("error") == "too_many" -> toast("Забагато спроб. Попроси батьків дозволити на сайті.")
                            r.optString("error") == "no_pin" -> toast("Батьки ще не створили код батьків. Попроси їх зробити це на сайті.")
                            else -> toast("Неправильний код")
                        }
                    }
                }
            })
            col.addView(Ui.quiet(this, "Назад") { showMain() })
        }
    }

    private fun showAsk() {
        page { col ->
            col.addView(Ui.owl(this, 110))
            col.addView(Ui.bubble(this, "Напиши батькам", "Розкажи, навіщо тобі $label. Батьки побачать повідомлення й вирішать."))
            col.addView(Ui.label(this, "Повідомлення"))
            val msg = Ui.input(this, "Наприклад: для школи", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES).apply {
                setSingleLine(false); minLines = 3
            }
            col.addView(msg)
            col.addView(Ui.primary(this, "Надіслати") {
                val token = prefs.token ?: return@primary
                val text = msg.text.toString().trim()
                io.execute {
                    val r = runCatching { Api.ask(token, pkg, text) }.getOrNull()
                    runOnUiThread {
                        if (r != null && r.optBoolean("ok")) showSent()
                        else toast("Не вдалося надіслати. Перевір інтернет.")
                    }
                }
            })
            col.addView(Ui.quiet(this, "Назад") { showMain() })
        }
    }

    private fun showSent() {
        page { col ->
            col.addView(Ui.owl(this))
            col.addView(Ui.bubble(this, "Надіслано!", "Батьки отримали твоє повідомлення. Щойно вони вирішать, я скажу."))
            col.addView(Ui.spacer(this))
            col.addView(Ui.primary(this, "Добре") { goHome() })
        }
    }

    private fun showResult(allowed: Boolean) {
        handler.removeCallbacks(watch)
        page { col ->
            col.addView(Ui.owl(this))
            if (allowed) col.addView(Ui.bubble(this, "Ура! $label дозволено", "Можеш відкривати."))
            else col.addView(Ui.bubble(this, "Батьки не дозволили $label", "Можна поговорити з ними про це пізніше."))
            col.addView(Ui.spacer(this))
            col.addView(Ui.primary(this, "Добре") { goHome() })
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
