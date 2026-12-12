package com.bratai.assistant

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.bratai.assistant.graphics.core.AssistantVisualState
import com.bratai.assistant.graphics.render.LivingOrbGlView

/**
 * Isolated optical-volume workbench. It does not replace the production orb.
 * State controls exercise the renderer's runtime-to-visual boundary.
 */
class LivingOrbPreviewActivity : Activity() {
    private lateinit var orbView: LivingOrbGlView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(3, 6, 15)
        window.navigationBarColor = Color.rgb(3, 6, 15)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(3, 6, 15))
            setPadding(dp(18), dp(12), dp(18), dp(16))
        }

        val heading = TextView(this).apply {
            text = "BRAT  /  LIVING ORB"
            setTextColor(Color.rgb(210, 235, 248))
            textSize = 17f
            letterSpacing = 0.16f
            gravity = Gravity.CENTER
        }
        root.addView(heading, LinearLayout.LayoutParams(-1, dp(42)))

        val subtitle = TextView(this).apply {
            text = "P1  •  OPTICAL VOLUME  •  GLES 2.0"
            setTextColor(Color.rgb(91, 157, 181))
            textSize = 10f
            letterSpacing = 0.13f
            gravity = Gravity.CENTER
        }
        root.addView(subtitle, LinearLayout.LayoutParams(-1, dp(26)))

        orbView = LivingOrbGlView(this)
        root.addView(orbView, LinearLayout.LayoutParams(-1, 0, 1f))

        val note = TextView(this).apply {
            text = "HOLLOW BODY  /  LIQUID MEMBRANES  /  CONTINUOUS MOTION"
            setTextColor(Color.rgb(104, 139, 158))
            textSize = 9f
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(14))
        }
        root.addView(note, LinearLayout.LayoutParams(-1, -2))

        val states = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val controls = listOf(
            "IDLE" to AssistantVisualState.IDLE,
            "LISTEN" to AssistantVisualState.LISTENING,
            "THINK" to AssistantVisualState.PROCESSING,
            "SPEAK" to AssistantVisualState.SPEAKING,
            "ERROR" to AssistantVisualState.ERROR
        )
        controls.forEach { (label, state) ->
            val button = Button(this).apply {
                text = label
                textSize = 9f
                isAllCaps = false
                setTextColor(Color.rgb(207, 231, 244))
                setBackgroundColor(Color.rgb(15, 31, 47))
                setOnClickListener { orbView.setVisualState(state) }
            }
            states.addView(button, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            })
        }
        root.addView(states, LinearLayout.LayoutParams(-1, dp(52)))
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (::orbView.isInitialized) orbView.onResume()
    }

    override fun onPause() {
        if (::orbView.isInitialized) orbView.onPause()
        super.onPause()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
