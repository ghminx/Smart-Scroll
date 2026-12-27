package com.smartscroll.probe

import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageButton
import kotlin.math.abs
import kotlin.math.roundToInt

class FloatingControl(private val service: ProbeService) {
    private val window = service.getSystemService(WindowManager::class.java)
    private val prefs = service.getSharedPreferences("reels", 0)
    private val slop = ViewConfiguration.get(service).scaledTouchSlop
    private val params = WindowManager.LayoutParams().apply {
        type = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        format = PixelFormat.TRANSLUCENT
        // rawX와 같은 물리적 좌측 원점 사용
        @Suppress("RtlHardcoded")
        gravity = Gravity.TOP or Gravity.LEFT
        title = "Smart Scroll"
    }
    private var button: ImageButton? = null
    private var active = false
    private var width = 0
    private var height = 0

    fun hide() {
        button?.let { window.removeViewImmediate(it) }
        button = null
    }

    fun show(enabled: Boolean, w: Int, h: Int) {
        if (button != null && active == enabled && w == width && h == height) return
        hide()
        active = enabled
        width = w
        height = h
        val density = service.resources.displayMetrics.density
        val size = (prefs.getInt("size", 48) * density).roundToInt()
        val edge = (12 * density).roundToInt()
        val xRange = (w - size - edge * 2).coerceAtLeast(1)
        val yRange = (h - size - edge * 2).coerceAtLeast(1)
        params.width = size
        params.height = size
        params.x = edge + (xRange * prefs.getFloat("x", 0f)).roundToInt()
        params.y = edge + (yRange * prefs.getFloat("y", .35f)).roundToInt()
        val view = ImageButton(service).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(service.getColor(R.color.brand_navy))
            }
            alpha = prefs.getInt("opacity", 80) / 100f
            setImageResource(if (enabled) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
            setColorFilter(service.getColor(android.R.color.white))
            contentDescription = if (enabled) "자동 넘김 중지" else "자동 넘김 시작"
            setOnClickListener { service.setEnabled(!service.running) }
        }
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        // 드래그가 아닌 탭은 기본 ImageButton의 performClick으로 전달
        @Suppress("ClickableViewAccessibility")
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = params.x
                    startY = params.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (abs(dx) > slop || abs(dy) > slop) moved = true
                    if (moved) {
                        params.x = (startX + dx.roundToInt()).coerceIn(edge, edge + xRange)
                        params.y = (startY + dy.roundToInt()).coerceIn(edge, edge + yRange)
                        window.updateViewLayout(v, params)
                    }
                }
                MotionEvent.ACTION_UP -> if (moved) {
                    prefs.edit().putFloat("x", (params.x - edge).toFloat() / xRange)
                        .putFloat("y", (params.y - edge).toFloat() / yRange).apply()
                } else v.performClick()
            }
            true
        }
        window.addView(view, params)
        button = view
    }
}
