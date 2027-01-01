package com.smartscroll.probe

internal class DiagnosticHistory {
    private val entries = ArrayDeque<String>()
    private var lastRecord = ""
    private var lastRecordedAt = 0L

    fun record(now: Long, message: String) {
        if (message == lastRecord && now - lastRecordedAt < 5000) return
        if (entries.size == 12_000) entries.removeFirst()
        entries.addLast("$now $message")
        lastRecord = message
        lastRecordedAt = now
    }

    fun snapshot() = entries.toList()
}
