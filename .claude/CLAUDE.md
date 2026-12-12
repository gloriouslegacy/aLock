# aLock

자물쇠 아이콘을 누르면 제조사 잠금 타일(Unihertz)을 누르거나 홈 화면 빈 곳을 대신 두 번 터치하는 Android 앱. 화면은 제조사·런처의 기능이 끈다.

## 명령
- 빌드: `./gradlew :app:assembleDebug`
- 테스트: `./gradlew :app:testDebugUnitTest`
- 검사: `./gradlew :app:lintDebug`

## 규약
- Kotlin + 기본 View, minSdk 30, targetSdk 36, 패키지 `app.alock`
- 로그: RunLog(직접 구현) · 앱 내부 저장소 파일 · 회전 2MB×5 · 입력 거부 DEBUG → `docs/design/baseline.md`
- 파일 350줄에서 분할 검토, 상한 500줄, 함수 50줄
- 루트에 `gradle.properties` 를 만들지 않는다

## 금지
- 잠금 명령(`GLOBAL_ACTION_LOCK_SCREEN`), 기기 관리자 권한, `INTERNET` 권한
- 홈 화면 요소와 빠른 설정의 이름·글자를 저장·전송·기록하는 것
- 서명 키와 비밀번호를 레포에 넣는 것

## 문서
- 구조 `docs/structure.md` · 결정 `docs/design/baseline.md` · 화면 `docs/design/ui.md`
- 요구사항 `docs/requirements/alock.md` · 명세 `docs/spec/alock.md` · 로드맵 `docs/roadmap.md`
- 커밋·푸시, 릴리스, 검토, 다음 단계 → `docs/guides/run-policy.md`
