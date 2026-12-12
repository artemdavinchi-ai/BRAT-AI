package com.bratai.assistant

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Responsive Glass Edition UI.
 *
 * The app content adapts to the actual available window bounds and system-bar
 * insets. It does not assume a particular phone, screen diagonal or HyperOS layout.
 */
internal class GlassUi(private val activity: Activity) {

    lateinit var status: TextView
        private set

    lateinit var result: TextView
        private set

    private val white = Color.rgb(245, 248, 255)
    private val muted = Color.rgb(177, 188, 207)
    private val accent = Color.rgb(119, 190, 255)

    private lateinit var orb: TextView
    private lateinit var mic: TextView
    private lateinit var content: LinearLayout
    private var safeTop = 0
    private var safeBottom = 0
    private var breathing: ObjectAnimator? = null
    private var activePulse: ValueAnimator? = null
    private var drawerWidth = 0

    fun create(onMicClick: () -> Unit): View {
        val root = FrameLayout(activity).apply {
            setBackgroundColor(Color.rgb(8, 12, 20))
            clipChildren = false
            clipToPadding = false
        }

        addOptionalBackground(root)

        val shade = View(activity).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.argb(135, 5, 9, 17),
                    Color.argb(175, 7, 12, 22),
                    Color.argb(225, 5, 9, 17)
                )
            )
        }
        root.addView(shade, FrameLayout.LayoutParams(-1, -1))

        content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(10), dp(20), dp(12))
            clipChildren = false
        }
        root.addView(content, FrameLayout.LayoutParams(-1, -1))

        val topBar = FrameLayout(activity)
        val menu = glassTextButton("☰", 23f).apply {
            contentDescription = "Открыть меню"
            setOnClickListener { toggleDrawer(root) }
        }
        topBar.addView(
            menu,
            FrameLayout.LayoutParams(dp(48), dp(48), Gravity.START or Gravity.CENTER_VERTICAL)
        )

        val brand = TextView(activity).apply {
            text = "БРАТ AI"
            textSize = 17f
            letterSpacing = 0.18f
            setTextColor(white)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        topBar.addView(brand, FrameLayout.LayoutParams(-1, dp(48)))
        content.addView(topBar, LinearLayout.LayoutParams(-1, dp(52)))

        val topSpacer = View(activity)
        content.addView(topSpacer, LinearLayout.LayoutParams(1, 0, 0.55f))

        orb = TextView(activity).apply {
            text = "Б"
            textSize = 54f
            gravity = Gravity.CENTER
            setTextColor(white)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            background = orbBackground(false)
            elevation = dp(12).toFloat()
            contentDescription = "Состояние БРАТА"
        }
        content.addView(orb, LinearLayout.LayoutParams(dp(116), dp(116)))

        val title = TextView(activity).apply {
            text = "Я рядом."
            textSize = 28f
            setTextColor(white)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, dp(2))
        }
        content.addView(title, LinearLayout.LayoutParams(-1, -2))

        status = TextView(activity).apply {
            text = "Готов к работе"
            textSize = 14f
            setTextColor(accent)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), dp(14))
        }
        content.addView(status, LinearLayout.LayoutParams(-1, -2))

        result = TextView(activity).apply {
            text = "Слушаю твои команды"
            textSize = 15f
            setTextColor(muted)
            gravity = Gravity.CENTER
            maxLines = 4
            background = glassBackground(22, 1f)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        content.addView(result, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(20)
        })

        mic = glassTextButton("🎙  ГОВОРИТЬ", 16f).apply {
            setTextColor(white)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setOnClickListener {
                status.text = "Слушаю тебя..."
                onMicClick()
            }
        }
        content.addView(mic, LinearLayout.LayoutParams(-1, dp(58)))

        val footer = TextView(activity).apply {
            text = "PERSONAL ASSISTANT  •  GLASS EDITION"
            textSize = 9f
            letterSpacing = 0.14f
            setTextColor(Color.argb(125, 190, 205, 225))
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, 0)
        }
        content.addView(footer, LinearLayout.LayoutParams(-1, -2))

        val bottomSpacer = View(activity)
        content.addView(bottomSpacer, LinearLayout.LayoutParams(1, 0, 0.45f))

        status.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                updateVisualState(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })

        result.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                result.animate().cancel()
                result.alpha = 0.72f
                result.translationY = dp(4).toFloat()
                result.animate().alpha(1f).translationY(0f).setDuration(180).start()
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })

        // Android 15+ may lay app content edge-to-edge. Keep controls inside the
        // real safe window while allowing the background to extend behind system bars.
        root.setOnApplyWindowInsetsListener { _, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val safe = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                )
                safeTop = safe.top
                safeBottom = safe.bottom
            } else {
                @Suppress("DEPRECATION")
                safeTop = insets.systemWindowInsetTop
                @Suppress("DEPRECATION")
                safeBottom = insets.systemWindowInsetBottom
            }
            content.setPadding(dp(20), dp(10) + safeTop, dp(20), dp(12) + safeBottom)
            insets
        }

        root.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val widthPx = right - left
            val heightPx = bottom - top - safeTop - safeBottom
            if (widthPx > 0 && heightPx > 0) {
                val widthDp = widthPx / activity.resources.displayMetrics.density
                val heightDp = heightPx / activity.resources.displayMetrics.density
                val orbSize = (minOf(widthDp * 0.31f, heightDp * 0.19f))
                    .coerceIn(88f, 136f).toInt()
                val orbParams = orb.layoutParams
                if (orbParams.width != dp(orbSize) || orbParams.height != dp(orbSize)) {
                    orbParams.width = dp(orbSize)
                    orbParams.height = dp(orbSize)
                    orb.layoutParams = orbParams
                    orb.textSize = (orbSize * 0.46f).coerceIn(40f, 62f)
                }
                drawerWidth = dp(minOf(304f, widthDp * 0.86f).toInt())
            }
        }

        startBreathing()
        return root
    }

    private fun updateVisualState(value: String) {
        val state = value.lowercase()
        val listening = state.contains("слушаю")
        val thinking = state.contains("обрабатываю") ||
            state.contains("вспоминаю") || state.contains("думаю")
        val speaking = state.contains("отвечаю")

        breathing?.cancel()
        activePulse?.cancel()
        orb.animate().cancel()
        mic.animate().cancel()

        when {
            listening -> {
                orb.background = orbBackground(true)
                orb.animate().scaleX(1.07f).scaleY(1.07f).setDuration(220).start()
                mic.text = "●  СЛУШАЮ"
                mic.background = glassBackground(22, 1.5f)
                activePulse = ValueAnimator.ofFloat(0.96f, 1.045f).apply {
                    duration = 620
                    repeatMode = ValueAnimator.REVERSE
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = AccelerateDecelerateInterpolator()
                    addUpdateListener {
                        val scale = it.animatedValue as Float
                        orb.scaleX = scale
                        orb.scaleY = scale
                    }
                    start()
                }
            }
            thinking -> {
                orb.background = orbBackground(true)
                orb.animate().rotationBy(18f).setDuration(420).start()
                mic.text = "◌  ДУМАЮ"
            }
            speaking -> {
                orb.background = orbBackground(true)
                orb.animate().scaleX(1.04f).scaleY(1.04f).setDuration(260).start()
                mic.text = "♫  ОТВЕЧАЮ"
            }
            else -> {
                orb.background = orbBackground(false)
                orb.animate().scaleX(1f).scaleY(1f).rotation(0f).setDuration(260).start()
                mic.text = "🎙  ГОВОРИТЬ"
                startBreathing()
            }
        }
    }

    private fun startBreathing() {
        breathing?.cancel()
        breathing = ObjectAnimator.ofFloat(orb, View.ALPHA, 0.88f, 1f).apply {
            duration = 1900
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            start()
        }
    }

    private fun orbBackground(active: Boolean): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (active) intArrayOf(
                Color.argb(125, 90, 170, 255),
                Color.argb(65, 30, 65, 115),
                Color.argb(105, 120, 205, 255)
            ) else intArrayOf(
                Color.argb(85, 125, 175, 235),
                Color.argb(42, 30, 55, 90),
                Color.argb(75, 100, 160, 225)
            )
        ).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(if (active) 2 else 1), Color.argb(
                if (active) 175 else 105, 190, 225, 255
            ))
        }

    private fun addOptionalBackground(root: FrameLayout) {
        val imageId = activity.resources.getIdentifier(
            "glebasos_background", "drawable", activity.packageName
        )
        if (imageId == 0) return

        val image = ImageView(activity).apply {
            setImageResource(imageId)
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0.58f
            contentDescription = "Фоновое изображение"
        }
        root.addView(image, FrameLayout.LayoutParams(-1, -1))
    }

    private fun toggleDrawer(root: FrameLayout) {
        val existing = root.findViewWithTag<View>("brat_drawer_scrim")
        if (existing != null) {
            existing.animate().alpha(0f).setDuration(160).withEndAction {
                root.removeView(existing)
            }.start()
            return
        }

        val width = if (drawerWidth > 0) drawerWidth else dp(280)
        val scrim = FrameLayout(activity).apply {
            tag = "brat_drawer_scrim"
            alpha = 0f
            setBackgroundColor(Color.argb(155, 0, 0, 0))
            setOnClickListener { toggleDrawer(root) }
        }

        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24) + safeTop, dp(18), dp(24) + safeBottom)
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(23, 33, 49), Color.rgb(13, 20, 32))
            ).apply {
                setCornerRadii(floatArrayOf(
                    0f, 0f, dp(26).toFloat(), dp(26).toFloat(),
                    dp(26).toFloat(), dp(26).toFloat(), 0f, 0f
                ))
                setStroke(dp(1), Color.argb(70, 180, 210, 245))
            }
            elevation = dp(18).toFloat()
            setOnClickListener { }
        }

        val heading = TextView(activity).apply {
            text = "БРАТ AI"
            textSize = 25f
            setTextColor(white)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        panel.addView(heading)

        val subtitle = TextView(activity).apply {
            text = "Твой персональный помощник"
            textSize = 13f
            setTextColor(muted)
            setPadding(0, dp(6), 0, dp(30))
        }
        panel.addView(subtitle)

        addDrawerItem(panel, "О приложении") {
            AlertDialog.Builder(activity)
                .setTitle("БРАТ AI")
                .setMessage("Персональный голосовой помощник.\n\nGlass Edition — обновлённый интерфейс проекта.")
                .setPositiveButton("Закрыть", null)
                .show()
            closeDrawer(root)
        }
        addDrawerItem(panel, "Разработчики") {
            AlertDialog.Builder(activity)
                .setTitle("Разработчики")
                .setMessage("Артём — идея, архитектура и разработка.\nГлеб — участник команды и источник легендарных системных требований.")
                .setPositiveButton("Закрыть", null)
                .show()
            closeDrawer(root)
        }

        scrim.addView(panel, FrameLayout.LayoutParams(width, -1, Gravity.START))
        root.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        panel.translationX = -width.toFloat()
        scrim.animate().alpha(1f).setDuration(180).start()
        panel.animate().translationX(0f).setDuration(240)
            .setInterpolator(AccelerateDecelerateInterpolator()).start()
    }

    private fun closeDrawer(root: FrameLayout) {
        val scrim = root.findViewWithTag<View>("brat_drawer_scrim") ?: return
        scrim.animate().alpha(0f).setDuration(160).withEndAction {
            root.removeView(scrim)
        }.start()
    }

    private fun addDrawerItem(panel: LinearLayout, label: String, action: () -> Unit) {
        val item = TextView(activity).apply {
            text = label
            textSize = 16f
            setTextColor(white)
            gravity = Gravity.CENTER_VERTICAL
            background = glassBackground(16, 0.8f)
            setPadding(dp(16), 0, dp(16), 0)
            setOnClickListener { action() }
        }
        panel.addView(item, LinearLayout.LayoutParams(-1, dp(54)).apply {
            bottomMargin = dp(10)
        })
    }

    private fun glassTextButton(label: String, size: Float): TextView =
        TextView(activity).apply {
            text = label
            textSize = size
            gravity = Gravity.CENTER
            setTextColor(white)
            background = glassBackground(22, 1.2f)
            isClickable = true
            isFocusable = true
        }

    private fun glassBackground(radius: Int, strokeWidth: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.argb(48, 190, 215, 245))
            cornerRadius = dp(radius).toFloat()
            setStroke(dp(strokeWidth.toInt().coerceAtLeast(1)),
                Color.argb(95, 205, 225, 255))
        }

    private fun dp(value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()
}
