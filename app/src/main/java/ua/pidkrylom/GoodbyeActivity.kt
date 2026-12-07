package ua.pidkrylom

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

/** Батьки вимкнули контроль: Бубо прощається й трохи плаче. */
class GoodbyeActivity : Activity() {

    companion object {
        /** Знімаємо весь захист з телефону: адміністратор, «заморожені» додатки, дані */
        fun release(c: Context) {
            val prefs = Prefs(c)
            val dpm = c.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
            val admin = Usage.adminComponent(c)
            if (dpm.isDeviceOwnerApp(c.packageName)) {
                runCatching { dpm.setPackagesSuspended(admin, prefs.suspended.toTypedArray(), false) }
                @Suppress("DEPRECATION")
                runCatching { dpm.clearDeviceOwnerApp(c.packageName) }
            }
            prefs.suspended = emptySet()
            runCatching { dpm.removeActiveAdmin(admin) }
            prefs.clearChild()
        }
    }

    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (root, col) = Ui.screen(this)
        col.addView(Ui.header(this))
        col.addView(cryingOwl())
        col.addView(Ui.bubble(this, "Вже час прощатися…", "Батьки вимкнули батьківський контроль. Мені було дуже приємно бути поруч з тобою! Бережи себе і не сиди в телефоні до ночі. Бувай!"))
        col.addView(Ui.spacer(this))
        col.addView(Ui.label(this, "Тепер «Під Крилом» можна видалити.", size = 14f).apply { gravity = Gravity.CENTER })
        col.addView(Ui.primary(this, "Видалити додаток") {
            runCatching { startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName"))) }
        })
        col.addView(Ui.quiet(this, "Закрити") {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
        })
        setContentView(root)
        Ui.animateIn(col)
    }

    /** Бубо з краплинками сліз, що падають з очей */
    private fun cryingOwl(): View {
        val size = Ui.dp(this, 190)
        val frame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL; topMargin = Ui.dp(this@GoodbyeActivity, 12)
            }
        }
        val owl = Ui.owl(this, 190).apply { layoutParams = FrameLayout.LayoutParams(size, size) }
        frame.addView(owl)
        // Бубо трохи хитається від суму
        ObjectAnimator.ofFloat(owl, View.ROTATION, -3f, 3f).apply {
            duration = 1400; repeatCount = ValueAnimator.INFINITE; repeatMode = ValueAnimator.REVERSE; start()
        }
        // Очі Бубо приблизно на 36% і 64% ширини, 47% висоти
        listOf(0.33f, 0.61f).forEachIndexed { i, x -> scheduleTear(frame, size, x, i * 700L) }
        return frame
    }

    private fun scheduleTear(frame: FrameLayout, size: Int, xFrac: Float, delay: Long) {
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (isFinishing) return
                val w = Ui.dp(this@GoodbyeActivity, 9)
                val h = Ui.dp(this@GoodbyeActivity, 13)
                val tear = View(this@GoodbyeActivity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0xCC4C9BE8.toInt())
                    }
                    layoutParams = FrameLayout.LayoutParams(w, h).apply {
                        leftMargin = (size * xFrac).toInt()
                        topMargin = (size * 0.47f).toInt()
                    }
                    alpha = 0f
                }
                frame.addView(tear)
                tear.animate().alpha(1f).setDuration(200).withEndAction {
                    tear.animate().translationY(size * 0.35f).alpha(0f).setDuration(1100)
                        .withEndAction { frame.removeView(tear) }.start()
                }.start()
                handler.postDelayed(this, 1500)
            }
        }, delay)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
