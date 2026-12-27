package com.smartscroll.probe

import android.app.Activity
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.WindowInsets
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.service.notification.NotificationListenerService

class SessionAccess : NotificationListenerService() {
    override fun onListenerConnected() { ProbeService.current?.refreshAccess() }
    override fun onListenerDisconnected() { ProbeService.current?.refreshAccess() }
}

class MainActivity : Activity() {
    private val ink = Color.parseColor("#102D3D")
    private val muted = Color.parseColor("#506672")
    private val teal = Color.parseColor("#006D62")
    private val mint = Color.parseColor("#7DF2D1")
    private lateinit var state: TextView
    private lateinit var hint: TextView
    private lateinit var toggle: Button
    private lateinit var auto: Button
    private lateinit var access: Button
    private lateinit var notification: Button
    private lateinit var youtube: TextView
    private lateinit var instagram: TextView

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun shape(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun LinearLayout.card(color: Int = Color.WHITE) = LinearLayout(context).also {
        it.orientation = LinearLayout.VERTICAL
        it.background = shape(color, 22)
        it.setPadding(dp(18), dp(16), dp(18), dp(16))
        addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
    }

    private fun LinearLayout.label(value: String, size: Int, color: Int, bold: Boolean = false) =
        TextView(context).also {
            it.text = value
            it.textSize = size.toFloat()
            it.setTextColor(color)
            if (bold) it.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            it.setPadding(0, dp(3), 0, dp(3))
            addView(it)
        }

    private fun LinearLayout.control(action: () -> Unit) = Button(context).also {
        it.isAllCaps = false
        it.textSize = 15f
        it.setTextColor(ink)
        it.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        it.setPadding(dp(14), dp(8), dp(14), dp(8))
        it.background = shape(Color.parseColor("#EFF5F5"), 14)
        it.setOnClickListener { _ -> action() }
        addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val panel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#F2F6F7"))
            addView(panel)
            setOnApplyWindowInsetsListener { _, insets ->
                @Suppress("DEPRECATION")
                val safe = insets.systemWindowInsets
                panel.setPadding(dp(18) + safe.left, dp(14) + safe.top,
                    dp(18) + safe.right, dp(22) + safe.bottom)
                insets
            }
        }
        panel.label("Smart Scroll Probe", 23, ink, true)
        panel.card(ink).apply {
            state = label("", 21, mint, true)
            hint = label("", 14, Color.WHITE)
            auto = control {
                ProbeService.current?.startReels()
                render()
            }.apply {
                setText(R.string.start_reels)
                gravity = Gravity.CENTER
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                background = shape(mint, 14)
            }
            toggle = control {
                val service = ProbeService.current
                if (service == null) startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                else service.setExperiment(!service.running)
                render()
            }.apply {
                gravity = Gravity.CENTER
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            }
        }
        panel.card().apply {
            label("권한 설정", 17, ink, true)
            access = control { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            notification = control { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            label("접근성으로 진행 바와 화면 변화를 확인합니다. 알림 접근은 미디어 재생 정보 조회에만 사용합니다.", 13, muted)
        }
        panel.card().apply {
            label("최근 관측", 17, ink, true)
            label("YouTube", 15, teal, true)
            youtube = label("", 14, muted)
            label("Instagram", 15, teal, true)
            instagram = label("", 14, muted)
            label("앱별 마지막 방문 기준입니다. 진행률 초기화에는 직접 탐색한 경우도 포함될 수 있습니다.", 12, muted)
        }
        panel.label("자동 넘김은 Instagram Reels에서만 동작합니다.", 12, muted)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        ProbeService.onChange = ::render
        render()
    }

    override fun onPause() {
        ProbeService.onChange = null
        super.onPause()
    }

    private fun render() {
        val service = ProbeService.current
        val allowed = getSystemService(NotificationManager::class.java)
            .isNotificationListenerAccessGranted(ComponentName(this, SessionAccess::class.java))
        val running = service?.running == true
        auto.visibility = if (service != null && !running) android.view.View.VISIBLE else android.view.View.GONE
        access.text = if (service == null) "접근성     ·     연결 필요    ›" else "접근성     ·     연결됨    ›"
        notification.text = if (allowed) "알림 접근     ·     허용됨    ›" else "알림 접근     ·     선택 사항    ›"
        state.text = when {
            service == null -> "접근성을 연결해 주세요"
            service.autoMode -> "Reels 자동 넘김 대기 중"
            running -> "관측 중"
            else -> "관측 준비 완료"
        }
        hint.text = when {
            service == null -> "설치된 앱에서 Smart Scroll Probe를 켜 주세요."
            running -> "Shorts 또는 Reels를 시청한 뒤 여기로 돌아오면 관측 결과를 볼 수 있어요."
            service.autoMode -> "Instagram에서 릴스를 열어 주세요. 앱을 나가면 자동 넘김이 중지됩니다."
            else -> "자동 넘김을 시작한 뒤 Instagram에서 릴스를 여세요. 관측만 할 때는 화면을 조작하지 않습니다."
        }
        toggle.text = when {
            service == null -> "접근성 설정 열기"
            running -> "중지"
            else -> "관측만 시작"
        }
        toggle.background = shape(Color.WHITE, 14)
        fun summary(pkg: String) = service?.observations?.get(pkg)?.summary() ?: "아직 관측한 화면이 없습니다."
        youtube.text = summary("com.google.android.youtube")
        instagram.text = summary("com.instagram.android")
    }
}
