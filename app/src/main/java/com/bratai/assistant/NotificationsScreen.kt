package com.bratai.assistant

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.bratai.assistant.notifications.NotificationStore
import com.bratai.assistant.ui.theme.Theme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Экран «События»: последние уведомления телефона, только чтение.
class NotificationsScreen : Activity() {

    private lateinit var listLayout: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.rgb(10, 11, 13)
        window.navigationBarColor = Color.rgb(10, 11, 13)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(20))
            setBackgroundColor(Theme.BG)
        }

        root.addView(
            TextView(this).apply {
                text = "События"
                textSize = 24f
                setTextColor(Theme.TEXT)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setPadding(0, dp(6), 0, dp(14))
            }
        )

        listLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }

        val scroll = ScrollView(this).apply {
            addView(listLayout)
            isFillViewport = true
        }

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
        rebuild()
    }

    private fun rebuild() {

        listLayout.removeAllViews()

        val store = NotificationStore(
            SharedPreferencesLogStorage(this, "brat_notifications")
        )

        val items = store.recent(50)

        if (items.isEmpty()) {

            listLayout.addView(
                TextView(this).apply {
                    text = "Уведомлений пока не было"
                    textSize = 17f
                    setTextColor(Theme.TEXT_SECONDARY)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(50), 0, dp(50))
                }
            )

            return
        }

        val format = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())

        items.forEach { item ->

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(12))

                val background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(14).toFloat()
                    setColor(Theme.white(10))
                }

                this.background = background
            }

            row.addView(
                TextView(this).apply {
                    text = item.appName + " · " + format.format(Date(item.timestamp))
                    textSize = 12f
                    setTextColor(Theme.TEXT_MUTED)
                }
            )

            val body = if (item.text.isBlank()) item.title else item.title + " — " + item.text

            row.addView(
                TextView(this).apply {
                    text = body
                    textSize = 14f
                    setTextColor(Theme.TEXT)
                    setPadding(0, dp(3), 0, 0)
                }
            )

            listLayout.addView(row)

            listLayout.addView(
                View(this).apply { setPadding(0, dp(6), 0, 0) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(6))
            )
        }
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }
}
