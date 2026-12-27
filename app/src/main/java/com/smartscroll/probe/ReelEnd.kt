package com.smartscroll.probe

class ReelEnd {
    private var duration = 0L
    private var position = 0L
    private var time = 0L
    private var advanced = false
    private var soughtEnd = false
    private var pending = false
    private var consumed = false

    fun reset() {
        duration = 0
        advanced = false
        soughtEnd = false
        pending = false
        consumed = false
    }

    fun sample(now: Long, length: Long, current: Long): Boolean {
        if (length < 3000 || current !in 0..length) {
            reset()
            return false
        }
        if (length != duration) reset()
        val elapsed = now - time
        val delta = current - position
        // 진행 속도와 끝에서 처음으로 넘어간 거리의 일치 여부 확인
        val continuous = duration == length && elapsed in 100..950
        val forward = continuous && delta in 1..(elapsed + 250)
        // 끝으로 직접 이동하면 버퍼링 후 0 부근에서 재개되므로 경과 시간과 위치가 다를 수 있음
        val expectedLoop = advanced && length + delta in (elapsed - 220).coerceAtLeast(1)..(elapsed + 220)
        val wrapped = continuous && position >= length * .90 && current <= length * .10 &&
            (expectedLoop || (soughtEnd && current <= elapsed + 220))
        val trigger = !consumed && pending && forward && current <= length * .30
        pending = wrapped
        soughtEnd = continuous && delta > elapsed + 250 && length - current <= 900
        advanced = forward
        duration = length
        position = current
        time = now
        if (trigger) consumed = true
        return trigger
    }
}
