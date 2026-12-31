package com.smartscroll.probe

// 패널의 화면 내 교차 영역 기준으로 접힌 패널이나 남은 경계선 제외
internal fun coversShorts(id: String, width: Int, height: Int, screenWidth: Int, screenHeight: Int): Boolean {
    if (screenWidth <= 0 || screenHeight <= 0) return true
    if (width <= 0 || height <= 0) return false
    return when (id) {
        "app_engagement_panel", "engagement_panel_content" ->
            width >= screenWidth * .20 && height >= screenHeight * .08
        else -> true
    }
}
