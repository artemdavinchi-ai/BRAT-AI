package com.bratai.assistant

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Programmatic Glass Edition UI.
 *
 * Optional background image:
 * app/src/main/res/drawable-nodpi/glebasos_background.jpg
 *
 * The image is resolved dynamically so the app still builds before the
 * portrait is added to the repository.
 */
internal class GlassUi(private val activity: Activity) {

    lateinit var status: TextView
        private set

    lateinit var result: TextView
        private set

    private val white = Color.rgb(245, 248, 255)
    private val muted = Color.rgb(177, 188, 207)
    private val accent = Color.rgb(119, 190, 255)

    fun create(onMicClick: () -> Unit): View {
        val root = FrameLayout(activity).apply {
            setBackgroundColor(Color.rgb(8, 12, 20))
        }

        addOptionalBackground(root)

        val shade = View(activity).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.argb(150, 5, 9, 17),
                    Color.argb(185, 7, 12, 22),
                    Color.argb(225, 5, 9, 17)
                )
            )
        }
        root.addView(shade, FrameLayout.LayoutParams(-1, -1))

        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(26), dp(18), dp(26), dp(34))
        }
        root.addView(
            content,
            FrameLayout.LayoutParams(-1, -1)
        )

        val topBar = FrameLayout(activity)
        val menu = glassTextButton("☰", 25f).apply {
            contentDescription = "Открыть меню"
            setOnClickListener { toggleDrawer(root) }
        }
        topBar.addView(
            menu,
            FrameLayout.LayoutParams(dp(54), dp(50), Gravity.START or Gravity.CENTER_VERTICAL)
        )

        val brand = TextView(activity).apply {
            text = "БРАТ AI"
            textSize = 17f
            letterSpacing = 0.18f
            setTextColor(white)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        topBar.addView(
            brand,
            FrameLayout.LayoutParams(-1, dp(50))
        )
        content.addView(topBar, LinearLayout.LayoutParams(-1, dp(58)))

        val spacer = View(activity)
        content.addView(spacer, LinearLayout.LayoutParams(1, 0, 1f))

        val orb = TextView(activity).apply {
            text = "Б"
            textSize = 54f
            gravity = Gravity.CENTER
            setTextColor(white)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            background = glassBackground(100, 1.4f)
            elevation = dp(12).toFloat()
        }
        content.addView(orb, LinearLayout.LayoutParams(dp(116), dp(116)))

        val title = TextView(activity).apply {
            text = "Я рядом."
            textSize = 29f
            setTextColor(white)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(4))
        }
        content.addView(title, LinearLayout.LayoutParams(-1, -2))

        status = TextView(activity).apply {
            text = "Готов к работе"
            textSize = 15f
            setTextColor(accent)
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(8), dp(8), dp(18))
        }
        content.addView(status, LinearLayout.LayoutParams(-1, -2))

        result = TextView(activity).apply {
            text = "Слушаю твои команды"
            textSize = 16f
            setTextColor(muted)
            gravity = Gravity.CENTER
            background = glassBackground(24, 1f)
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        content.addView(result, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(30)
        })

        val mic = glassTextButton("🎙  ГОВОРИТЬ", 17f).apply {
            setTextColor(white)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setOnClickListener { onMicClick() }
        }
        content.addView(mic, LinearLayout.LayoutParams(-1, dp(62)))

        val footer = TextView(activity).apply {
            text = "PERSONAL ASSISTANT  •  GLASS EDITION"
            textSize = 9f
            letterSpacing = 0.16f
            setTextColor(Color.argb(125, 190, 205, 225))
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
        }
        content.addView(footer, LinearLayout.LayoutParams(-1, -2))

        val bottomSpacer = View(activity)
        content.addView(bottomSpacer, LinearLayout.LayoutParams(1, 0, 0.65f))

        return root
    }

    private fun addOptionalBackground(root: FrameLayout) {
        val imageId = activity.resources.getIdentifier(
            "glebasos_background",
            "drawable",
            activity.packageName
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
            root.removeView(existing)
            return
        }

        val scrim = FrameLayout(activity).apply {
            tag = "brat_drawer_scrim"
            setBackgroundColor(Color.argb(155, 0, 0, 0))
            setOnClickListener { root.removeView(this) }
        }

        val panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(52), dp(18), dp(24))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.rgb(23, 33, 49), Color.rgb(13, 20, 32))
            ).apply {
                setCornerRadii(floatArrayOf(0f, 0f, dp(26).toFloat(), dp(26).toFloat(),
                    dp(26).toFloat(), dp(26).toFloat(), 0f, 0f))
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
            setPadding(0, dp(6), 0, dp(34))
        }
        panel.addView(subtitle)

        addDrawerItem(panel, "О приложении") {
            AlertDialog.Builder(activity)
                .setTitle("БРАТ AI")
                .setMessage("Персональный голосовой помощник.\n\nGlass Edition — обновлённый интерфейс проекта.")
                .setPositiveButton("Закрыть", null)
                .show()
            root.removeView(scrim)
        }
        addDrawerItem(panel, "Разработчики") {
            AlertDialog.Builder(activity)
                .setTitle("Разработчики")
                .setMessage("Артём — идея, архитектура и разработка.\nГлеб — участник команды и источник легендарных системных требований.")
                .setPositiveButton("Закрыть", null)
                .show()
            root.removeView(scrim)
        }

        scrim.addView(
            panel,
            FrameLayout.LayoutParams(dp(304), -1, Gravity.START)
        )
        root.addView(scrim, FrameLayout.LayoutParams(-1, -1))
        panel.translationX = -dp(304).toFloat()
        panel.animate().translationX(0f).setDuration(220).start()
    }

    private fun addDrawerItem(
        panel: LinearLayout,
        label: String,
        action: () -> Unit
    ) {
        val item = TextView(activity).apply {
            text = label
            textSize = 16f
            setTextColor(white)
            gravity = Gravity.CENTER_VERTICAL
            background = glassBackground(16, 0.8f)
            setPadding(dp(16), 0, dp(16), 0)
            setOnClickListener { action() }
        }
        panel.addView(item, LinearLayout.LayoutParams(-1, dp(56)).apply {
            bottomMargin = dp(12)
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
