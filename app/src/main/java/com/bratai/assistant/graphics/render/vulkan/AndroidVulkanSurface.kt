package com.bratai.assistant.graphics.render.vulkan

import android.view.Surface
import com.bratai.assistant.graphics.core.RendererSurfaceHandle

/** Android surface borrowed by the Vulkan backend; its owner remains the host Activity. */
class AndroidVulkanSurface(
    internal val surface: Surface,
    override val generation: Long
) : RendererSurfaceHandle {
    init {
        require(generation >= 0L)
    }

    override val isValid: Boolean
        get() = surface.isValid
}
