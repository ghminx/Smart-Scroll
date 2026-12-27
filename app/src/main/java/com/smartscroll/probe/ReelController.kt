package com.smartscroll.probe

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

class ReelController(private val service: AccessibilityService, private val log: (String) -> Unit) {
    private val detector = ReelEnd()
    private val idle = IdleTimer()
    var idleSeconds = 90
        set(value) {
            field = value
            idle.reset()
        }
    private val panels = listOf("bottom_sheet_container", "comments_bottom_sheet",
        "layout_comment_thread", "comment_thread_list", "direct_share_sheet",
        "share_sheet_container", "direct_share_recipients_recycler_view")
    private var waitingLength: Long? = null
    private var lastStatus = ""
    fun interrupt(pageMoved: Boolean = false) {
        detector.reset()
        if (pageMoved) idle.newPage() else idle.reset()
    }

    fun clear() {
        interrupt(pageMoved = true)
        waitingLength = null
        lastStatus = ""
    }

    private fun status(value: String) {
        if (lastStatus != value) log("reels=$value")
        lastStatus = value
    }

    private fun AccessibilityNodeInfo.nodes(id: String) =
        findAccessibilityNodeInfosByViewId("com.instagram.android:id/$id")

    private fun AccessibilityNodeInfo.visible(id: String) = nodes(id).singleOrNull { it.isVisibleToUser }

    private fun obstructed(root: AccessibilityNodeInfo) =
        root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.isEditable == true ||
            panels.any { id -> root.nodes(id).any { it.isVisibleToUser } }

    private fun blocked(reason: String): Boolean {
        interrupt()
        status(reason)
        return false
    }

    fun tick(root: AccessibilityNodeInfo): Boolean {
        if (root.packageName != "com.instagram.android") return blocked("outside")
        val pager = root.visible("clips_viewer_view_pager") ?: return blocked("no_pager")
        val area = Rect().also(pager::getBoundsInScreen)
        val screen = Rect().also(root::getBoundsInScreen)
        if (screen.isEmpty || area.height() < screen.height() * .70 ||
            area.width() < screen.width() * .90 || obstructed(root)) return blocked("obstructed")
        val bars = root.nodes("scrubber")
        if (bars.isEmpty()) {
            detector.reset()
            val media = root.visible("clips_media_component") ?: return blocked("no_media")
            status("no_scrubber idleSeconds=$idleSeconds")
            if (!idle.due(SystemClock.elapsedRealtime(), idleSeconds)) return false
            val active = service.rootInActiveWindow
            if (active != root || active.packageName != "com.instagram.android" ||
                active.visible("clips_viewer_view_pager") != pager ||
                active.visible("clips_media_component") != media || active.nodes("scrubber").isNotEmpty() ||
                !pager.refresh() || !pager.isVisibleToUser || obstructed(active)) return blocked("changed")
            return scroll(pager, "idle seconds=$idleSeconds")
        }
        idle.reset()
        val bar = bars.singleOrNull { it.isVisibleToUser } ?: return blocked("ambiguous_bar")
        val range = bar.rangeInfo ?: return blocked("no_range")
        val bounds = Rect().also(bar::getBoundsInScreen)
        if (root.visible("clips_viewer_video_layout") == null ||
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
        return scroll(pager, "loop length=$length position=$current")
    }

    private fun scroll(pager: AccessibilityNodeInfo, reason: String): Boolean {
        val action = AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        val native = pager.actionList.any { it.id == action }
        val accepted = native && pager.performAction(action)
        status("request native=$native accepted=$accepted reason=$reason")
        return accepted
    }
}
