package com.smartscroll.probe

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

class ReelController(private val service: AccessibilityService, private val log: (String) -> Unit) {
    private val detector = ReelEnd()
    private var waitingLength: Long? = null
    private var lastStatus = ""
    private var entered = false
    private var missingSince: Long? = null
    val exited get() = missingSince?.let { SystemClock.elapsedRealtime() - it >= 1500 } == true

    fun interrupt() = detector.reset()

    fun clear() {
        interrupt()
        waitingLength = null
        entered = false
        missingSince = null
        lastStatus = ""
    }

    private fun status(value: String) {
        if (lastStatus != value) log("reels=$value")
        lastStatus = value
    }

    private fun AccessibilityNodeInfo.visible(id: String) =
        findAccessibilityNodeInfosByViewId("com.instagram.android:id/$id").singleOrNull { it.isVisibleToUser }

    private fun blocked(reason: String): Boolean {
        interrupt()
        status(reason)
        return false
    }

    fun tick(root: AccessibilityNodeInfo): Boolean {
        if (root.packageName != "com.instagram.android") return blocked("outside")
        val pager = root.visible("clips_viewer_view_pager")
        if (pager == null) {
            if (entered && missingSince == null) missingSince = SystemClock.elapsedRealtime()
            return blocked("no_pager")
        }
        entered = true
        missingSince = null
        val bar = root.visible("scrubber") ?: return blocked("no_scrubber")
        val range = bar.rangeInfo ?: return blocked("no_range")
        val area = Rect().also(pager::getBoundsInScreen)
        val screen = Rect().also(root::getBoundsInScreen)
        val bounds = Rect().also(bar::getBoundsInScreen)
        if (root.visible("clips_viewer_video_layout") == null || screen.isEmpty ||
            area.height() < screen.height() * .70 || area.width() < screen.width() * .90 ||
            bounds.centerY() < screen.top + screen.height() * .70 ||
            bounds.width() < screen.width() * .75 || range.min != 0f ||
            !range.max.isFinite() || !range.current.isFinite()) return blocked("layout")
        val length = range.max.toLong()
        val current = range.current.toLong()
        if (waitingLength != null) {
            if (length == waitingLength || length < 3000) return false
            status("new_length previous=$waitingLength next=$length")
            waitingLength = null
            interrupt()
        }
        status("tracking length=$length")
        if (!detector.sample(SystemClock.elapsedRealtime(), length, current)) return false
        // 같은 영상에서 재시도하지 않고 다른 길이의 영상이 관측될 때까지 대기
        waitingLength = length
        val active = service.rootInActiveWindow
        if (active != root || active.packageName != "com.instagram.android" ||
            active.visible("clips_viewer_view_pager") != pager ||
            active.visible("scrubber") != bar || !bar.refresh() ||
            bar.rangeInfo?.max != range.max || !bar.isVisibleToUser) return blocked("changed")
        val action = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        val native = pager.actionList.any { it.id == action }
        val accepted = native && pager.performAction(action)
        status("request native=$native accepted=$accepted length=$length position=$current")
        return accepted
    }
}
