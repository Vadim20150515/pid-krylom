package ua.pidkrylom

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Повноекранне «Час відпочити!», поки батьки тримають телефон заблокованим.
 * Кнопки «Назад» і «Додому» не допомагають: служба одразу повертає цей екран.
 */
class LockActivity : Activity() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private var timer: TextView? = null

    private val tick = object : Runnable {
        override fun run() {
            val rules = Rules.fromString(prefs.rulesJson)
            if (prefs.token == null || !rules.isLockedNow()) {
                finish()
                return
            }
            timer?.text = timeLeft(rules)
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_FULLSCREEN

        val rules = Rules.fromString(prefs.rulesJson)
        val who = if (rules.parentRole == "mom") "Твоя мама заблокувала" else "Твій тато заблокував"
        val (root, col) = Ui.screen(this)
        col.addView(Ui.header(this))
        col.addView(Ui.owl(this, 190).also { Ui.breathe(it) })
        col.addView(Ui.bubble(this, "Час відпочити!", "$who телефон. Відклади його, пограйся, погуляй або почитай."))
        timer = Ui.label(this, timeLeft(rules), Ui.CREAM, 20f).apply { gravity = Gravity.CENTER }
        col.addView(timer)
        col.addView(Ui.spacer(this))
        col.addView(Ui.label(this, "Дзвінки працюють. Якщо щось сталося, телефонуй батькам.", size = 14f).apply {
            gravity = Gravity.CENTER
        })
        setContentView(root)
    }

    private fun timeLeft(rules: Rules): String {
        val until = rules.lockedUntilMs ?: return "Поки батьки не розблокують"
        val left = ((until - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
        val h = left / 3600
        val m = (left % 3600) / 60
        val s = left % 60
        val clock = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(until))
        val rest = if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%02d:%02d", m, s)
        return "Розблокується о $clock\nЗалишилось $rest"
    }

    override fun onResume() {
        super.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Вийти не можна
    }
}
