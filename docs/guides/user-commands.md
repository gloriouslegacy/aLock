# 사용자 할 일 (user-commands)
위에서부터 순서대로. 상태가 `대기` 인 첫 행이 지금 할 일.
| 순서 | 언제 | 할 일 | 명령 | 이유 | 상태 |
|---|---|---|---|---|---|
| 1 | 1단계 완료 뒤 | S10e 와 Titan 2 에서 시험 앱 확인, Titan 2 두 번 클릭 스위치 껐다 켜기 | — | 접근성 터치와 상태 값 확인 | 완료 |
| 2 | 3단계 완료 뒤 | Titan 2 에서 자물쇠 아이콘을 눌러 확인 | — | T2.6 | 완료 |
| 3 | 3단계 완료 뒤 | S10e 를 연결해 자물쇠를 누르면 안내가 뜨는지 확인 | — | F2 완료 기준 | 완료 |
| 4 | 지금 | 릴리스 서명 키를 만들어 `~/alock-release/` 에 보관하고 APK 에 서명, 키와 비밀번호를 따로 백업 | `keytool -genkeypair -keystore ~/alock-release/alock.jks -alias alock -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=aLock"` 뒤 `~/Android/Sdk/build-tools/36.0.0/apksigner sign --ks ~/alock-release/alock.jks --out ~/alock-release/alock-0.1.0.apk ~/work/aLock/app/build/outputs/apk/release/app-release-unsigned.apk` | 업데이트 설치에 같은 키가 필요 | 대기 |
| 5 | 릴리스 APK 뒤 | Titan 2 에 파일 앱으로 APK 를 설치해 '제한된 설정 허용' 안내 순서 확인 | — | F3 예외 | 대기 |
| 6 | 릴리스 전 | 기기에서 로그 내보내기로 파일이 나오고 비밀값이 없는지 확인 | — | 운영 로그 실기기 확인 | 대기 |
