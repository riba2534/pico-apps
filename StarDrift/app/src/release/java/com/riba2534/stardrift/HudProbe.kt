package com.riba2534.stardrift

import android.content.Intent

/** Compile out all instrumentation and alternate layouts in the shipping build. */
@Suppress("UNUSED_PARAMETER")
internal object HudProbe {
    const val ENABLED = false
    const val original = false
    fun launch(intent: Intent) = Unit
    fun begin() = Unit
    fun hit(bit: Int) = Unit
    fun record(index: Int) = Unit
    fun appendTo(out: StringBuilder, count: Int) = Unit
    fun text(h: HudState) = h
}
