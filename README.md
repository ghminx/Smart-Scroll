# Smart Scroll

Android 공식 앱에서 영상 진행률을 관측하고 Instagram Reels의 반복 재생 시 다음 영상으로 이동하는 개인용 실험 앱임. Android 10 이상을 대상으로 하며 앱 표시명은 Smart Scroll Probe임.

## 사용 방법

1. APK 설치 후 접근성 설정의 설치된 앱에서 Smart Scroll Probe를 활성화함.
2. **Reels 자동 넘김 시작**을 누르고 Instagram에서 릴스를 재생함. 알림 접근 권한은 자동 넘김에 필요하지 않음.
3. Instagram을 벗어나거나 화면을 끄면 활성화된 자동 넘김이 중지됨. 다음 사용 시 다시 시작함.
4. **관측만 시작**을 선택하면 Instagram 및 YouTube에서 진행 정보만 확인함. 미디어 세션 조사 시에만 알림 접근 허용이 필요함.

## 동작과 한계

- Instagram의 전용 릴스 화면과 진행 바를 확인하고 약 0.5초 간격으로 진행 값을 읽음. 정상 진행 후 끝에서 처음으로 돌아간 거리와 경과 시간이 일치하고 후속 증가가 확인되면 릴스 뷰어에 ACTION_SCROLL_FORWARD를 한 번 요청함.
- 진행 바가 없거나 3초 미만인 영상, 화면 구조가 다른 경우에는 이동하지 않음. 중복 방지를 위해 요청 후 다른 길이의 영상을 확인할 때까지 대기함. 다음 영상의 길이가 같거나 진행 바가 없으면 수동 전환이 필요할 수 있음.
- 사용자 탐색과 자연 반복의 완전한 구분, 광고·댓글·공유 화면 및 장시간 동작은 미검증임. YouTube Shorts는 관측 전용임.
- 인터넷 권한, 화면 캡처, 외부 서버 없이 동작함. 기술 정보는 기기 Logcat에 남으며 최근 관측 요약은 메모리에서만 유지함.

## 빌드 및 테스트

Android SDK 35, Build Tools 35.0.0, JDK 17 이상과 Gradle Wrapper를 사용함. SDK 경로는 ANDROID_HOME 또는 local.properties에 지정함.

```powershell
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb logcat -s SmartScrollProbe:I
```

## 실기기 관측

SM-S948N, Android 17, 한국어 환경에서 Instagram 460.0.0.45.74와 YouTube 21.51.370을 사용함.

- Reels의 scrubber에서 진행 값 44,492 → 174 → 676을 관측함. 15,719ms 영상에서는 반복 감지 후 자동 넘김이 실행되고 54,634ms 영상의 진행 값이 874 → 1,376으로 증가함.
- Shorts에서는 접근성 SeekBar의 범위가 비어 있고 미디어 세션의 재생 위치도 갱신되지 않아 자동 넘김을 적용하지 않음.
- 소수 영상에서 확인한 초기 결과이며 성공률이나 다른 기기에서의 호환성을 보장하지 않음.
- 최종 빌드에서 추가 제스처 권한 없이 17,408ms 영상의 반복을 감지하고 기본 접근성 스크롤 명령으로 31,631ms 영상에 진입함.
- 31,631ms 영상의 첫 실험에서 종료 직후 스크롤 이벤트로 감지가 초기화되어 1회 미탐함. 릴스 페이지 외 수직 이동 없는 스크롤 이벤트를 구분한 뒤 31,631 → 59,349 → 21,802ms 영상으로 연속 전환을 확인함. 기존 미탐 당시의 이벤트가 재현되지 않아 개선 효과는 추가 검증이 필요함.
