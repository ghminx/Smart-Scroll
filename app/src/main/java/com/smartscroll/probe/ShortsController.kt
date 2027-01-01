package com.smartscroll.probe

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo

class ShortsController(private val service: AccessibilityService, private val log: (String) -> Unit) {
    private val detector = ShortsEnd { log("shorts $it") }
    private var lastTime: ShortsTime? = null
    val confirmingZero get() = detector.confirmingZero
    val nearEnd get() = lastTime?.let { it.duration - it.position in -2..2 } == true

    private fun missing(reason: String) {
        if (reason == "seek" || reason == "time") {
            val retained = detector.missing(SystemClock.elapsedRealtime())
            log("shorts missing=$reason retained=$retained")
            if (!retained) lastTime = null
        } else {
            log("shorts missing=$reason retained=false")
            reset()
        }
    }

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

    fun obstruction(root: AccessibilityNodeInfo): String? {
        val input = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (input != null && input.isEditable && input.isVisibleToUser) return "input_focus"
        val screen = Rect().also(root::getBoundsInScreen)
        if (screen.isEmpty) return "empty_window"
        for (id in panels) {
            for (node in root.findAccessibilityNodeInfosByViewId("com.google.android.youtube:id/$id")) {
                if (!node.isVisibleToUser) continue
                // 전환 중 캐시가 남아 있으면 현재 상태를 확인할 때까지 제스처 보류
                if (!node.refresh()) return "refresh_failed:$id"
                if (!node.isVisibleToUser) continue
                val bounds = Rect().also(node::getBoundsInScreen)
                if (!bounds.intersect(screen)) continue
                if (coversShorts(id, bounds.width(), bounds.height(), screen.width(), screen.height())) {
                    return "$id:${bounds.width()}x${bounds.height()}"
                }
            }
        }
        return null
    }

    fun pipRoot(): AccessibilityNodeInfo? {
        val window = service.windows.singleOrNull { it.isInPictureInPictureMode } ?: return null
        val root = window.root ?: return null
        if (root.packageName != "com.google.android.youtube") return null
        val pager = root.visible("reel_recycler") ?: return null
        if (pager.actionList.none { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD }) return null
        return root
    }

    fun tick(root: AccessibilityNodeInfo, seek: AccessibilityNodeInfo?, inPip: Boolean) {
        if (seek == null || !seek.isVisibleToUser ||
            seek.packageName != "com.google.android.youtube") return missing("seek")
        val time = ShortsTime.parse(seek.contentDescription, allowOverrun = true) ?: return missing("time")
        val pager = root.visible("reel_recycler") ?: return missing("pager")
        val area = Rect().also(pager::getBoundsInScreen)
        val screen = Rect().also(root::getBoundsInScreen)
        val bounds = Rect().also(seek::getBoundsInScreen)
        if (screen.isEmpty || !area.intersect(screen) || area.left < 0 || area.top < 0 ||
            area.height() < screen.height() * .70 ||
            bounds.centerY() < screen.top + screen.height() * .70 ||
            bounds.width() < screen.width() * .75 || root.visible("reel_time_bar") == null ||
            root.visible("reel_player_page_container") == null) return missing("layout")
        val request = detector.sample(SystemClock.elapsedRealtime(), time)
        log("shorts duration=${time.duration} position=${time.position} state=${detector.state}")
        lastTime = time
        if (!request) return
        log("shorts end_detected")
        val active = (if (inPip) pipRoot() else service.rootInActiveWindow) ?: run {
            log("shorts cancelled=no_window")
            return clear()
        }
        if (active != root || active.packageName != "com.google.android.youtube" ||
            active.window?.isInPictureInPictureMode != inPip) {
            log("shorts cancelled=window_changed")
            return clear()
        }
        val reason = obstruction(active)
        if (reason != null) {
            log("shorts cancelled=blocked reason=$reason")
            return clear()
        }
        if (active.visible("reel_recycler") != pager || active.visible("reel_time_bar") == null ||
            active.visible("reel_player_page_container") == null ||
            !seek.refresh() || !seek.isVisibleToUser ||
            ShortsTime.parse(seek.contentDescription, allowOverrun = true) != time) {
            log("shorts cancelled=recheck")
            return clear()
        }
        // PiP에서 화면 좌표를 사용하면 다른 앱이 조작될 수 있어 쇼츠 목록 자체에만 요청
        if (inPip) {
            val accepted = pager.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
            if (!accepted) clear()
            log("shorts pip request accepted=$accepted duration=${time.duration}")
            return
        }
        val path = Path().apply {
            moveTo(area.exactCenterX(), area.top + area.height() * .73f)
            lineTo(area.exactCenterX(), area.top + area.height() * .26f)
        }
        val swipe = GestureDescription.StrokeDescription(path, 0, 280)
        val gesture = GestureDescription.Builder().addStroke(swipe).build()
        val accepted = service.dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription) = log("shorts gesture=completed")
            override fun onCancelled(gestureDescription: GestureDescription) = log("shorts gesture=cancelled")
        }, null)
        if (!accepted) clear()
        log("shorts request accepted=$accepted duration=${time.duration}")
    }
}
