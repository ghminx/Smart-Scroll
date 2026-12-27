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
    private val settings by lazy { getSharedPreferences("reels", MODE_PRIVATE) }
    private val floating by lazy { FloatingControl(this) }
    private var showButton = false
    private var deadline = 0L
    private var lastBlocked: Boolean? = null
    private val timer = Runnable { checkTimer() }

    private fun checkTimer() {
        handler.removeCallbacks(timer)
        if (deadline == 0L) return
        val remaining = deadline - System.currentTimeMillis()
        if (remaining <= 0) setEnabled(false)
        else handler.postDelayed(timer, minOf(remaining, 60000L))
    }

    fun setSleep(minutes: Int) {
        deadline = if (minutes > 0) System.currentTimeMillis() + minutes * 60000L else 0L
        settings.edit().putLong("deadline", deadline).apply()
        checkTimer()
        onChange?.invoke()
    }

    fun updateFloating() {
        showButton = settings.getBoolean("floating", false)
        floating.hide()
        resumeActiveWindow()
    }

    fun updateDelay(seconds: Int) {
        reels.idleSeconds = seconds
    }

    fun setEnabled(enabled: Boolean) {
        settings.edit().putBoolean("enabled", enabled).remove("deadline").apply()
        leave()
        restore()
    }

    private fun restore() {
        running = settings.getBoolean("enabled", false)
        showButton = settings.getBoolean("floating", false)
        deadline = settings.getLong("deadline", 0)
        checkTimer()
        updateDelay(settings.getInt("idleSeconds", 90))
        resumeActiveWindow()
        ScrollTile.refresh(this)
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
            checkTimer()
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
        if (running) app?.let { media.start(it) }
        onChange?.invoke()
    }

    private fun log(message: String) {
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val target = app ?: return
        Log.i("SmartScrollProbe", "ms=${SystemClock.elapsedRealtime()} app=$target $message")
    }

    private fun activeRoot(): AccessibilityNodeInfo? {
        if ((!running && !showButton) || !getSystemService(PowerManager::class.java).isInteractive ||
            getSystemService(KeyguardManager::class.java).isKeyguardLocked) return null
        return rootInActiveWindow?.takeIf { it.packageName?.toString() in targets }
    }

    private fun resumeActiveWindow() {
        val root = activeRoot() ?: return leave()
        val target = root.packageName.toString()

        if (app != target) {
            if (app != null) leave()
            app = target

            if (running) {
                log("window=entered screen=unknown")
                media.start(target)
                scan(root)
            }
            handler.postDelayed(tick, 500)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!running && !showButton) return
        val pkg = event.packageName?.toString()
        if (pkg !in targets && event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        resumeActiveWindow()
        if (!running || app == null || pkg != app) return
        if (pkg == "com.instagram.android" && event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.itemCount >= 3000 && event.currentItemIndex in 0..event.itemCount &&
            event.source?.let(::resourceId) == "scrubber") {
            reels.observeProgress(event.itemCount, event.currentItemIndex)
            if (event.itemCount - event.currentItemIndex <= 500)
                log("progressEvent length=${event.itemCount} position=${event.currentItemIndex}")
        }
        log("event=${AccessibilityEvent.eventTypeToString(event.eventType)} uptimeMs=${event.eventTime}")
        if (event.eventType in interactions) {
            var pageMoved = false
            // 릴스 내부의 자막·목록 등에서도 스크롤 이벤트가 발생하므로 페이지 이동과 구분
            if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                val source = event.source?.let(::resourceId)
                log("scrollSource=$source dy=${event.scrollDeltaY} dx=${event.scrollDeltaX}")
                // 같은 길이의 다음 영상도 처리하되 작은 흔들림과 가로 이동은 제외
                val vertical = kotlin.math.abs(event.scrollDeltaY) >= resources.displayMetrics.heightPixels * .15
                pageMoved = source == "clips_viewer_view_pager" && vertical
                if (source == "reel_recycler" && vertical) shorts.clear()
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

            if (deadline != 0L && System.currentTimeMillis() >= deadline) return setEnabled(false)
            val instagram = app == "com.instagram.android"
            val viewer = if (instagram) "clips_viewer_view_pager" else "reel_recycler"
            val visible = root.findAccessibilityNodeInfosByViewId("$app:id/$viewer")
                .singleOrNull { it.isVisibleToUser } != null
            val blocked = !visible || (if (instagram) reels.obstructed(root) else shorts.obstructed(root))
            if (running && blocked != lastBlocked) {
                log("viewerVisible=$visible blocked=$blocked")
                lastBlocked = blocked
            }
            if (showButton && !blocked) {
                val bounds = Rect().also(root::getBoundsInScreen)
                floating.show(running, bounds.width(), bounds.height())
            } else if (showButton) floating.hide()
            if (!running || blocked) {
                if (running) {
                    reels.interrupt()
                    shorts.reset()
                }
                handler.postDelayed(this, 500)
                return
            }
            if (instagram) reels.tick(root)

            media.tick()
            val age = SystemClock.elapsedRealtime() - lastScan
            val youtube = app == "com.google.android.youtube"
            if ((dirty && age >= 2000) || (youtube && bars.isEmpty() && age >= 1000)) scan(root)
            else for (bar in bars) {
                if (!bar.node.refresh() || bar.node.packageName?.toString() != app) {
                    dirty = true
                    if (youtube) {
                        shorts.reset()
                        bars.clear()
                        break
                    }
                    continue
                }
                read(bar, false)
            }
            if (youtube) {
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
        lastBlocked = null
        reels.clear()
        shorts.clear()
        handler.removeCallbacks(tick)
        if (showButton) floating.hide()
        if (app != null) {
            media.stop()
            bars.clear()
            if (running) log("window=left")
            app = null
            onChange?.invoke()
        }
    }

    override fun onInterrupt() = leave()

    private fun disconnect() {
        handler.removeCallbacks(timer)
        running = false
        leave()
        if (current === this) {
            unregisterReceiver(screenState)
            current = null
            ScrollTile.refresh(this)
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
