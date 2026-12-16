package com.bratai.assistant.ui

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.AttributeSet
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.bratai.assistant.R
import com.bratai.assistant.ui.components.AccentButton
import com.bratai.assistant.ui.components.QuickTile
import com.bratai.assistant.ui.components.SettingsCard
import com.bratai.assistant.ui.components.StatusOrb
import com.bratai.assistant.ui.components.StatusPill
import com.bratai.assistant.ui.theme.Dimens
import com.bratai.assistant.ui.theme.Theme

// Главный экран: фон с радиальными акцентами, шапка, пилюля статуса,
// сфера, подсказка, четыре ярлыка, карточка настроек, строка приватности.
// Логика остаётся в MainActivity — здесь только вид и события.
class MainScreen(
    private val activity: Activity,
    private val callbacks: Callbacks
) {

    interface Callbacks {
        fun onMicTap()
        fun onMemory()
        fun onJournal()
        fun onEvents()
        fun onOffline()
        fun onSettings()
        fun onWakeToggle(on: Boolean)
        fun onWakeRowTap()
        fun onRecognitionSelected(modeOrdinal: Int)
        fun onModelAction()
        fun onNotThis()
    }

    val statusLine: TextView
    val hintView: TextView
    val notThisButton: AccentButton

    private val pill = StatusPill(activity)
    private val orb = StatusOrb(activity)

    private val memoryTile = QuickTile(activity, R.drawable.ic_memory, "Память") {
        callbacks.onMemory()
    }

    private val journalTile = QuickTile(activity, R.drawable.ic_journal, "Журнал") {
        callbacks.onJournal()
    }

    private val eventsTile = QuickTile(activity, R.drawable.ic_bell, "События") {
        callbacks.onEvents()
    }

    private val offlineTile = QuickTile(activity, R.drawable.ic_shield, "Офлайн") {
        callbacks.onOffline()
    }

    private val settingsCard = SettingsCard(activity)

    val root: View

    init {

        val density = activity.resources.displayMetrics.density

        fun dp(value: Float): Int = (value * density).toInt()

        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(Dimens.SIDE), dp(10f), dp(Dimens.SIDE), dp(16f))
        }

        // Шапка.
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val logo = TextView(activity).apply {
            text = "Б"
            textSize = 14f
            setTextColor(Theme.TEXT_ON_ACCENT)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER

            val shape = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(Dimens.LOGO_RADIUS).toFloat()
                setColor(Theme.ACCENT)
            }

            background = shape
        }

        header.addView(logo, LinearLayout.LayoutParams(dp(Dimens.LOGO_SIZE), dp(Dimens.LOGO_SIZE)))

        val titleText = TextView(activity).apply {
            text = "БРАТ AI"
            textSize = 16f
            setTextColor(Theme.TEXT)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(10f), 0, 0, 0)
        }

        header.addView(
            titleText,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )

        header.addView(
            View(activity),
            LinearLayout.LayoutParams(0, 1, 1f)
        )

        val settingsButton = ImageView(activity).apply {
            setImageResource(R.drawable.ic_settings)
            setColorFilter(Theme.TEXT_SECONDARY)
            scaleType = ImageView.ScaleType.CENTER

            val shape = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(Dimens.ICON_BUTTON_RADIUS).toFloat()
                setColor(Theme.white(18))
                setStroke(dp(1f), Theme.white(30))
            }

            background = shape
            isClickable = true

            setOnClickListener { callbacks.onSettings() }
        }

        header.addView(
            settingsButton,
            LinearLayout.LayoutParams(dp(Dimens.SETTINGS_BUTTON), dp(Dimens.SETTINGS_BUTTON))
        )

        content.addView(header)

        // Пилюля по центру.
        val pillWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(16f), 0, 0)
        }

        pillWrap.addView(pill)

        content.addView(pillWrap)

        // Сфера.
        orb.setOnClickListener { callbacks.onMicTap() }

        content.addView(
            orb,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(Dimens.ORB_SIZE_DP)
            ).apply { topMargin = dp(6f) }
        )

        // Подсказка.
        statusLine = pill.getChildAt(1) as TextView

        hintView = TextView(activity).apply {
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Theme.TEXT_SECONDARY)
            setPadding(0, dp(6f), 0, 0)
            setHintIdle()
        }

        content.addView(
            hintView,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        )

        // Кнопка «Не то» — живёт под подсказкой, видна после ответа.
        notThisButton = AccentButton(activity, "Не то").apply {
            visibility = View.GONE
            onTap = { callbacks.onNotThis() }
        }

        val notThisWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8f), 0, 0)
        }

        notThisWrap.addView(notThisButton)

        content.addView(notThisWrap)

        // Ярлыки: 4 колонки, зазор 10dp.
        val tiles = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(Dimens.GAP), 0, 0)
        }

        listOf(memoryTile, journalTile, eventsTile, offlineTile).forEachIndexed { index, tile ->

            if (index > 0) {
                tiles.addView(View(activity), LinearLayout.LayoutParams(dp(Dimens.TILE_GAP), 1))
            }

            tiles.addView(
                tile,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
        }

        content.addView(tiles)

        // Карточка настроек.
        val cardWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(Dimens.GAP), 0, 0)
        }

        cardWrap.addView(settingsCard)

        content.addView(cardWrap)

        // Нижняя строка.
        val privacy = TextView(activity).apply {
            text = "Всё хранится на телефоне. Наружу — ничего."
            textSize = 11.5f
            gravity = Gravity.CENTER
            setTextColor(Theme.TEXT_MUTED)
            setPadding(0, dp(14f), 0, 0)
        }

        content.addView(privacy)

        // Провайдер сегмента и тумблера.
        settingsCard.listenRow.toggle.onToggle = { on ->
            callbacks.onWakeToggle(on)
        }

        settingsCard.listenRow.setOnClickListener { callbacks.onWakeRowTap() }

        settingsCard.segment.onSelected = { index ->
            callbacks.onRecognitionSelected(index)
        }

        settingsCard.modelButton.onTap = { callbacks.onModelAction() }

        // Прокрутка + фон с радиальными акцентами.
        val scroll = ScrollView(activity).apply {
            addView(content)
            isFillViewport = true
        }

        val background = RadialBackgroundView(activity)

        background.addView(
            scroll,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )

        root = background
    }

    // Обновления вида.

    fun setPill(state: PillState, wakeMode: com.bratai.assistant.wake.WakeMode) {
        pill.render(state, wakeMode)
    }

    fun setPillText(text: String) {
        pill.setText(text)
    }

    fun setOrb(state: OrbState) {
        orb.setState(state)
    }

    fun setHintIdle() {
        hintView.text = buildIdleHint()
    }

    fun setHintLive(recognized: String) {
        hintView.text = HintFormatter.liveText(recognized)
    }

    fun setCounters(facts: Int, phrases: Int, events: Int) {

        memoryTile.setSubtitle(TileFormatter.facts(facts))
        journalTile.setSubtitle(TileFormatter.phrases(phrases))
        eventsTile.setSubtitle(TileFormatter.events(events))
    }

    fun setOfflineTile(modelReady: Boolean) {
        offlineTile.setSubtitle(TileFormatter.offline(modelReady))
    }

    fun setWakeRow(on: Boolean, subtitle: String) {
        settingsCard.listenRow.setSubtitle(subtitle)
        settingsCard.listenRow.toggle.setChecked(on, true)
    }

    fun setRecognitionSegment(modeOrdinal: Int) {
        settingsCard.segment.select(modeOrdinal, notify = false)
    }

    fun setModelRow(subtitle: String, buttonLabel: String) {
        settingsCard.modelSubtitle.text = subtitle
        settingsCard.modelButton.setLabel(buttonLabel)
    }

    fun setNetworkLabel(text: String) {
        settingsCard.setNetworkLabel(text)
    }

    fun onResumeAnimations() {
        orb.resumeAnimations()
    }

    fun onPauseAnimations() {
        orb.pauseAnimations()
    }

    private fun buildIdleHint(): CharSequence {

        val builder = SpannableStringBuilder()

        builder.append(HintFormatter.IDLE_FIRST)

        val start = builder.length

        builder.append(HintFormatter.IDLE_BOLD)

        builder.setSpan(
            ForegroundColorSpan(Theme.TEXT),
            start,
            builder.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )

        builder.setSpan(
            StyleSpan(Typeface.BOLD),
            start,
            builder.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )

        builder.append("\n")
        builder.append(HintFormatter.IDLE_SECOND)

        return builder
    }

    // Фон: два радиальных акцента, рисуются один раз в Bitmap.
    private class RadialBackgroundView(context: Context) : FrameLayout(context) {

        private var cached: Bitmap? = null

        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

        override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
            super.onSizeChanged(width, height, oldWidth, oldHeight)
            rebuild(width, height)
        }

        private fun rebuild(width: Int, height: Int) {

            cached?.recycle()

            val bitmap = Bitmap.createBitmap(
                width.coerceAtLeast(1),
                height.coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )

            val canvas = Canvas(bitmap)

            canvas.drawColor(Theme.BG)

            val warmRadius = width * 0.9f

            val warm = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    width * 0.5f, -height * 0.1f, warmRadius,
                    intArrayOf(0x29C8A06A, 0x00C8A06A),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
            }

            canvas.drawCircle(width * 0.5f, -height * 0.1f, warmRadius, warm)

            val coolRadius = width * 0.75f

            val cool = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    width * 0.8f, height * 1.1f, coolRadius,
                    intArrayOf(0x1A5A8CC8, 0x005A8CC8),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
            }

            canvas.drawCircle(width * 0.8f, height * 1.1f, coolRadius, cool)

            cached = bitmap
        }

        init {
            // Фон рисуется вручную — включаем onDraw.
            setWillNotDraw(false)
        }

        override fun onDraw(canvas: Canvas) {

            cached?.let { bitmap ->
                canvas.drawBitmap(bitmap, 0f, 0f, paint)
            } ?: canvas.drawColor(Theme.BG)
        }
    }
}
