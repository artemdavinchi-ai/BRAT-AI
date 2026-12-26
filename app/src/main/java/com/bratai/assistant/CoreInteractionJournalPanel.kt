package com.bratai.assistant

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Color
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.app.AlertDialog

/**
 * Separate, on-device window for inspecting causal traces across UI, core,
 * memory, voice controller, Qwen and AudioTrack.
 */
class CoreInteractionJournalPanel(
    private val context: Context,
    private val journal: VoiceDiagnosticJournal
) {
    val view: View = Button(context).apply {
        text = "ОТКРЫТЬ ЖУРНАЛ ВЗАИМОДЕЙСТВИЯ С ЯДРОМ"
        setOnClickListener { showWindow() }
    }

    private fun showWindow() {
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 16, 20, 16)
            setBackgroundColor(Color.rgb(15, 19, 27))
        }
        val summary = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
        }
        val log = TextView(context).apply {
            setTextColor(Color.rgb(220, 226, 235))
            textSize = 10f
            typeface = android.graphics.Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(10, 10, 10, 10)
        }
        fun refresh() {
            val events = journal.snapshot()
            summary.text = "Событий: ${events.size} · Сессия: ${journal.sessionId}\nПоказываются последние события; traceId связывает этапы одного запроса."
            log.text = events.takeLast(1200).joinToString("\n") { e ->
                val trace = e.attributes["traceId"] ?: "—"
                val request = e.attributes["requestId"]?.let { " req=$it" } ?: ""
                "+${e.elapsedMs}ms [${e.level}] ${e.component}/${e.event} trace=$trace$request\n  ${e.message}\n  ${e.attributes.filterKeys { it != "traceId" && it != "requestId" }.entries.joinToString(" · ") { "${it.key}=${it.value}" }}"
            }
        }
        content.addView(summary)
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val refreshButton = Button(context).apply { text = "ОБНОВИТЬ"; setOnClickListener { refresh() } }
        val copyButton = Button(context).apply {
            text = "КОПИРОВАТЬ JSONL"
            setOnClickListener {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("BRAT interaction journal", journal.toJsonLines()))
                Toast.makeText(context, "Журнал скопирован", Toast.LENGTH_SHORT).show()
            }
        }
        actions.addView(refreshButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(copyButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        content.addView(actions)
        val scroll = ScrollView(context).apply {
            addView(log)
            isFillViewport = true
        }
        content.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        refresh()
        AlertDialog.Builder(context)
            .setTitle("Журнал взаимодействия с ядром")
            .setView(content)
            .setPositiveButton("ЗАКРЫТЬ", null)
            .show()
    }
}
