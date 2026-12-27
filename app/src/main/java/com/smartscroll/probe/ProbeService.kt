package com.smartscroll.probe

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class ProbeService : AccessibilityService() {
    companion object {
        var current: ProbeService? = null
            private set
        var onChange: (() -> Unit)? = null
        private val targets = setOf("com.google.android.youtube", "com.instagram.android")
    }

    var running = false
        private set
    var autoMode = false
        private set
    private val reels = ReelController(this, ::log)

    fun startReels() {
        setExperiment(true)
        autoMode = true
    }
    private var app: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val media by lazy { MediaProbe(this, ::log) { status -> latest?.media = status } }
    class Observation {
        var media = "확인 중"
        var barFound = false
        var percent: Int? = null
        var resets = 0
        var scrolls = 0

        fun summary(): String {
            val bar = percent?.let { "마지막 진행률 $it%" }
                ?: if (barFound) "진행 값 미제공" else "진행 바 미관측"
            return "$bar  ·  초기화 후보 ${resets}회\n미디어 세션  ·  $media" +
                if (scrolls > 0) "\n자동 넘김 요청 ${scrolls}회" else ""
        }
    }

    val observations = linkedMapOf<String, Observation>()
    private val latest get() = observations[app]
    private var lastScan = 0L
    private var dirty = false
    private val bars = mutableListOf<Bar>()
    private val resourceName = Regex("[A-Za-z0-9_]{1,100}")
    private val classNamePattern = Regex("[A-Za-z0-9_.$]{1,150}")
    private val interactions = setOf(AccessibilityEvent.TYPE_VIEW_CLICKED,
        AccessibilityEvent.TYPE_VIEW_SELECTED, AccessibilityEvent.TYPE_VIEW_SCROLLED)

    private fun resourceId(node: AccessibilityNodeInfo) =
        node.viewIdResourceName?.substringAfterLast('/')?.takeIf(resourceName::matches)
    private val marker = Regex("shorts?|reel|clips?|comment|share|player|feed|progress|seek", RegexOption.IGNORE_CASE)

    private class Bar(val node: AccessibilityNodeInfo, val progress: Progress = Progress()) {
        var last: Double? = null
    }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (autoMode) setExperiment(false) else leave()
        }
    }

    override fun onServiceConnected() {
        if (current !== this) registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        current = this
        onChange?.invoke()
    }

    fun setExperiment(enabled: Boolean) {
        autoMode = false
        if (enabled && !running) observations.clear()
        if (!enabled) leave()
        running = enabled
    }

    fun refreshAccess() {
        app?.let { media.start(it) }
        onChange?.invoke()
    }

    private fun log(message: String) {
        val target = app ?: return
        Log.i("SmartScrollProbe", "ms=${SystemClock.elapsedRealtime()} app=$target $message")
    }

    private fun activeRoot(): AccessibilityNodeInfo? {
        if (!running || !getSystemService(PowerManager::class.java).isInteractive ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked) return null
        return rootInActiveWindow?.takeIf { it.packageName?.toString() in targets }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!running) return
        val pkg = event.packageName?.toString()
        if (pkg !in targets && event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val root = activeRoot() ?: return leave()
        val target = root.packageName.toString()
        if (autoMode && target != "com.instagram.android") return leave()
        if (app != target) {
            if (app != null) leave()
            app = target
            observations[target] = Observation()
            log("window=entered screen=unknown")
            media.start(target)
            scan(root)
            handler.postDelayed(tick, 500)
        }
        if (pkg != target) return
        log("event=${AccessibilityEvent.eventTypeToString(event.eventType)} uptimeMs=${event.eventTime}")
        if (event.eventType in interactions) {
            // 릴스 내부의 자막·목록 등에서도 스크롤 이벤트가 발생하므로 페이지 이동과 구분
            if (autoMode && event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                val source = event.source?.let(::resourceId)
                log("scrollSource=$source dy=${event.scrollDeltaY} dx=${event.scrollDeltaX}")
                if (source != "clips_viewer_view_pager" && event.scrollDeltaY == 0) return
            }
            reels.interrupt()
            media.interaction = true
            bars.clear()
        }
        dirty = true
    }

    private val tick = object : Runnable {
        override fun run() {
            val root = activeRoot() ?: return leave()
            if (root.packageName.toString() != app) return leave()
            if (autoMode && reels.tick(root)) latest?.let { it.scrolls++ }
            if (autoMode && reels.exited) return leave()
            media.tick()
            val age = SystemClock.elapsedRealtime() - lastScan
            if (dirty && age >= 2000) scan(root)
            else for (bar in bars) {
                if (!bar.node.refresh() || bar.node.packageName?.toString() != app) {
                    dirty = true
                    continue
                }
                read(bar, false)
            }
            handler.postDelayed(this, 500)
        }
    }

    private fun scan(root: AccessibilityNodeInfo) {
        lastScan = SystemClock.elapsedRealtime()
        dirty = false
        val previous = bars.toList()
        bars.clear()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        val markers = mutableSetOf<String>()
        var visited = 0
        while (queue.isNotEmpty() && visited < 250) {
            val node = queue.removeFirst()
            visited++
            if (node.packageName?.toString() != app) continue
            val id = resourceId(node)
            if (id != null && marker.containsMatchIn(id) && node.isVisibleToUser) markers.add(id)
            val name = node.className.toString()
            if (node.rangeInfo != null || name.endsWith("SeekBar") || name.endsWith("ProgressBar")) {
                val bar = Bar(node, previous.find { it.node == node }?.progress ?: Progress())
                bars.add(bar)
                read(bar, true)
            }
            for (i in 0 until minOf(node.childCount, 250 - visited - queue.size)) {
                node.getChild(i)?.let(queue::add)
            }
        }
        log("tree nodes=$visited limit=${visited >= 250} bars=${bars.size} markers=${markers.take(20)}")
    }

    private fun read(bar: Bar, initial: Boolean) {
        val node = bar.node
        val range = node.rangeInfo
        val value = range?.let { fraction(it.current.toDouble(), it.min.toDouble(), it.max.toDouble()) }
        if (!initial && value == bar.last) return
        bar.last = value
        val signal = bar.progress.sample(SystemClock.elapsedRealtime(), value, null, null, false)
        if (node.isVisibleToUser) latest?.apply {
            barFound = true
            if (value != null) percent = (value * 100).toInt()
            if (signal == "reset_candidate") resets++
        }
        val bounds = Rect().also(node::getBoundsInScreen)
        val type = node.className?.toString()?.takeIf(classNamePattern::matches)
        log("ui class=$type id=${resourceId(node)} visible=${node.isVisibleToUser} " +
            "scrollable=${node.isScrollable} bounds=$bounds min=${range?.min} max=${range?.max} " +
            "current=${range?.current} ratio=$value signal=$signal")
    }

    private fun leave() {
        if (autoMode && app != null) {
            autoMode = false
            running = false
        }
        reels.clear()
        handler.removeCallbacksAndMessages(null)
        if (app != null) {
            media.stop()
            bars.clear()
            log("window=left")
            app = null
            onChange?.invoke()
        }
    }

    override fun onInterrupt() = leave()

    private fun disconnect() {
        setExperiment(false)
        if (current === this) {
            unregisterReceiver(screenOff)
            current = null
            onChange?.invoke()
        }
    }

    override fun onUnbind(intent: Intent): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }
}
