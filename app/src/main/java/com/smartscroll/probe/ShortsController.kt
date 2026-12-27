package com.smartscroll.probe

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

class ShortsController(private val service: AccessibilityService, private val log: (String) -> Unit) {
    private val detector = ShortsEnd()
    private var lastTime: ShortsTime? = null
    val confirmingZero get() = detector.confirmingZero
    val nearEnd get() = lastTime?.let { it.duration - it.position <= 2 } == true

    fun reset() {
        detector.reset()
        lastTime = null
    }

    fun clear() {
        detector.newPage()
        lastTime = null
    }

    private fun AccessibilityNodeInfo.visible(id: String) =
        findAccessibilityNodeInfosByViewId("com.google.android.youtube:id/$id").singleOrNull { it.isVisibleToUser }

    private val panels = listOf("app_engagement_panel", "engagement_panel_content",
        "design_bottom_sheet", "bottom_sheet_list", "reel_feedback_pause")

    fun obstructed(root: AccessibilityNodeInfo) =
        root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.isEditable == true ||
            panels.any { id -> root.findAccessibilityNodeInfosByViewId("com.google.android.youtube:id/$id")
                .any { it.isVisibleToUser } }

    fun tick(root: AccessibilityNodeInfo, seek: AccessibilityNodeInfo?) {
        if (seek == null || !seek.isVisibleToUser ||
            seek.packageName != "com.google.android.youtube") return reset()
        val time = ShortsTime.parse(seek.contentDescription) ?: return reset()
        val pager = root.visible("reel_recycler") ?: return reset()
        val area = Rect().also(pager::getBoundsInScreen)
        val screen = Rect().also(root::getBoundsInScreen)
        val bounds = Rect().also(seek::getBoundsInScreen)
        if (area.isEmpty || area.height() < screen.height() * .70 ||
            bounds.centerY() < screen.top + screen.height() * .70 ||
            bounds.width() < screen.width() * .75 || root.visible("reel_time_bar") == null ||
            root.visible("reel_player_page_container") == null) return reset()
        if (time != lastTime) log("shorts duration=${time.duration} position=${time.position}")
        lastTime = time
        if (!detector.sample(SystemClock.elapsedRealtime(), time)) return
        val active = service.rootInActiveWindow ?: return clear()
        if (active != root || active.packageName != "com.google.android.youtube" ||
            active.visible("reel_recycler") != pager || active.visible("reel_time_bar") == null ||
            obstructed(active) || !seek.refresh() || !seek.isVisibleToUser || ShortsTime.parse(seek.contentDescription) != time)
            return clear()
        val path = Path().apply {
            moveTo(area.exactCenterX(), area.top + area.height() * .73f)
            lineTo(area.exactCenterX(), area.top + area.height() * .26f)
        }
        val swipe = GestureDescription.StrokeDescription(path, 0, 280)
        val gesture = GestureDescription.Builder().addStroke(swipe).build()
        val accepted = service.dispatchGesture(gesture, null, null)
        if (!accepted) clear()
        log("shorts request accepted=$accepted duration=${time.duration}")
    }
}
