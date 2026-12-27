package com.smartscroll.probe

class ReelEnd {
    private var duration = 0L
    private var position = 0L
    private var time = 0L
    private var advanced = false
    private var soughtEnd = false
    private var heldAtEnd = false
    var pending = false
        private set
    private var consumed = false
    private var eventTime = 0L
    private var eventLength = 0L
    private var eventPosition = 0L
    private var advancingEnd = false
    private var restartAt: Long? = null

    // 화면 조회 사이에 끝으로 이동한 경우만 보완하며 이벤트 단독으로 넘기지 않음
    fun observe(now: Long, length: Long, current: Long): Boolean {
        if (consumed || length != duration || current !in 0..length) return false
        val gap = now - eventTime
        val restart = advancingEnd && current in 1..minOf(350L, length / 10) &&
            gap in 1..350 && kotlin.math.abs(length - eventPosition + current - gap) <= 150
        if (restart) {
            restartAt = now
            advancingEnd = false
            return true
        }
        if (current > length / 2) {
            advancingEnd = eventLength == length && length - current <= 200 &&
                gap in 30..300 && current - eventPosition in 1..(gap + 120)
            restartAt = null
            eventTime = now
            eventLength = length
            eventPosition = current
        } else if (current > 350) advancingEnd = false
        return false
    }

    fun reset() {
        duration = 0
        advanced = false
        soughtEnd = false
        heldAtEnd = false
        eventLength = 0L
        advancingEnd = false
        restartAt = null
        pending = false
        consumed = false
    }

    fun sample(now: Long, length: Long, current: Long): Boolean {
        if (length < 3000 || current !in 0..length) {
            reset()
            return false
        }
        if (length != duration) reset()
        // 끝 구간의 연속 이벤트와 실제 화면의 재시작 위치가 일치할 때만 즉시 전환
        val restart = restartAt
        restartAt = null
        if (!consumed && restart != null && now - restart in 0..150 &&
            current in 1..minOf(500L, length / 10)) {
            consumed = true
            return true
        }
        val elapsed = now - time
        val delta = current - position
        // 진행 속도와 끝에서 처음으로 넘어간 거리의 일치 여부 확인
        val continuous = duration == length && elapsed in 100..950
        val forward = continuous && delta in 1..(elapsed + 250)
        // 끝값 중복 또는 끝으로 탐색 직후의 짧은 위치 보정에 한해 한 표본 유지
        val holding = continuous && position == length && !heldAtEnd &&
            ((advanced && delta == 0L) || (soughtEnd && delta in -350L..0L))
        // 끝으로 직접 이동하면 버퍼링 후 0 부근에서 재개되므로 경과 시간과 위치가 다를 수 있음
        val expectedLoop = advanced && length + delta in (elapsed - 220).coerceAtLeast(1)..(elapsed + 220)
        val crossedEnd = position >= length * .90 &&
            (expectedLoop || ((soughtEnd || heldAtEnd) && current <= elapsed + 220))
        val endBetweenSamples = eventLength == length && eventTime > time &&
            now - eventTime in 0..750 && length - eventPosition <= 250 &&
            eventPosition - position > elapsed + 250 && current <= elapsed + 220
        val wrapped = continuous && current <= length * .10 && (crossedEnd || endBetweenSamples)
        val trigger = !consumed && pending && forward && current <= length * .30
        pending = wrapped
        heldAtEnd = holding
        soughtEnd = continuous && delta > elapsed + 250 && length - current <= 900
        advanced = forward
        duration = length
        position = current
        time = now
        if (trigger) consumed = true
        return trigger
    }
}
