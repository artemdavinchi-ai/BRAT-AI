package com.bratai.assistant

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Экран журнала понимания: что услышал, что понял, что выполнил,
// что поправил пользователь. Никакой отправки наружу.
class UnderstandingLogScreen : Activity() {

    private lateinit var log: UnderstandingLog
    private lateinit var listLayout: LinearLayout
    private lateinit var filterButton: Button

    private var onlyCorrections = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        log = UnderstandingLog(SharedPreferencesLogStorage(this))

        window.statusBarColor = Color.rgb(15, 15, 15)
        window.navigationBarColor = Color.rgb(15, 15, 15)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 28, 28, 28)
            setBackgroundColor(Color.rgb(15, 15, 15))
        }

        val title = TextView(this).apply {
            text = "Журнал понимания"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 10, 0, 16)
        }

        filterButton = Button(this).apply {
            text = "Только с поправками"
            textSize = 15f
            setOnClickListener {
                onlyCorrections = !onlyCorrections
                text = if (onlyCorrections) "Все записи" else "Только с поправками"
                rebuildList()
            }
        }

        val copyButton = Button(this).apply {
            text = "Копировать всё"
            textSize = 15f
            setOnClickListener { copyEverything() }
        }

        listLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val scroll = ScrollView(this).apply {
            addView(listLayout)
        }

        root.addView(title)
        root.addView(filterButton)
        root.addView(copyButton)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        // Журнал мог пополниться, пока экран был закрыт.
        log = UnderstandingLog(SharedPreferencesLogStorage(this))
        rebuildList()
    }

    private fun rebuildList() {

        listLayout.removeAllViews()

        val entries = if (onlyCorrections) {
            log.withCorrections()
        } else {
            log.all()
        }

        if (entries.isEmpty()) {

            listLayout.addView(
                TextView(this).apply {
                    text = "Журнал пуст"
                    textSize = 18f
                    setTextColor(Color.LTGRAY)
                    gravity = Gravity.CENTER
                    setPadding(0, 60, 0, 60)
                }
            )

            return
        }

        entries.forEach { entry ->

            listLayout.addView(buildRow(entry))

            listLayout.addView(
                TextView(this).apply {
                    setBackgroundColor(Color.rgb(40, 40, 40))
                    height = 1
                }
            )
        }
    }

    private fun buildRow(entry: UnderstandingEntry): LinearLayout {

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 20, 16, 20)
            setBackgroundColor(Color.rgb(24, 24, 24))
        }

        row.addView(
            TextView(this).apply {
                text = entry.phrase
                textSize = 15f
                setTextColor(Color.WHITE)
            }
        )

        row.addView(
            TextView(this).apply {
                text = entry.resolved + " · " + entry.confidence
                textSize = 13f
                setTextColor(Color.rgb(150, 150, 150))
                setPadding(0, 4, 0, 0)
            }
        )

        val details = buildString {
            append("выполнил: ")
            append(entry.executed ?: "ничего")
            if (entry.correction != null) {
                append("\nпоправка: ")
                append(entry.correction)
            }
            append("\n")
            append(SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(entry.timestamp)))
        }

        row.addView(
            TextView(this).apply {
                text = details
                textSize = 12f
                setTextColor(Color.GRAY)
                setPadding(0, 4, 0, 0)
            }
        )

        return row
    }

    private fun copyEverything() {

        val text = log.all().joinToString("\n") { entry ->
            listOfNotNull(
                SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(entry.timestamp)),
                entry.phrase,
                entry.resolved + " (" + entry.confidence + ")",
                entry.executed?.let { "executed=" + it },
                entry.correction?.let { "correction=" + it }
            ).joinToString(" | ")
        }

        val clipboard =
            getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

        clipboard.setPrimaryClip(
            ClipData.newPlainText("BRAT журнал", text)
        )

        Toast.makeText(this, "Скопировано", Toast.LENGTH_SHORT).show()
    }
}
