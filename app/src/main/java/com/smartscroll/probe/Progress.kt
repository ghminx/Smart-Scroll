package com.smartscroll.probe

// 클래스명이 없는 노드도 범위 정보가 있으면 진행률 관측 대상으로 유지
internal fun isProgressNode(className: CharSequence?, hasRange: Boolean): Boolean =
    hasRange || className?.endsWith("SeekBar") == true || className?.endsWith("ProgressBar") == true

fun fraction(value: Double, min: Double, max: Double): Double? =
    if (min.isFinite() && max.isFinite() && max > min && value in min..max)
        (value - min) / (max - min) else null

class Progress {
    private var last: Double? = null
    private var pending = false
    private var id: String? = null
    private var timestamp = 0L

    fun sample(now: Long, value: Double?, mediaId: String?, playing: Boolean?, interaction: Boolean): String {
        val previous = last
        val changed = id != null && mediaId != null && id != mediaId
        val same = id != null && id == mediaId
        val result = when {
            changed -> "id_changed"
            interaction -> "interaction_possible"
            playing == false -> "not_playing"
            value == null -> "missing"
            previous == null -> "initial"
            now - timestamp !in 0..2500 -> "gap"
            pending && value > previous && value < 0.3 && same && playing == true -> "repeat_possible"
            pending -> "uncertain"
            previous >= 0.9 && value <= 0.1 -> "reset_candidate"
            value < previous -> "backward"
            else -> "advance"
        }
        pending = result == "reset_candidate" && same && playing == true
        last = value.takeUnless { interaction || playing == false }
        id = mediaId
        timestamp = now
        return result
    }
}
