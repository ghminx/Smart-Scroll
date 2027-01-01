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
        // 서비스 재연결이나 자동 넘김 재시작 후에도 같은 프로세스에서만 최근 기록 유지
        private val history = DiagnosticHistory()

        var current: ProbeService? = null
            private set
        var onChange: (() -> Unit)? = null
        private val targets = setOf("com.google.android.youtube", "com.instagram.android")
    }

    var running = false
        private set
    private val reels = ReelController(this, ::log)
    private val settings by lazy { getSharedPreferences("reels", MODE_PRIVATE) }
    private var deadline = 0L
    private var lastBlockReason: String? = null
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
        record("restore enabled=$running")
        deadline = settings.getLong("deadline", 0)
        checkTimer()
        updateDelay(settings.getInt("idleSeconds", 90))
        resumeActiveWindow()
        ScrollTile.refresh(this)
        onChange?.invoke()
    }
    private var app: String? = null
    private var inPip = false
    private val retryWindow = Runnable { resumeActiveWindow() }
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

    private fun record(message: String) {
        history.record(SystemClock.elapsedRealtime(), message)
    }

    override fun dump(fd: java.io.FileDescriptor, writer: java.io.PrintWriter, args: Array<out String>) {
        if (args.firstOrNull() != "smart-scroll") return
        val entries = history.snapshot()
        writer.println("SmartScrollDiag now=${SystemClock.elapsedRealtime()} enabled=$running app=$app pip=$inPip pending=${handler.hasCallbacks(tick)} count=${entries.size}")
        entries.forEach { writer.println(it) }
    }

    private fun log(message: String) {
        if (message.startsWith("shorts ") || message.startsWith("window=") ||
            message.startsWith("viewerVisible=") || message.startsWith("reels=")) record("$app $message")
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        val target = app ?: return
        Log.i("SmartScrollProbe", "ms=${SystemClock.elapsedRealtime()} app=$target $message")
    }

    private data class Target(val root: AccessibilityNodeInfo, val pip: Boolean)

    private fun activeWindow(): Target? {
        if (!running || getSystemService(PowerManager::class.java)?.isInteractive != true ||
            getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false) return null
        val active = rootInActiveWindow
        if (active != null && active.packageName?.toString() in targets &&
            active.window?.isInPictureInPictureMode == false) return Target(active, false)
        return shorts.pipRoot()?.let { Target(it, true) }
    }

    private fun resumeActiveWindow(window: Target? = activeWindow()) {
        val root = window?.root ?: return leave()
        handler.removeCallbacks(retryWindow)
        val target = root.packageName?.toString()?.takeIf { it in targets } ?: return leave()

        if (app != target || inPip != window.pip) {
            if (app != null) leave()
            app = target
            inPip = window.pip

            if (running) {
                log("window=entered pip=$inPip screen=unknown")
                media.start(target)
                scan(root)
            }
            handler.postDelayed(tick, 500)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (!running) return
        val pkg = event.packageName?.toString()
        val windowsChanged = event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED
        if (pkg !in targets && !windowsChanged && event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        resumeActiveWindow()
        // 복귀 이벤트가 활성 창 생성보다 앞서는 경우 한 차례만 재확인
        if (app == null && pkg in targets) handler.postDelayed(retryWindow, 400)
        if (app == null || pkg != app) return
        if (pkg == "com.instagram.android" && event.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            event.itemCount >= 3000 && event.currentItemIndex in 0..event.itemCount &&
            event.source?.let(::resourceId) == "scrubber") {
            if (reels.observeProgress(event.itemCount, event.currentItemIndex)) {
                log("reelRestart position=${event.currentItemIndex}")
                handler.removeCallbacks(tick)
                handler.post(tick)
            }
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
            record("interaction type=${event.eventType} dy=${event.scrollDeltaY}")
            shorts.reset()
            reels.interrupt(pageMoved)
            media.interaction = true
            bars.clear()
        }
        dirty = true
    }

    private val tick = object : Runnable {
        var lastTick = 0L
        private var heartbeat = 0L
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            if (lastTick != 0L && now - lastTick > 1400) {
                record("tickGapMs=${now - lastTick}")
                dirty = true
            }
            lastTick = now
            if (now - heartbeat >= 10000) {
                record("heartbeat app=$app reason=$lastBlockReason")
                heartbeat = now
            }
            val window = activeWindow() ?: run {
                leave()
                handler.postDelayed(retryWindow, 400)
                return
            }
            val root = window.root
            if (root.packageName?.toString() != app || inPip != window.pip) return resumeActiveWindow(window)

            if (deadline != 0L && System.currentTimeMillis() >= deadline) return setEnabled(false)
            val instagram = app == "com.instagram.android"
            val viewer = if (instagram) "clips_viewer_view_pager" else "reel_recycler"
            val visible = root.findAccessibilityNodeInfosByViewId("$app:id/$viewer")
                .singleOrNull { it.isVisibleToUser } != null
            // 공유창이 별도 창으로 열리면 뷰어가 사라지므로 패널 원인을 우선 기록
            val reason = when {
                !instagram -> shorts.obstruction(root)
                visible && reels.obstructed(root) -> "reels_panel"
                else -> null
            } ?: if (visible) "clear" else "viewer_missing_or_multiple"
            val blocked = reason != "clear"
            if (reason != lastBlockReason) {
                log("viewerVisible=$visible blocked=$blocked reason=$reason")
                if (!blocked) dirty = true
                lastBlockReason = reason
            }
            if (blocked) {
                reels.interrupt()
                shorts.reset()
                handler.postDelayed(this, 500)
                return
            }
            if (instagram) reels.tick(root)

            media.tick()
            val age = SystemClock.elapsedRealtime() - lastScan
            val youtube = app == "com.google.android.youtube"
            val rescan = (dirty && age >= 2000) || (youtube && bars.isEmpty() && age >= 1000)
            if (rescan) scan(root)
            else for (bar in bars) {
                if (!bar.node.refresh() || bar.node.packageName?.toString() != app) {
                    dirty = true
                    if (youtube) {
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
                // 트리 재탐색 시 일시정지 시점의 캐시가 반환될 수 있어 새로 찾은 재생 막대만 갱신
                val current = seek?.node?.takeIf { !rescan || it.refresh() }
                if (current == null) {
                    dirty = true
                    bars.clear()
                }
                shorts.tick(root, current, inPip)
            }
            val delay = when {
                instagram && reels.confirmingLoop -> 180L
                youtube && shorts.confirmingZero -> 140L
                youtube && shorts.nearEnd -> 200L
                else -> 500L
            }
            handler.postDelayed(this, delay)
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
            if (isProgressNode(node.className, node.rangeInfo != null)) {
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
        handler.removeCallbacks(retryWindow)
        tick.lastTick = 0L
        lastBlockReason = null
        inPip = false
        reels.clear()
        shorts.clear()
        handler.removeCallbacks(tick)
        if (app != null) {
            media.stop()
            bars.clear()
            if (running) log("window=left")
            app = null
            onChange?.invoke()
        }
    }

    override fun onInterrupt() {
        record("interrupt")
        leave()
    }

    private fun disconnect() {
        record("disconnect")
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
