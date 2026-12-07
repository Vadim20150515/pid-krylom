package ua.pidkrylom

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Набір елементів інтерфейсу. Та сама світла тема, що й на сайті батьків. */
object Ui {
    val NAVY = 0xFF1B2A4A.toInt()      // кнопки, акценти
    val TEXT = 0xFF121A2B.toInt()      // основний текст
    val MUTED = 0xFF5B6475.toInt()     // другорядний текст
    val CARD = 0xFFFFFFFF.toInt()      // картки
    val BORDER = 0xFFE3E6EC.toInt()
    val TRACK = 0xFFEEF0F4.toInt()
    val AMBER = 0xFFF2A541.toInt()
    val SOFT = 0xFFEAF0FB.toInt()      // світло-синій фон
    val RED = 0xFFB42318.toInt()
    val GREEN = 0xFF1E7B4F.toInt()
    val WHITE = 0xFFFFFFFF.toInt()

    fun dp(c: Context, v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), c.resources.displayMetrics).toInt()

    private fun round(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius
        if (stroke > 0) setStroke(stroke, strokeColor)
    }

    private fun lp(c: Context, top: Int = 12) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { topMargin = dp(c, top) }

    /** Фон як на сайті: м'який градієнт і кольорові плями */
    fun background(c: Context): LayerDrawable {
        val base = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(0xFFF7F8FC.toInt(), 0xFFEEF2FB.toInt(), 0xFFFBF4EA.toInt())
        )
        fun blob(color: Int, cx: Float, cy: Float, r: Int) = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            colors = intArrayOf(color, color and 0x00FFFFFF)
            gradientRadius = dp(c, r).toFloat()
            setGradientCenter(cx, cy)
        }
        return LayerDrawable(arrayOf(
            base,
            blob(0x66BFD0F5, 0.1f, 0.05f, 320),
            blob(0x55FAD9A8, 0.95f, 0.45f, 300),
            blob(0x44D6CBF5, 0.4f, 1.0f, 280),
        ))
    }

    /** Екран: прокрутка + вертикальна колонка. Повертає (корінь, колонка) */
    fun screen(c: Context): Pair<View, LinearLayout> {
        val col = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(c, 22), dp(c, 24), dp(c, 22), dp(c, 28))
        }
        val scroll = ScrollView(c).apply {
            background = background(c)
            isFillViewport = true
            addView(col)
        }
        return scroll to col
    }

    fun header(c: Context): TextView = TextView(c).apply {
        text = c.getString(R.string.app_name)
        setTextColor(TEXT); textSize = 18f; typeface = Typeface.DEFAULT_BOLD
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
        background = round(CARD, dp(c, 22).toFloat(), dp(c, 1), BORDER)
        elevation = dp(c, 3).toFloat()
        setPadding(dp(c, 20), dp(c, 18), dp(c, 20), dp(c, 18))
        layoutParams = lp(c, 16)
        addView(TextView(c).apply {
            text = title; setTextColor(TEXT); textSize = 19f; typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        if (sub != null) addView(TextView(c).apply {
            text = sub; setTextColor(MUTED); textSize = 16f; gravity = Gravity.CENTER
            setPadding(0, dp(c, 6), 0, 0)
        })
    }

    fun label(c: Context, s: String, color: Int = MUTED, size: Float = 15f): TextView = TextView(c).apply {
        text = s; setTextColor(color); textSize = size
        layoutParams = lp(c, 14)
    }

    fun primary(c: Context, s: String, onClick: () -> Unit): TextView = button(c, s, NAVY, WHITE, 0, onClick)

    fun danger(c: Context, s: String, onClick: () -> Unit): TextView = button(c, s, RED, WHITE, 0, onClick)

    fun secondary(c: Context, s: String, onClick: () -> Unit): TextView = button(c, s, CARD, TEXT, 0xFFC9CFDA.toInt(), onClick)

    fun quiet(c: Context, s: String, onClick: () -> Unit): TextView = button(c, s, 0x00000000, MUTED, 0, onClick).apply {
        textSize = 15f
    }

    private fun button(c: Context, s: String, bg: Int, fg: Int, border: Int, onClick: () -> Unit) = TextView(c).apply {
        text = s; setTextColor(fg); textSize = 17f; typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER; isAllCaps = false
        minHeight = dp(c, 54)
        setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12))
        background = round(bg, dp(c, 14).toFloat(), if (border != 0) dp(c, 1) else 0, border)
        if (bg != 0) elevation = dp(c, 1).toFloat()
        isClickable = true; isFocusable = true
        setOnClickListener {
            animate().scaleX(0.97f).scaleY(0.97f).setDuration(70).withEndAction {
                animate().scaleX(1f).scaleY(1f).setDuration(90).start()
            }.start()
            onClick()
        }
        layoutParams = lp(c, 12)
    }

    fun input(c: Context, hint: String, type: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS): EditText =
        EditText(c).apply {
            this.hint = hint; inputType = type; setSingleLine()
            setTextColor(TEXT); setHintTextColor(0xFF8A93A6.toInt()); textSize = 18f
            background = round(CARD, dp(c, 12).toFloat(), dp(c, 1), 0xFFC9CFDA.toInt())
            setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14))
            layoutParams = lp(c, 8)
        }

    fun card(c: Context): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        background = round(CARD, dp(c, 16).toFloat(), dp(c, 1), BORDER)
        setPadding(dp(c, 18), dp(c, 14), dp(c, 18), dp(c, 14))
        layoutParams = lp(c, 12)
    }

    fun codeCard(c: Context, code: String): LinearLayout = LinearLayout(c).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = round(0xFFFFF6E5.toInt(), dp(c, 18).toFloat(), dp(c, 2), AMBER)
        setPadding(dp(c, 18), dp(c, 18), dp(c, 18), dp(c, 18))
        layoutParams = lp(c, 16)
        addView(TextView(c).apply {
            text = "Твій секретний код"; setTextColor(MUTED); textSize = 14f; gravity = Gravity.CENTER
        })
        addView(TextView(c).apply {
            text = if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else code
            setTextColor(TEXT); textSize = 42f; typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.12f; gravity = Gravity.CENTER
        })
    }

    fun spacer(c: Context): View = View(c).apply {
        layoutParams = LinearLayout.LayoutParams(1, 0, 1f)
    }

    /** Бубо легенько «дихає» */
    fun breathe(v: View) {
        listOf(View.SCALE_X, View.SCALE_Y).forEach { prop ->
            ObjectAnimator.ofFloat(v, prop, 1f, 1.05f).apply {
                duration = 1600
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                interpolator = AccelerateDecelerateInterpolator()
                start()
            }
        }
    }

    /** Елементи екрана з'являються по черзі */
    fun animateIn(col: LinearLayout) {
        for (i in 0 until col.childCount) {
            val v = col.getChildAt(i)
            v.alpha = 0f
            v.translationY = dp(col.context, 16).toFloat()
            v.animate().alpha(1f).translationY(0f).setStartDelay(i * 45L).setDuration(320)
                .setInterpolator(DecelerateInterpolator()).start()
        }
    }

    /** Ряд вкладок, як на сайті */
    fun tabs(c: Context, names: List<String>, selected: Int, onPick: (Int) -> Unit): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL
            background = round(TRACK, dp(c, 12).toFloat())
            setPadding(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4))
            layoutParams = lp(c, 16)
            names.forEachIndexed { i, n ->
                addView(TextView(c).apply {
                    text = n; textSize = 14f; gravity = Gravity.CENTER
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(if (i == selected) TEXT else MUTED)
                    if (i == selected) { background = round(CARD, dp(c, 9).toFloat()); elevation = dp(c, 1).toFloat() }
                    setPadding(dp(c, 4), dp(c, 11), dp(c, 4), dp(c, 11))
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
                    text = name; setTextColor(TEXT); textSize = 16f
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                addView(TextView(c).apply {
                    text = value; textSize = 15f; typeface = Typeface.DEFAULT_BOLD
                    setTextColor(if (warn) RED else MUTED)
                })
            })
            if (progress != null) {
                val track = FrameLayout(c).apply {
                    background = round(TRACK, dp(c, 4).toFloat())
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 8)).apply { topMargin = dp(c, 6) }
                }
                val bar = View(c).apply {
                    background = if (warn) round(RED, dp(c, 4).toFloat()) else GradientDrawable(
                        GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF4C7BD9.toInt(), AMBER)
                    ).apply { cornerRadius = dp(c, 4).toFloat() }
                    layoutParams = FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT)
                }
                track.addView(bar)
                track.post {
                    val w = (track.width * progress.coerceIn(0f, 1f)).toInt()
                    ValueAnimator.ofInt(0, w).apply {
                        duration = 600
                        addUpdateListener { a -> bar.layoutParams = bar.layoutParams.apply { width = a.animatedValue as Int }; bar.requestLayout() }
                        start()
                    }
                }
                addView(track)
            }
        }

    fun sectionTitle(c: Context, s: String): TextView = TextView(c).apply {
        text = s; setTextColor(MUTED); textSize = 13f; typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.08f
        layoutParams = lp(c, 18)
    }
}
