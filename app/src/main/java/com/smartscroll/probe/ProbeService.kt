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
    private val reels = ReelController(this, ::log)

    fun updateDelay(seconds: Int) {
        reels.idleSeconds = seconds
    }

    fun setEnabled(enabled: Boolean) {
        getSharedPreferences("reels", MODE_PRIVATE).edit().putBoolean("enabled", enabled).apply()
        restore()
    }

    private fun restore() {
        val settings = getSharedPreferences("reels", MODE_PRIVATE)
        running = settings.getBoolean("enabled", false)
        updateDelay(settings.getInt("idleSeconds", 90))
        if (running) resumeActiveWindow() else leave()
        onChange?.invoke()
    }
    private var app: String? = null
    private val handler = Handler(Looper.getMainLooper())
    private val shorts = ShortsController(this, ::log)
    private val media by lazy { MediaProbe(this, ::log) }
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

    private val screenState = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) leave() else resumeActiveWindow()
        }
    }

    override fun onServiceConnected() {
        serviceInfo = serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
        }
        if (current !== this) registerReceiver(screenState, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        current = this
        restore()
    }

    fun refreshAccess() {
        app?.let { media.start(it) }
        onChange?.invoke()
    }

    private fun log(message: String) {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val target = app ?: return
        Log.i("SmartScrollProbe", "ms=${SystemClock.elapsedRealtime()} app=$target $message")
    }

    private fun activeRoot(): AccessibilityNodeInfo? {
        if (!running || !getSystemService(PowerManager::class.java).isInteractive ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked) return null
        return rootInActiveWindow?.takeIf { it.packageName?.toString() in targets }
    }

    private fun resumeActiveWindow() {
        val root = activeRoot() ?: return leave()
        val target = root.packageName.toString()

        if (app != target) {
            if (app != null) leave()
            app = target

            log("window=entered screen=unknown")
            media.start(target)
            scan(root)
            handler.postDelayed(tick, 500)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!running) return
        val pkg = event.packageName?.toString()
        if (pkg !in targets && event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        resumeActiveWindow()
        if (app == null || pkg != app) return
        log("event=${AccessibilityEvent.eventTypeToString(event.eventType)} uptimeMs=${event.eventTime}")
        if (event.eventType in interactions) {
            var pageMoved = false
            // 릴스 내부의 자막·목록 등에서도 스크롤 이벤트가 발생하므로 페이지 이동과 구분
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                val source = event.source?.let(::resourceId)
                log("scrollSource=$source dy=${event.scrollDeltaY} dx=${event.scrollDeltaX}")
                pageMoved = source == "clips_viewer_view_pager" && kotlin.math.abs(event.scrollDeltaY) > 1
                if (source != "clips_viewer_view_pager" && event.scrollDeltaY == 0 &&
                    source != "clips_carousel_viewpager") return
            }
            shorts.reset()
            reels.interrupt(pageMoved)
            media.interaction = true
            bars.clear()
        }
        dirty = true
    }

    private val tick = object : Runnable {
        override fun run() {
            val root = activeRoot() ?: return leave()
            if (root.packageName.toString() != app) return leave()

            if (app == "com.instagram.android") reels.tick(root)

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
            if (app == "com.google.android.youtube") {
                val seek = bars.singleOrNull {
                    it.node.isVisibleToUser && it.node.className == "android.widget.SeekBar"
                }
                shorts.tick(root, seek?.node)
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
        val bounds = Rect().also(node::getBoundsInScreen)
        val type = node.className?.toString()?.takeIf(classNamePattern::matches)
        log("ui class=$type id=${resourceId(node)} visible=${node.isVisibleToUser} " +
            "scrollable=${node.isScrollable} bounds=$bounds min=${range?.min} max=${range?.max} " +
            "current=${range?.current} ratio=$value signal=$signal")
    }

    private fun leave() {
        reels.clear()
        shorts.clear()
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
        running = false
        leave()
        if (current === this) {
            unregisterReceiver(screenState)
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
