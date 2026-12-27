package com.smartscroll.probe

data class ShortsTime(val duration: Int, val position: Int) {
    companion object {
        private val korean = Regex("""(\d{1,2})\s*분\s*(\d{1,2})\s*초""")

        // 한국어 쇼츠 재생 막대에서 확인한 전체 길이, 현재 위치 순서만 허용
        fun parse(description: CharSequence?): ShortsTime? {
            val values = korean.findAll(description ?: "").take(3).map {
                val seconds = it.groupValues[2].toInt()
                if (seconds > 59) -1 else it.groupValues[1].toInt() * 60 + seconds
            }.toList()
            if (values.size != 2 || values[0] < 3 || values[1] !in 0..values[0]) return null
            return ShortsTime(values[0], values[1])
        }
    }
}

class ShortsEnd {
    private var previous: ShortsTime? = null
    private var changedAt = 0L
    private var advanced = false
    private var soughtEnd = false
    private var wrapped = false
    private var requestedLength: Int? = null

    fun newPage() {
        requestedLength = null
        reset()
    }

    fun reset() {
        previous = null
        advanced = false
        soughtEnd = false
        wrapped = false
    }

    fun sample(now: Long, time: ShortsTime): Boolean {
        if (requestedLength == time.duration) return false
        requestedLength = null
        val last = previous
        if (last == time) return false
        previous = time
        val elapsed = now - changedAt
        changedAt = now
        if (last == null || last.duration != time.duration || elapsed !in 150..2600) {
            advanced = false
            soughtEnd = false
            wrapped = false
            return false
        }
        val delta = time.position - last.position
        val trigger = wrapped && delta == 1 && time.position <= 2
        // 초 단위 반올림과 표본 간격으로 마지막 1초가 누락되는 경우 고려
        val tolerance = if (time.duration >= 15) 2 else 1
        wrapped = (advanced || soughtEnd) && last.position >= time.duration - tolerance &&
            time.position <= 1 && delta < 0
        advanced = delta == 1
        soughtEnd = delta > 1 && time.position >= time.duration - 1
        if (trigger) requestedLength = time.duration
        return trigger
    }
}
