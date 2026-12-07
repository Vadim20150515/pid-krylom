package ua.pidkrylom

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Маленький набір елементів інтерфейсу в стилі Бубо. */
object Ui {
    val NAVY = 0xFF1B2A4A.toInt()
    val CARD = 0xFF24365E.toInt()
    val AMBER = 0xFFF2A541.toInt()
    val CREAM = 0xFFFBD99A.toInt()
    val MUTED = 0xFFC9D3E6.toInt()
    val WHITE = 0xFFFFFFFF.toInt()
    val GREEN = 0xFF7BD88F.toInt()
    val LINE = 0xFF4C6A9E.toInt()

    fun dp(c: Context, v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), c.resources.displayMetrics).toInt()

    private fun round(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

    private fun lp(c: Context, top: Int = 12) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(c, top) }

    /** Екран: прокрутка + вертикальна колонка. Повертає (корінь, колонка) */
    fun screen(c: Context): Pair<View, LinearLayout> {
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(c, 24), dp(c, 28), dp(c, 24), dp(c, 32))
        }
        val scroll = ScrollView(c).apply {
            setBackgroundColor(NAVY)
            isFillViewport = true
            addView(col)
        }
        return scroll to col
    }

    fun header(c: Context): TextView = TextView(c).apply {
        text = c.getString(R.string.app_name)
        setTextColor(WHITE); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
    }

    fun owl(c: Context, size: Int = 150): ImageView = ImageView(c).apply {
        setImageResource(R.drawable.bubo)
        contentDescription = "Совеня Бубо"
        layoutParams = LinearLayout.LayoutParams(dp(c, size), dp(c, size)).apply {
            gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(c, 12)
        }
    }

    /** Хмаринка, в якій говорить Бубо */
    fun bubble(c: Context, title: String, sub: String? = null): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = round(WHITE, dp(c, 22).toFloat())
        setPadding(dp(c, 20), dp(c, 18), dp(c, 20), dp(c, 18))
        layoutParams = lp(c, 16)
        addView(TextView(c).apply {
            text = title; setTextColor(NAVY); textSize = 19f; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        if (sub != null) addView(TextView(c).apply {
            text = sub; setTextColor(NAVY); textSize = 16f; gravity = Gravity.CENTER
            setPadding(0, dp(c, 6), 0, 0)
        })
    }

    fun label(c: Context, s: String, color: Int = MUTED, size: Float = 15f): TextView = TextView(c).apply {
        text = s; setTextColor(color); textSize = size
        layoutParams = lp(c, 14)
    }

    fun primary(c: Context, s: String, onClick: () -> Unit): TextView = button(c, s, AMBER, NAVY, 0, onClick)

    fun secondary(c: Context, s: String, onClick: () -> Unit): TextView = button(c, s, 0x00000000, WHITE, CREAM, onClick)

    fun quiet(c: Context, s: String, onClick: () -> Unit): TextView = button(c, s, 0x00000000, MUTED, LINE, onClick).apply {
        textSize = 15f
    }

    private fun button(c: Context, s: String, bg: Int, fg: Int, border: Int, onClick: () -> Unit) = TextView(c).apply {
        text = s; setTextColor(fg); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER; isAllCaps = false
        minHeight = dp(c, 56)
        setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12))
        background = round(bg, dp(c, 18).toFloat(), if (border != 0) dp(c, 2) else 0, border)
        isClickable = true; isFocusable = true
        setOnClickListener { onClick() }
        layoutParams = lp(c, 12)
    }

    fun input(c: Context, hint: String, type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS): EditText =
        EditText(c).apply {
            this.hint = hint; inputType = type; setSingleLine()
            setTextColor(NAVY); setHintTextColor(0xFF7A869E.toInt()); textSize = 18f
            background = round(WHITE, dp(c, 16).toFloat())
            setPadding(dp(c, 18), dp(c, 14), dp(c, 18), dp(c, 14))
            layoutParams = lp(c, 8)
        }

    fun card(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = round(CARD, dp(c, 18).toFloat())
        setPadding(dp(c, 18), dp(c, 16), dp(c, 18), dp(c, 16))
        layoutParams = lp(c, 12)
    }

    fun codeCard(c: Context, code: String): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = round(CARD, dp(c, 20).toFloat(), dp(c, 2), AMBER)
        setPadding(dp(c, 18), dp(c, 18), dp(c, 18), dp(c, 18))
        layoutParams = lp(c, 16)
        addView(TextView(c).apply {
            text = "Твій секретний код"; setTextColor(MUTED); textSize = 14f; gravity = Gravity.CENTER
        })
        addView(TextView(c).apply {
            text = if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else code
            setTextColor(CREAM); textSize = 42f; typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.12f; gravity = Gravity.CENTER
        })
    }

    fun spacer(c: Context): View = View(c).apply {
        layoutParams = LinearLayout.LayoutParams(1, 0, 1f)
    }
}
