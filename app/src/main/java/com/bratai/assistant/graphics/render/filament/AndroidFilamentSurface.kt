package com.bratai.assistant.graphics.render.filament

import android.view.Surface
import com.bratai.assistant.graphics.core.RendererSurfaceHandle

/**
 * Android-only wrapper. The graphics core sees only an opaque surface handle.
 * The host remains responsible for the lifetime of the wrapped Surface.
 */
class AndroidFilamentSurface(
    internal val surface: Surface,
    override val generation: Long
) : RendererSurfaceHandle {
    init {
        require(generation >= 0L) { "Surface generation must be non-negative" }
    }

    override val isValid: Boolean
        get() = surface.isValid
}
