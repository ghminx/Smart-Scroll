package com.smartscroll.probe

data class ShortsTime(val duration: Int, val position: Int) {
    companion object {
        private val korean = Regex("""(\d{1,2})\s*분\s*(\d{1,2})\s*초""")

        // 한국어 쇼츠 재생 막대에서 확인한 전체 길이, 현재 위치 순서만 허용
        fun parse(description: CharSequence?, allowOverrun: Boolean = false): ShortsTime? {
            val values = korean.findAll(description ?: "").take(3).map {
                val seconds = it.groupValues[2].toInt()
                if (seconds > 59) -1 else it.groupValues[1].toInt() * 60 + seconds
            }.toList()
            if (values.size != 2 || values[0] < 3 || values[1] < 0) return null
            if (!allowOverrun && values[1] > values[0]) return null
            return ShortsTime(values[0], values[1])
        }
    }
}

class ShortsEnd(private val log: (String) -> Unit = {}) {
    private var interrupted = false
    private var previous: ShortsTime? = null
    private var changedAt = 0L
    private var sampledAt = 0L
    private var restartAfterGap = false
    private var advanced = false
    private var advancedPastEnd = false
    private var soughtEnd = false
    private var wrapped = false
    var confirmingZero = false
        private set
    private var requestedLength: Int? = null

    val state: String
        get() = when {
            requestedLength != null -> "waiting_page"
            confirmingZero -> "confirm_zero"
            restartAfterGap -> "confirm_restart"
            wrapped -> "wrapped"
            advancedPastEnd -> "past_end"
            advanced -> "playing"
            soughtEnd -> "seek_end"
            else -> "observing"
        }

    fun newPage() {
        requestedLength = null
        reset()
    }

    // 마지막 정상 표본 기준으로 제한해 연속 누락 시 유예 시간 연장 방지
    fun missing(now: Long): Boolean {
        if (previous == null) return false
        if (now - sampledAt > 2500) {
            log("tracking=expired gapMs=${now - sampledAt}")
            reset()
            return false
        }
        interrupted = true
        confirmingZero = false
        return true
    }

    fun reset() {
        interrupted = false
        previous = null
        restartAfterGap = false
        advancedPastEnd = false
        advanced = false
        soughtEnd = false
        wrapped = false
        confirmingZero = false
    }

    fun sample(now: Long, time: ShortsTime): Boolean {
        if (interrupted) {
            val gap = now - sampledAt
            val sameLength = previous?.duration == time.duration
            val keep = sameLength && gap <= 2500
            log("tracking=returned gapMs=$gap sameLength=$sameLength retained=$keep")
            if (!keep) reset()
            interrupted = false
        }
        val last = previous
        // 같은 위치를 계속 관측한 일시정지와 서비스 자체의 관측 공백을 구분
        val gap = now - sampledAt
        val wasMoving = advanced && sampledAt - changedAt <= 1500
        sampledAt = now
        // 페이지 이동 이벤트가 누락돼도 초반부의 정상 재생이 확인되면 다음 반복 판정 허용
        if (requestedLength == time.duration) {
            if (last == time) return false
            val resumed = last != null && time.position in 1..time.duration / 2 &&
                time.position == last.position + 1 && now - changedAt in 150..2600
            if (!resumed) {
                previous = time
                changedAt = now
                return false
            }
        }
        requestedLength = null
        if (last == time) {
            if (!confirmingZero || now - changedAt < 120) return false
            confirmingZero = false
            if (now - changedAt > 600) return false
            return request(time.duration)
        }
        confirmingZero = false
        previous = time
        val elapsed = now - changedAt
        changedAt = now
        val confirmRestart = restartAfterGap
        restartAfterGap = false
        // 종료 직전과 재시작 직후 표본이 함께 빠진 경우 실제 경과와 후속 재생으로 확인
        if (last != null && last.duration == time.duration && wasMoving &&
            last.position in (time.duration - 3)..time.duration && time.position in 0..2 &&
            time.position < last.position && elapsed in 150..6400 &&
            (gap > 2600 || (time.duration >= 6 && elapsed <= 2600 &&
                (time.position == 2 || last.position == time.duration - 3)))) {
            val expected = (time.duration - last.position + time.position) * 1000L
            if (kotlin.math.abs(expected - elapsed) <= 1400) {
                log("restart=candidate from=${last.position} to=${time.position} elapsedMs=$elapsed")
                restartAfterGap = true
                advanced = false
                advancedPastEnd = false
                soughtEnd = false
                wrapped = false
                return false
            }
        }
        if (last == null || last.duration != time.duration || elapsed !in 150..2600) {
            if (last != null && last.duration == time.duration && time.position < last.position) {
                log("restart=timing_mismatch from=${last.position} to=${time.position} elapsedMs=$elapsed gapMs=$gap")
            }
            advanced = false
            advancedPastEnd = false
            soughtEnd = false
            wrapped = false
            if (last != null && last.duration == time.duration && wasMoving && gap > 2600 &&
                last.position < time.duration && time.position <= time.duration) {
                val delta = time.position - last.position
                // 복귀 시각이 재생 위치와 맞는 경우만 인정하고, 경과 시간만으로는 넘기지 않음
                advanced = delta > 0 && kotlin.math.abs(delta * 1000L - elapsed) <= 1400
            }
            return false
        }
        val delta = time.position - last.position
        if (confirmRestart && delta == 1 && elapsed in 400..2200) {
            log("restart=confirmed")
            return request(time.duration)
        }
        if (confirmRestart || (wrapped && delta != 1)) {
            log("restart=unconfirmed delta=$delta elapsedMs=$elapsed")
        }
        // PiP 복귀 후 누적되는 재생 시각은 종료 이후 1초씩 두 번 연속 진행한 경우에만 인정
        val advancingPastEnd = last.position >= time.duration && delta == 1 && elapsed in 400..1600
        val overrun = advancedPastEnd && advancingPastEnd
        advancedPastEnd = advancingPastEnd
        if (time.position > time.duration || last.position > time.duration) {
            advanced = false
            soughtEnd = false
            wrapped = false
            return overrun && request(time.duration)
        }
        // 탐색 도중 잠깐 나타나는 0초를 거르기 위해 연속 재생 직후에만 짧게 재확인
        confirmingZero = advanced && last.position >= time.duration - 1 &&
            time.position == 0 && elapsed <= 1600
        val trigger = wrapped && delta == 1 && time.position <= 2
        // 초 단위 반올림과 표본 간격으로 마지막 1초가 누락되는 경우 고려
        val tolerance = if (time.duration >= 15) 2 else 1
        wrapped = (advanced || soughtEnd) && last.position >= time.duration - tolerance &&
            time.position <= 1 && delta < 0
        if (delta < 0 && !wrapped) {
            log("restart=rejected from=${last.position} to=${time.position} advanced=$advanced elapsedMs=$elapsed")
        }
        // 1초 표본 하나를 건너뛴 경우 빠른 탐색과 구분하고 다음 진행까지 확인
        val skippedSecond = advanced && delta == 2 && elapsed in 1500..2600
        advanced = delta == 1
        soughtEnd = (delta > 1 && time.position >= time.duration - 1) ||
            (skippedSecond && time.duration >= 15 && time.position == time.duration - 2)
        return trigger && request(time.duration)
    }

    private fun request(duration: Int): Boolean {
        reset()
        requestedLength = duration
        return true
    }
}
