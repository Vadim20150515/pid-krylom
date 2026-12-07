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

    /** Бубо легенько «дихає» */
    fun breathe(v: View) {
        val sx = android.animation.ObjectAnimator.ofFloat(v, View.SCALE_X, 1f, 1.05f)
        val sy = android.animation.ObjectAnimator.ofFloat(v, View.SCALE_Y, 1f, 1.05f)
        listOf(sx, sy).forEach {
            it.duration = 1600
            it.repeatCount = android.animation.ValueAnimator.INFINITE
            it.repeatMode = android.animation.ValueAnimator.REVERSE
            it.interpolator = android.view.animation.AccelerateDecelerateInterpolator()
            it.start()
        }
    }

    /** Елементи екрана з'являються по черзі */
    fun animateIn(col: LinearLayout) {
        for (i in 0 until col.childCount) {
            val v = col.getChildAt(i)
            v.alpha = 0f
            v.translationY = dp(col.context, 16).toFloat()
            v.animate().alpha(1f).translationY(0f).setStartDelay(i * 45L).setDuration(320)
                .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        }
    }

    /** Ряд вкладок; повертає контейнер */
    fun tabs(c: Context, names: List<String>, selected: Int, onPick: (Int) -> Unit): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            background = round(CARD, dp(c, 16).toFloat())
            setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4))
            layoutParams = lp(c, 16)
            names.forEachIndexed { i, n ->
                addView(TextView(c).apply {
                    text = n; textSize = 14f; gravity = Gravity.CENTER
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(if (i == selected) NAVY else MUTED)
                    if (i == selected) background = round(AMBER, dp(c, 12).toFloat())
                    setPadding(dp(c, 4), dp(c, 12), dp(c, 4), dp(c, 12))
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    isClickable = true
                    setOnClickListener { onPick(i) }
                })
            }
        }

    /** Рядок «назва — значення» з необов'язковою смужкою прогресу */
    fun usageRow(c: Context, name: String, value: String, progress: Float? = null, warn: Boolean = false): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(c, 10), 0, dp(c, 10))
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(TextView(c).apply {
                    text = name; setTextColor(WHITE); textSize = 16f
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(TextView(c).apply {
                    text = value; textSize = 15f; typeface = Typeface.DEFAULT_BOLD
                    setTextColor(if (warn) 0xFFFF8A7A.toInt() else CREAM)
                })
            })
            if (progress != null) {
                val track = android.widget.FrameLayout(c).apply {
                    background = round(0xFF31466F.toInt(), dp(c, 4).toFloat())
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 8)).apply { topMargin = dp(c, 6) }
                }
                val bar = View(c).apply {
                    background = round(if (warn) 0xFFFF8A7A.toInt() else AMBER, dp(c, 4).toFloat())
                    layoutParams = android.widget.FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT)
                }
                track.addView(bar)
                track.post {
                    val w = (track.width * progress.coerceIn(0f, 1f)).toInt()
                    val anim = android.animation.ValueAnimator.ofInt(0, w)
                    anim.duration = 600
                    anim.addUpdateListener { a -> bar.layoutParams = bar.layoutParams.apply { width = a.animatedValue as Int }; bar.requestLayout() }
                    anim.start()
                }
                addView(track)
            }
        }

    fun sectionTitle(c: Context, s: String): TextView = TextView(c).apply {
        text = s; setTextColor(AMBER); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.08f
        layoutParams = lp(c, 18)
    }
}
