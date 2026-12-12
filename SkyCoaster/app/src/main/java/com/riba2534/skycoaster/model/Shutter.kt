package com.riba2534.skycoaster.model

import kotlin.math.roundToInt

/** Observe the post-step state. An edge updates the shutter without retiming the speedometer. */
internal class Shutter {
    private var ring=-1
    private var open=false
    private var feedback=""

    fun changed(ride: Ride): Boolean {
        if(!ride.challenge) return false
        val ready=ride.canCapture
        if(ring==ride.next && open==ready && feedback==ride.feedback) return false
        ring=ride.next
        open=ready
        feedback=ride.feedback
        return true
    }

    fun label(ride: Ride)=when {
        !ride.challenge -> ""
        ride.canCapture -> "现在拍摄"
        ride.feedback.isNotEmpty() -> ride.feedback
        ride.gap<70 -> "距环 ${ride.gap.roundToInt()} m"
        else -> "等待星环"
    }
}
