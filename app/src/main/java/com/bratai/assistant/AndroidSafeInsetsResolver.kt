package com.bratai.assistant

import android.os.Build
import android.view.View
import android.view.WindowInsets
import com.bratai.assistant.graphics.core.InsetsPx

/**
 * Reads system-bar and display-cutout safe areas without coupling graphics Core to Android.
 * Returned values are physical pixels, matching ViewportSize and OrbViewportLayoutResolver.
 */
internal object AndroidSafeInsetsResolver {
    fun resolve(view: View): InsetsPx {
        val insets = view.rootWindowInsets ?: return InsetsPx()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val types = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            val safe = insets.getInsets(types)
            return InsetsPx(safe.left, safe.top, safe.right, safe.bottom)
        }

        var left = insets.systemWindowInsetLeft
        var top = insets.systemWindowInsetTop
        var right = insets.systemWindowInsetRight
        var bottom = insets.systemWindowInsetBottom
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val cutout = insets.displayCutout
            if (cutout != null) {
                left = maxOf(left, cutout.safeInsetLeft)
                top = maxOf(top, cutout.safeInsetTop)
                right = maxOf(right, cutout.safeInsetRight)
                bottom = maxOf(bottom, cutout.safeInsetBottom)
            }
        }
        return InsetsPx(left, top, right, bottom)
    }
}
