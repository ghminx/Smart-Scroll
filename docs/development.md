# 개발 환경 복원

1. JDK 17과 Android SDK Platform 35, Build Tools 35.0.0을 준비함. 실기기 연결 시 Platform Tools도 설치함.
2. 저장소를 복제한 뒤 SDK 경로를 환경 변수 `ANDROID_HOME` 또는 저장소 루트의 `local.properties`에 지정함. 예시 값은 `sdk.dir=C:/Android/Sdk`임.
3. Windows PowerShell에서 저장소에 포함된 Gradle Wrapper로 검증함. 첫 실행 시 Gradle과 의존성 다운로드를 위한 인터넷 연결이 필요할 수 있음.

```powershell
git clone https://github.com/ghminx/Smart-Scroll.git
cd Smart-Scroll
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug assembleRelease
```

릴리스 빌드 결과는 `app/build/outputs/apk/release/app-release-unsigned.apk`임. 기존 설치본을 업데이트하려면 버전 코드를 올리고 기존 서명 키로 APK에 서명해야 함. 키 저장소는 Git에 포함하지 않고 안전한 위치에 별도 백업함. 새로 생성한 개발용 키로는 기존 설치본을 업데이트할 수 없음.
