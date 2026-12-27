package com.smartscroll.probe

class IdleTimer {
    private var started: Long? = null
    private var last: Long? = null
    private var consumed = false

    fun reset() {
        started = null
        last = null
    }

    fun newPage() {
        reset()
        consumed = false
    }

    fun due(now: Long, seconds: Int): Boolean {
        if (seconds <= 0 || consumed) {
            reset()
            return false
        }
        // 화면 상태를 확인하지 못한 긴 구간은 무조작 시간에서 제외
        if (last?.let { now - it !in 0..2000 } == true) reset()
        last = now
        val start = started ?: now.also { started = it }
        if (now - start < seconds * 1000L) return false
        consumed = true
        return true
    }
}
