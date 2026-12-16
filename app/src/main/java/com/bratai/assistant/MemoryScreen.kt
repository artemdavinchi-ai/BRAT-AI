package com.bratai.assistant

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Экран «Что БРАТ знает»: просмотр фактов долгосрочной памяти,
// правка значения, удаление факта и история изменений выбранного факта.
// Стиль как в MainActivity: тёмный фон, платформенные виджеты, без Material.
class MemoryScreen : Activity() {

    private lateinit var memory: LongTermMemory
    private lateinit var listLayout: LinearLayout
    private lateinit var historyButton: Button

    // Факт, выбранный тапом по строке — для кнопки «Показать историю»
    private var selectedKey: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        memory = LongTermMemory(SharedPreferencesFactStorage(this))

        window.statusBarColor = Color.rgb(15, 15, 15)
        window.navigationBarColor = Color.rgb(15, 15, 15)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 28, 28, 28)
            setBackgroundColor(Color.rgb(15, 15, 15))
        }

        val title = TextView(this).apply {
            text = "Что БРАТ знает"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 10, 0, 20)
        }

        listLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val scroll = ScrollView(this).apply {
            addView(listLayout)
        }

        historyButton = Button(this).apply {
            text = "📜 Показать историю"
            textSize = 15f
            isEnabled = false
            setOnClickListener {
                selectedKey?.let { key -> showHistory(key) }
            }
        }

        root.addView(title)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )
        root.addView(historyButton)

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        // Перечитываем память: факты могли измениться в MainActivity.
        selectedKey = null
        historyButton.isEnabled = false
        rebuildList()
    }

    private fun rebuildList() {

        listLayout.removeAllViews()

        val facts = memory.getAll()

        if (facts.isEmpty()) {

            listLayout.addView(
                TextView(this).apply {
                    text = "Пока ничего не запомнил"
                    textSize = 18f
                    setTextColor(Color.LTGRAY)
                    gravity = Gravity.CENTER
                    setPadding(0, 60, 0, 60)
                }
            )

            return
        }

        facts.forEach { fact ->
            listLayout.addView(buildRow(fact))
            listLayout.addView(
                TextView(this).apply {
                    setBackgroundColor(Color.rgb(40, 40, 40))
                    height = 1
                }
            )
        }
    }

    private fun buildRow(fact: MemoryFact): LinearLayout {

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 20, 16, 20)
            setBackgroundColor(Color.rgb(24, 24, 24))
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val labelView = TextView(this).apply {
            text = fact.label
            textSize = 16f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        }

        val valueView = TextView(this).apply {
            text = fact.value
            textSize = 15f
            setTextColor(Color.rgb(220, 220, 220))
        }

        val metaView = TextView(this).apply {
            text = formatDate(fact.updatedAt) + " · " + shorten(fact.source)
            textSize = 12f
            setTextColor(Color.GRAY)
            setPadding(0, 6, 0, 0)
        }

        texts.addView(labelView)
        texts.addView(valueView)
        texts.addView(metaView)

        // Тап по тексту выбирает факт для истории.
        texts.setOnClickListener {
            selectedKey = fact.key
            historyButton.isEnabled = true
            highlightSelected()
        }

        val editButton = Button(this).apply {
            text = "✏"
            textSize = 14f
            setOnClickListener { showEditDialog(fact) }
        }

        val deleteButton = Button(this).apply {
            text = "🗑"
            textSize = 14f
            setOnClickListener { showDeleteDialog(fact) }
        }

        top.addView(texts)
        top.addView(editButton)
        top.addView(deleteButton)

        row.addView(top)
        row.tag = fact.key

        return row
    }

    private fun highlightSelected() {

        for (index in 0 until listLayout.childCount) {

            val child = listLayout.getChildAt(index)

            if (child is LinearLayout) {
                child.setBackgroundColor(
                    if (child.tag == selectedKey) {
                        Color.rgb(40, 55, 40)
                    } else {
                        Color.rgb(24, 24, 24)
                    }
                )
            }
        }
    }

    private fun showEditDialog(fact: MemoryFact) {

        val input = EditText(this).apply {
            setText(fact.value)
            setSelection(fact.value.length)
        }

        AlertDialog.Builder(this)
            .setTitle(fact.label)
            .setView(input)
            .setPositiveButton("Сохранить") { _, _ ->

                val newValue = input.text.toString().trim()

                if (newValue.isNotEmpty()) {

                    // remember пишет запись в журнал — остаётся след правки.
                    memory.remember(
                        key = fact.key,
                        label = fact.label,
                        value = newValue,
                        source = "правка пользователем",
                        confidence = 1f
                    )

                    rebuildList()
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showDeleteDialog(fact: MemoryFact) {

        AlertDialog.Builder(this)
            .setTitle("Удалить?")
            .setMessage("${fact.label}: ${fact.value}")
            .setPositiveButton("Удалить") { _, _ ->

                memory.forget(fact.key)

                if (selectedKey == fact.key) {
                    selectedKey = null
                    historyButton.isEnabled = false
                }

                rebuildList()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showHistory(key: String) {

        val history = memory.factHistory(key)
        val fact = memory.get(key)

        val text = if (history.isEmpty()) {
            "Значение этого факта не менялось."
        } else {
            history.joinToString("\n\n") { change ->
                formatDate(change.at) + "\n" +
                    "«" + change.oldValue + "» → «" + change.newValue + "»\n" +
                    "источник: " + shorten(change.source)
            }
        }

        AlertDialog.Builder(this)
            .setTitle("История: ${fact?.label ?: key}")
            .setMessage(text)
            .setPositiveButton("Закрыть", null)
            .show()
    }

    private fun formatDate(timestamp: Long): String {
        return SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
            .format(Date(timestamp))
    }

    private fun shorten(text: String): String {
        return if (text.length > 60) {
            text.take(60) + "…"
        } else if (text.isEmpty()) {
            "источник не записан"
        } else {
            text
        }
    }
}
