package com.riba2534.abyssalgarden.garden

enum class ControllerSide {
    LEFT,
    RIGHT,
}

/** Comfortable horizontal turning mode: Snap 30° default prevents VR motion sickness. */
enum class TurnMode(val labelZh: String, val shortLabelZh: String) {
    SNAP_30("分段 30°", "30°转向"),
    SMOOTH("平滑转向", "平滑转"),
    ;

    fun next(): TurnMode = if (this == SNAP_30) SMOOTH else SNAP_30
}

/** 3D swim directional reference: HMD gaze (default) or left-hand aiming pointer. */
enum class SteerMode(val labelZh: String, val shortLabelZh: String) {
    GAZE("视线朝向", "视线游"),
    LEFT_HAND("左手指向", "左手游"),
    ;

    fun next(): SteerMode = if (this == GAZE) LEFT_HAND else GAZE
}

/** Dual-hand underwater bioluminescent dive torch preset. */
enum class TorchMode(val labelZh: String, val shortLabelZh: String) {
    SOFT("微光常亮", "微光"),
    BRIGHT("聚焦强光", "强光"),
    OFF("关闭探灯", "探灯关"),
    ;

    fun next(): TorchMode = when (this) {
        SOFT -> BRIGHT
        BRIGHT -> OFF
        OFF -> SOFT
    }
}
