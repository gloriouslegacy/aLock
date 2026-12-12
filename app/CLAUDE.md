# app/
역할: aLock 앱 전체. 자물쇠 아이콘을 누르면 제조사 잠금 타일을 누르거나 홈 화면 빈 곳을 두 번 터치한다
공개 진입점: LockActivity(아이콘), SetupActivity(길게 누르기·접근성 설정), AlockService(시스템)
소스: src/main/kotlin/app/alock/<패키지>/ · 시험: src/test/kotlin/app/alock/<패키지>/
의존: lock → home·setup·log / setup → guide·log / home·guide·log → 없음 · 금지: setup → lock

| 패키지 | 무엇이 바뀔 때 수정되는가 |
|---|---|
| home | 빈 곳 규칙(EmptySpot), 새 런처의 홈 구조(HomeClassifier) |
| lock | 두 번 터치 순서(LockRun), 타일 순서(TileRun), 가림막·패널·타일 찾기(TilePanel), 접근성 API 사용(AlockService) |
| guide | 제조사 추가(MakerGuide), 안내할 런처 추가(LauncherGuide) |
| setup | 상태별 제목·버튼(SetupState), 상태 읽기(DeviceStatus), 화면 모양 |
| log | 로그 형식·회전(RunLog), 내보내기(LogExport) |

빌드: ./gradlew :app:assembleDebug
테스트: ./gradlew :app:testDebugUnitTest
규칙:
- home, guide, LockRun, TileRun, HomeScreen, SetupState, RunLog 는 android·androidx 를 import 하지 않는다
- GLOBAL_ACTION_LOCK_SCREEN, 기기 관리자, INTERNET 권한을 쓰지 않는다
- 화면 요소의 글자·설명(text, contentDescription)은 읽지 않는다. 예외는 TilePanel 이 타일 이름과 비교하는 한 곳. 클래스 이름과 id 는 분류에만 쓰고 기록하지 않는다
- 화면 꺼짐은 터치 전에 세기 시작한다. 자동으로 다시 터치하지 않는다. 타일도 한 번만 누른다
- 가림막은 어느 끝에서도 남기지 않는다
- 앱 목록 아이콘은 LockActivity 하나
- 로그는 AlockApp 이 아니라 HasRunLog 로 얻는다
- 상태 값 읽기는 adb install 로 깐 APK 로 확인한다(testOnly APK 는 결과가 틀림)
ADR: docs/design/baseline.md · 화면: docs/design/ui.md
