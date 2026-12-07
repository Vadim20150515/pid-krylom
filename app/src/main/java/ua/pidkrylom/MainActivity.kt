package ua.pidkrylom

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/**
 * Знайомство з Бубо: вибір «батько чи дитина», реєстрація телефону дитини,
 * код для батьків і увімкнення захисту.
 */
class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var current: () -> Unit = {}
    private var waitingForParent = false
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        route()
    }

    override fun onResume() {
        super.onResume()
        // Повернулися з налаштувань — оновлюємо галочки
        if (prefs.token != null && !waitingForParent) route()
        if (waitingForParent) startWaiting()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacksAndMessages(null)
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    private fun route() {
        when {
            prefs.mode == "parent" -> openParent(null, null)
            prefs.token != null -> {
                val rules = Rules.fromString(prefs.rulesJson)
                when {
                    !rules.linked -> showCode()
                    Usage.allGranted(this) -> showDone()
                    else -> showPermissions()
                }
            }
            else -> showRole()
        }
    }

    private fun show(build: (LinearLayout) -> Unit) {
        val (root, col) = Ui.screen(this)
        col.addView(Ui.header(this))
        build(col)
        setContentView(root)
    }

    private fun background(work: () -> Unit, onError: (Exception) -> Unit) {
        if (busy) return
        busy = true
        io.execute {
            try {
                work()
            } catch (e: Exception) {
                runOnUiThread { onError(e) }
            } finally {
                busy = false
            }
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    // ---------- Перший екран ----------

    private fun showRole() {
        current = ::showRole
        waitingForParent = false
        show { col ->
            col.addView(Ui.owl(this))
            col.addView(Ui.bubble(this, "Привіт! Мене звати Бубо.", "Ти батько чи дитина? Обери знизу."))
            col.addView(Ui.spacer(this))
            col.addView(Ui.primary(this, "Я батько / мама") { showParentName() })
            col.addView(Ui.secondary(this, "Я дитина") { showChildName() })
            col.addView(Ui.quiet(this, "У мене вже є акаунт дитини") { showChildLogin() })
        }
    }

    // ---------- Дитина ----------

    private fun showChildName() {
        current = ::showChildName
        show { col ->
            col.addView(Ui.owl(this, 130))
            col.addView(Ui.bubble(this, "О, класно! А як тебе звати?"))
            col.addView(Ui.spacer(this))
            col.addView(Ui.label(this, "Твоє ім'я"))
            val name = Ui.input(this, "Наприклад, Софійка")
            col.addView(name)
            col.addView(Ui.primary(this, "Далі") {
                val n = name.text.toString().trim()
                if (n.isEmpty()) { toast("Напиши своє ім'я"); return@primary }
                background({
                    val r = Api.register(n, Prefs.deviceName())
                    prefs.mode = "child"
                    prefs.childName = n
                    prefs.code = r.getString("code")
                    prefs.token = r.getString("token")
                    runOnUiThread { showCode() }
                }) { toast("Немає зв'язку з сервером. Перевір інтернет і спробуй ще раз.") }
            })
            col.addView(Ui.quiet(this, "Назад") { showRole() })
        }
    }

    private fun showCode() {
        current = ::showCode
        val name = prefs.childName
        show { col ->
            col.addView(Ui.owl(this, 120))
            col.addView(
                Ui.bubble(
                    this, "Приємно познайомитися, $name!",
                    "Передай цей код одному з батьків. Але нікому, крім своїх батьків, його не кажи!"
                )
            )
            col.addView(Ui.codeCard(this, prefs.code))
            col.addView(Ui.label(this, "Батьки вводять код на сайті або в додатку «Під Крилом». Чекаю…").apply {
                gravity = Gravity.CENTER
            })
        }
        startWaiting()
    }

    private fun startWaiting() {
        waitingForParent = true
        handler.removeCallbacksAndMessages(null)
        val token = prefs.token ?: return
        val check = object : Runnable {
            override fun run() {
                io.execute {
                    val r = runCatching { Api.poll(token) }.getOrNull()
                    if (r != null && r.optBoolean("linked")) {
                        prefs.rulesJson = r.toString()
                        runOnUiThread { waitingForParent = false; handler.removeCallbacksAndMessages(null); showLinked() }
                    }
                }
                handler.postDelayed(this, 3000)
            }
        }
        handler.post(check)
    }

    private fun parentPhrase(rules: Rules): String {
        val n = rules.parentName.ifEmpty { if (rules.parentRole == "mom") "мама" else "тато" }
        return if (rules.parentRole == "mom") "Твою маму звати $n." else "Твого тата звати $n."
    }

    private fun showLinked() {
        current = ::showLinked
        val rules = Rules.fromString(prefs.rulesJson)
        show { col ->
            col.addView(Ui.owl(this))
            col.addView(Ui.bubble(this, "Ура, тепер ми разом!", parentPhrase(rules)))
            col.addView(Ui.spacer(this))
            col.addView(Ui.primary(this, "Далі") { showPermissions() })
        }
    }

    private fun showPermissions() {
        current = ::showPermissions
        val rules = Rules.fromString(prefs.rulesJson)
        val who = if (rules.parentRole == "mom") "маму" else "тата"
        val usage = Usage.hasUsageAccess(this)
        val admin = Usage.isAdminActive(this)
        val guard = Usage.isGuardEnabled(this)
        show { col ->
            col.addView(Ui.owl(this, 110))
            col.addView(Ui.bubble(this, "Останній крок!", "Попроси $who допомогти увімкнути захист. Натисни кожен пункт по черзі."))
            col.addView(step(1, "Доступ до статистики", "Знайди «Під Крилом» і дозволь доступ.", usage) {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            })
            col.addView(step(2, "Адміністратор пристрою", "Натисни «Активувати».", admin) {
                startActivity(
                    Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                        .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, Usage.adminComponent(this))
                        .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, getString(R.string.admin_description))
                )
            })
            col.addView(step(3, "Спеціальні можливості", "Встановлені додатки → «Під Крилом» → увімкнути.", guard) {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            })
            if (Build.VERSION.SDK_INT >= 33 && !guard) {
                col.addView(Ui.label(
                    this,
                    "Якщо «Під Крилом» у списку сірий і не вмикається: відкрий інформацію про додаток → меню ⋮ вгорі → «Дозволити обмежені налаштування». Потім повернись сюди.",
                    size = 14f
                ))
                col.addView(Ui.quiet(this, "Відкрити інформацію про додаток") {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                })
            }
            if (usage && admin && guard) col.addView(Ui.primary(this, "Готово") { showDone() })
        }
    }

    private fun step(n: Int, title: String, hint: String, done: Boolean, onClick: () -> Unit): LinearLayout =
        Ui.card(this).apply {
            addView(TextView(this@MainActivity).apply {
                text = if (done) "✓  $title" else "$n.  $title"
                setTextColor(if (done) Ui.GREEN else Ui.WHITE); textSize = 17f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            addView(TextView(this@MainActivity).apply {
                text = if (done) "Увімкнено" else hint
                setTextColor(Ui.MUTED); textSize = 14f
                setPadding(0, Ui.dp(this@MainActivity, 4), 0, 0)
            })
            if (!done) {
                isClickable = true
                setOnClickListener {
                    runCatching { onClick() }.onFailure { toast("Не вдалося відкрити налаштування") }
                }
            }
        }

    private fun showDone() {
        current = ::showDone
        val rules = Rules.fromString(prefs.rulesJson)
        val usedMin = (Usage.todayByApp(this).filterKeys { it != packageName }.values.sum() / 60_000L).toInt()
        show { col ->
            col.addView(Ui.owl(this))
            col.addView(Ui.bubble(this, "Бубо на варті!", "Правила встановлюють батьки. Я підкажу, коли час відпочити."))
            col.addView(Ui.card(this).apply {
                addView(TextView(this@MainActivity).apply {
                    text = "Сьогодні в телефоні: ${fmt(usedMin)}" +
                        (rules.dailyLimitMin?.let { "\nЛіміт на день: ${fmt(it)}" } ?: "") +
                        (if (rules.nightEnabled) "\nНічний режим увімкнено" else "")
                    setTextColor(Ui.WHITE); textSize = 16f
                })
            })
            col.addView(Ui.label(this, parentPhrase(rules)).apply { gravity = Gravity.CENTER })
        }
    }

    private fun fmt(min: Int): String = if (min >= 60) "${min / 60} год ${min % 60} хв" else "$min хв"

    private fun showChildLogin() {
        current = ::showChildLogin
        show { col ->
            col.addView(Ui.owl(this, 110))
            col.addView(Ui.bubble(this, "Привіт ще раз!", "Введи email і пароль, які тобі створили батьки."))
            col.addView(Ui.label(this, "Email"))
            val email = Ui.input(this, "name@gmail.com", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            col.addView(email)
            col.addView(Ui.label(this, "Пароль"))
            val pass = Ui.input(this, "Пароль", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
            col.addView(pass)
            col.addView(Ui.primary(this, "Увійти") {
                val e = email.text.toString().trim()
                val p = pass.text.toString()
                if (e.isEmpty() || p.isEmpty()) { toast("Заповни email і пароль"); return@primary }
                background({
                    val r = Api.login(e, p, Prefs.deviceName())
                    if (r.has("error")) {
                        runOnUiThread { toast("Неправильний email або пароль") }
                    } else {
                        prefs.mode = "child"
                        prefs.token = r.getString("token")
                        val poll = Api.poll(r.getString("token"))
                        prefs.rulesJson = poll.toString()
                        prefs.childName = poll.optString("name")
                        runOnUiThread { showPermissions() }
                    }
                }) { toast("Немає зв'язку з сервером. Перевір інтернет.") }
            })
            col.addView(Ui.quiet(this, "Назад") { showRole() })
        }
    }

    // ---------- Батьки ----------

    private fun showParentName() {
        current = ::showParentName
        show { col ->
            col.addView(Ui.owl(this, 130))
            col.addView(Ui.bubble(this, "Вітаю! А як вас звати?"))
            col.addView(Ui.spacer(this))
            col.addView(Ui.label(this, "Ваше ім'я"))
            val name = Ui.input(this, "Наприклад, Олег")
            col.addView(name)
            col.addView(Ui.primary(this, "Далі") {
                val n = name.text.toString().trim()
                if (n.isEmpty()) { toast("Напишіть своє ім'я"); return@primary }
                showParentRole(n)
            })
            col.addView(Ui.quiet(this, "Назад") { showRole() })
        }
    }

    private fun showParentRole(name: String) {
        show { col ->
            col.addView(Ui.owl(this, 130))
            col.addView(Ui.bubble(this, "А хто ви для дитини?", "Тато чи мама?"))
            col.addView(Ui.spacer(this))
            col.addView(Ui.primary(this, "Тато") { showParentNice(name, "dad") })
            col.addView(Ui.primary(this, "Мама") { showParentNice(name, "mom") })
            col.addView(Ui.quiet(this, "Назад") { showParentName() })
        }
    }

    private fun showParentNice(name: String, role: String) {
        show { col ->
            col.addView(Ui.owl(this))
            col.addView(Ui.bubble(this, "Приємно познайомитися, $name!", "Чудово! Тепер введіть усе, що просять знизу."))
            col.addView(Ui.spacer(this))
            col.addView(Ui.primary(this, "Зареєструватися або увійти") {
                prefs.mode = "parent"
                openParent(name, role)
            })
        }
    }

    private fun openParent(name: String?, role: String?) {
        startActivity(
            Intent(this, ParentActivity::class.java)
                .putExtra(ParentActivity.EXTRA_NAME, name)
                .putExtra(ParentActivity.EXTRA_ROLE, role)
        )
        finish()
    }
}
