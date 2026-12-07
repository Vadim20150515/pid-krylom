package ua.pidkrylom

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Екран «Бубо каже: стоп», який з'являється замість забороненого додатку. */
class BlockActivity : Activity() {

    companion object {
        const val EXTRA_REASON = "reason"
        const val EXTRA_APP = "app"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        render()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        render()
    }

    private fun render() {
        val reason = intent.getStringExtra(EXTRA_REASON) ?: "Цей додаток зараз недоступний."
        val app = intent.getStringExtra(EXTRA_APP).orEmpty()
        val (root, col) = Ui.screen(this)
        col.addView(Ui.header(this))
        col.addView(Ui.owl(this, 170))
        col.addView(Ui.bubble(this, if (app.isNotEmpty()) "$app зараз спить" else "Бубо каже: стоп!", reason))
        col.addView(Ui.label(this, "Якщо це помилка, попроси батьків змінити правила в «Під Крилом».").apply {
            gravity = android.view.Gravity.CENTER
        })
        col.addView(Ui.spacer(this))
        col.addView(Ui.primary(this, "На головний екран") { goHome() })
        setContentView(root)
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
