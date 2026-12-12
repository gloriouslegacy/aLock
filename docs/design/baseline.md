# 구조 기준선
상태: 확정      날짜: 2026-12-07

표시: `[실측]` 명령·파일로 확인 · `[추정]` 아직 확인 안 함 · `[모름]`

## 조건
- S1~S4, F1~F6: 화면 하나, 아이콘을 누르면 도는 짧은 순서 하나
- Q1·Q4: 잠금 명령·기기 관리자·인터넷 권한 없음, 홈 화면 글자를 남기지 않음
- Q3: 아이콘·위젯을 잘못 터치하지 않음 → 빈 곳 계산은 폰 없이 시험할 수 있어야 함
- V1 제조사, V2 런처 홈 구조, V3 안내할 런처가 늘어남
- C1 개인용 APK 먼저, C2 Kotlin + 기본 View, C7 minSdk 30
- 외부 I/O: 접근성 서비스(읽기·홈 이동·터치), 화면 꺼짐 방송, 시스템 설정 값·기본 런처, 설정 화면 열기, 로그 파일·공유

## 결정

### 1. 모듈과 의존 방향 — 지금 도입
Gradle 모듈은 `:app` 하나. 안을 패키지 다섯 개로 나눈다. 소스 위치는 `app/src/main/kotlin/app/alock/<패키지>/`.

```
lock  → home, setup, log
setup → guide, log
home, guide, log → 다른 패키지를 쓰지 않음
AlockApp(앱 시작) → lock, log
```
`setup → lock` 은 금지. 접근성 켜짐은 서비스 클래스가 아니라 자기 패키지 이름으로 확인하고, 실패 종류 타입은 `setup` 이 갖는다.

| 파일 | 무엇이 바뀔 때 수정되는가 | Android |
|---|---|---|
| `home/HomeElement.kt` | 요소 종류가 늘 때 | 없음 |
| `home/EmptySpot.kt` | 빈 곳을 고르는 규칙이 바뀔 때(F1) | 없음 |
| `home/HomeClassifier.kt` | 새 런처의 홈 구조를 지원할 때(V2) | 없음 |
| `lock/LockRun.kt` | 화면 끄기 순서·제한 시간이 바뀔 때(F2) | 없음 |
| `lock/HomeScreen.kt` | 그 순서가 폰에 시키는 일이 바뀔 때(인터페이스) | 없음 |
| `lock/TileRun.kt` | 타일로 끄는 순서·제한 시간이 바뀔 때(F7) | 없음 |
| `lock/TilePanel.kt` | 가림막·빠른 설정 패널·타일 찾는 법이 바뀔 때(F7) | 있음 |
| `lock/AlockService.kt` | 접근성 API 쓰는 법이 바뀔 때 | 있음 |
| `lock/LockActivity.kt` | 아이콘을 눌렀을 때의 갈림이 바뀔 때(F2·F5) | 있음 |
| `guide/MakerGuide.kt` | 제조사가 늘 때(V1) | 없음 |
| `guide/LauncherGuide.kt` | 안내할 런처가 늘 때(V3) | 없음 |
| `setup/SetupState.kt` | 상태 조합별 제목·버튼이 바뀔 때(F3 표, 실패 종류 포함) | 없음 |
| `setup/DeviceStatus.kt` | 폰 상태를 읽는 법이 바뀔 때 | 있음 |
| `setup/SettingsOpener.kt` | 설정 화면을 여는 순서가 바뀔 때 | 있음 |
| `setup/SetupActivity.kt` | 화면 모양이 바뀔 때 | 있음 |
| `log/RunLog.kt` | 로그 형식·회전이 바뀔 때 | 없음 |
| `log/LogExport.kt` | 내보내는 방법이 바뀔 때 | 있음 |
| `AlockApp.kt` | 앱 시작 때 할 일이 바뀔 때 | 있음 |

새 종류 하나를 더할 때 고치는 제품 파일: V1 1개, V2 1개, V3 1개(시험은 따로 1개씩).

### 2. I/O 경계와 인터페이스
- 지금 도입: `HomeScreen` 하나. `goHome()`, `read()`, `doubleTap(점)`, 화면 꺼짐 횟수. 실제는 `AlockService`, 시험은 가짜. F2 의 예외(T2.1~T2.5)를 폰 없이 시험하려고 둔다
- 시간: 순서는 코루틴 시험의 가상 시간으로, 로그 시각·실행 ID 는 함수 인자로. 시계 인터페이스는 만들지 않는다
- 설정 읽기·로그·설정 열기 인터페이스: 도입 조건 = 두 번째 구현체가 생기면. 그때까지 판단 함수가 값을 인자로 받는다
- 기다림: 서비스 연결 2초, 홈 2초, 화면 꺼짐 2초(명세 값). 자동 재시도 없음. 잘못 터치할 기회를 늘리지 않으려는 것
- 화면 꺼짐은 터치 **전에** 세기 시작한다. 터치 뒤에 시작하면 빠른 폰에서 놓친다

### 3. 도메인 타입과 데이터 소유권 — 지금 도입
- `HomeElement`(사각형·종류), `SpotResult`(점·빈 곳 없음·확인 실패 + 무시한 개수), `FailKind`(실패 종류 셋), `LockFeature`(켜짐·꺼짐·모름)
- `AlockService` 가 화면 요소를 글자 칸이 없는 타입으로 옮긴 뒤 넘긴다. 글자가 로그로 갈 길이 타입에서 끊긴다(Q4)
- 저장 데이터는 로그 파일뿐이고 `log` 가 갖는다. DB·환경설정 파일 없음. `allowBackup=false`
- 폰 상태는 화면이 돌아올 때마다 새로 읽는다. 실패 종류는 인텐트로만 넘기고 저장하지 않는다

### 4. 진입점 — 지금 도입
- `LockActivity`: 앱 목록의 유일한 아이콘, 투명. 준비 안 됨이면 `SetupActivity` 를 연다. 서비스가 연결될 때까지 떠 있다가 연결되면 닫는다. 먼저 닫으면 연결 실패 때 안내 화면을 못 열 수 있다
- `SetupActivity`: 길게 누르기 메뉴와 시스템 접근성 설정에서 연다. 설정 앱이 열어야 하므로 exported. 외부에서 온 값은 실패 종류 셋 중 하나일 때만 쓴다
- 기본 런처와 Nova·Lawnchair 를 보려면 매니페스트 `<queries>` 에 HOME 인텐트가 필요하다

### 5. 패턴·캐시·글
- 코루틴: 지금 도입. 기다림이 이어지는 순서를 위에서 아래로 쓰고 가상 시간으로 시험한다
- ViewModel·DI·AppCompat·Robolectric: 도입 안 함. 조건 = 화면이 둘 이상이 되거나 화면 시험을 자동으로 돌려야 할 때
- 캐시: 도입 안 함. 조건 = 홈 요소 읽기가 실기기에서 0.5초를 넘을 때
- 표에 있는 글은 Kotlin 표에 둔다(제조사 하나 = 파일 하나, 명세 글을 그대로 시험). 포기하는 것: 번역. 조건 = 두 번째 언어가 정해지면 `strings.xml` 로. 앱 이름·서비스 설명·메뉴 글은 처음부터 `strings.xml`

### 6. 빌드 — 지금 도입
- AGP 9.5.3(Kotlin 내장), Gradle 9.9.3. 이 조합이 로컬 캐시에 있고 이 컴퓨터의 다른 앱이 compileSdk 36 으로 쓴다 [실측]
- compileSdk 36, targetSdk 36, minSdk 30, 바이트코드 17
- `java` 는 17 이지만 `JAVA_HOME` 은 JDK 21 이라 Gradle 은 21 로 돈다 [실측]. Gradle 실행 JDK 는 묶지 않는다
- 라이브러리: `androidx.core:core:1.18.0`(로그 공유용 FileProvider), `kotlinx-coroutines-android:1.11.0`. 시험은 `junit:4.13.2`, `kotlinx-coroutines-test:1.11.0`. 모두 캐시에 있음 [실측]
- 빌드 파일은 `settings.gradle.kts` 와 `app/build.gradle.kts` 둘
- 루트 `gradle.properties` 는 만들지 않는다. 게이트의 루트 허용 목록에 없고 [실측], AGP 9 는 AndroidX 가 기본이다 [추정]. 빌드가 요구하면 사용자에게 `FABLE_ROOT_ALLOW` 추가를 요청한다

wrapper 는 캐시에 있는 Gradle 로 한 번 만들고 커밋한다. 실행 파일이 도는 것은 확인했다 [실측]. `settings.gradle.kts` 를 만든 뒤 레포 루트에서:
```
~/.gradle/wrapper/dists/gradle-9.9.3-bin/190gi9k6l4f1fob4sut7oct5/gradle-9.9.3/bin/gradle wrapper --gradle-version 9.9.3 --gradle-distribution-sha256-sum 4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b
```

### 7. 시험 앱 — 뼈대는 키우고 시험 화면은 버린다
- 남김: Gradle 뼈대, 매니페스트의 서비스 등록, `AlockService` 의 두 번 터치
- 버림: `app/src/debug/` 의 `SpikeActivity`(정해 둔 좌표 터치, 상태 값 표시). `adb shell am start` 로 열고 아이콘은 만들지 않는다. F2 가 끝나면 지운다
- 확인할 것(Titan 2, S10e 각각):
  1. 접근성 제스처 두 번 터치로 화면이 꺼지고 지문으로 풀림. 10번 중 10번. **한 기기라도 깨지면 멈추고 반환**
  2. 기능을 켜고 끌 때 앱이 읽은 상태 값이 1·0 으로 바뀜. 깨진 기기는 `읽지 않음`
  3. 홈으로 간 지 1초·4초 뒤 서비스가 안내 화면을 바로 열 수 있음. Android 는 홈을 누른 직후 다른 앱의 화면 열기를 늦추거나 막을 수 있다 [추정]. 막히면 F2 의 실패 안내 방법을 다시 정한다
  4. 화면이 꺼지는 순간 제스처 결과가 완료인지 취소인지. 취소로 오면 "꺼짐이 먼저면 성공" 을 명세에 더한다
- 2번은 `adb install` 로 깐 APK 로 한다. 시험 전용(testOnly) 표시가 있는 APK 는 읽기 제한을 받지 않아 결과가 틀린다 [실측: S10e 프레임워크]

### 8. 패키지 이름
`app.alock` (applicationId 와 namespace 같게). 공개하면 바꿀 수 없고, 그 전에 바꾸면 새 앱으로 깔려 접근성 권한을 다시 켜야 한다. 스토어에 같은 이름이 있는지는 [모름].

## 근거
- 모듈 하나: 혼자 만드는 1,100줄 안팎(명세 배치 합계)의 앱이다. 폰 없이 하는 시험은 `:app` 의 JVM 단위 시험으로 된다
- 패키지 다섯: V1·V3(안내 자료), V2(홈 구조), 접근성, 화면, 로그는 바뀌는 이유가 다르다
- targetSdk 36:
  - S10e(API 31) 프레임워크에서 `double_tap_to_sleep` 과 `double_tap_to_wake` 는 둘 다 앱이 읽을 수 있고 targetSdk 상한이 없다 [실측]. targetSdk 를 낮춰도 S10e 에서 얻는 것이 없다
  - 이 제한 장치에는 키마다 targetSdk 상한을 둘 수 있다 [실측]. Titan 2(API 36)의 `double_tap_to_wake` 에 상한이 있는지는 [모름]. 시험 앱에서 거부되면 낮추지 않고 `읽지 않음` 으로 둔다. 안내 한 줄보다 targetSdk 를 묶는 값이 크다
  - 공개하게 되면 스토어가 최신에 가까운 targetSdk 를 요구한다 [추정]
  - 치르는 것: 화면이 상태 줄·내비게이션 줄 밑까지 그려지므로 `SetupActivity` 가 여백을 직접 준다
- S10e 에서 지금 `double_tap_to_sleep=0`, `double_tap_to_wake=1` 이다 [실측]. 둘은 다른 값이고, 이름대로면 `wake` 는 화면 **켜기** 설정이다. Titan 2 의 후보가 바로 이 `wake` 라서 다른 기능의 값일 위험이 크다

## 검토한 대안
| 안 | 얻는 것 | 포기하는 것 | 판단 |
|---|---|---|---|
| A. `:app` 하나 + 패키지 다섯 (권장) | 빌드 파일·안내 파일이 하나씩. 시험 앱이 그대로 자람 | 경계를 컴파일러가 막지 않음 → 경계 시험으로 막음 | 채택 |
| B. `:core`(순수 Kotlin) + `:app` | `home`·`guide`·`LockRun` 에 Android 가 섞이면 컴파일이 안 됨. 시험이 조금 빠름 | 빌드 파일·플러그인·안내 파일이 하나씩 더. F2 작업마다 두 모듈을 오감 | 조건부: 계산 코드를 다른 앱도 쓰게 되거나 경계 시험이 두 번 이상 깨지면 |
| C. 패키지도 나누지 않음 | 처음이 가장 빠름 | 파일 16개가 한 폴더에 섞여 런처·제조사를 더할 때 고칠 곳을 찾기 어려움 | 안 함 |

A 에서 B 로는 Android 없는 파일을 옮기면 되므로 되돌리기 쉽다.

부분 대안
- 시험 앱을 통째로 버림: 깨끗하게 시작하지만 서비스 등록과 권한 켜기를 두 번 한다. 안 함
- 코루틴 대신 Handler: 라이브러리가 하나 줄지만 기다림이 콜백으로 흩어지고 시간 시험이 어렵다. 안 함
- 로그에 `java.util.logging.FileHandler`: 회전이 들어 있지만 앱이 강제 종료되면 남은 잠금 파일 때문에 다른 이름으로 쓸 수 있다 [추정]. 직접 만든다(약 100줄)

## 결과

### 구현 규칙
- 줄 수: 파일 350줄에서 나눌지 검토, 500줄 상한. 함수 50줄. 모든 패키지가 명세 예산(최대 360줄, 화면 F3+F5) 안이면 파일은 350줄을 넘지 않을 것으로 본다 [추정]
- 명령: 빌드 `./gradlew :app:assembleDebug` · 시험 `./gradlew :app:testDebugUnitTest` · 검사 `./gradlew :app:lintDebug`
- 안내 파일: `FABLE_REQUIRE_FOLDER_MD` 는 전역 기본값(켬) 그대로. `app/CLAUDE.md` 한 장이 하위 전부를 덮는다. 패키지마다 두면 구조 점검에서 위반이다 [실측]

### 로그(F6)
- 라이브러리: 직접 만든 `RunLog` · 위치 `filesDir/logs/` · 회전 2MB×5 · 릴리스 INFO, 디버그 DEBUG
- 한 줄: `시각 레벨 run=<4자리 16진수> 이벤트 key=value`. 줄마다 바로 쓴다
- 상관 ID: 아이콘을 누를 때마다 실행 ID 하나. 실패해서 안내 화면을 열면 같은 ID 를 넘긴다
- 입력 거부 레벨: DEBUG(무시한 요소, 처리 중 재누름). 준비 안 됨·`빈 곳 없음` 은 INFO, `확인 실패`(이유 포함)·`꺼지지 않음` 은 WARN, 처리 안 된 예외는 ERROR
- 측정: 단계별 걸린 ms(연결·홈·멈춤 확인·빈 곳 계산·다시 읽기·꺼짐)를 결과 줄에

### 승인받을 자동 검사
1. Android lint(AGP 에 들어 있음), 오류가 있으면 실패
2. 경계 시험 `BoundaryTest`(라이브러리 없는 JUnit 시험 하나)
   - 위 표의 "Android 없음" 파일에 `android.`·`androidx.` import 가 없음
   - `setup` 이 `lock` 을 import 하지 않음
   - 앱 코드·매니페스트에 `GLOBAL_ACTION_LOCK_SCREEN`·기기 관리자·`INTERNET` 이 없음(F2 완료 기준)
   - LAUNCHER 진입점이 하나(T5.2)

ktlint·detekt 는 도입 안 함. 조건 = 함께 만드는 사람이 생기면.

### 되돌리기 어려운 것
- 패키지 이름(공개 뒤), 릴리스 서명 키. 키를 잃거나 바꾸면 앱을 지우고 다시 깔아야 한다. 키는 레포 밖에 두고 첫 릴리스 APK 전에 사용자가 만든다. 그 전에는 디버그 서명을 쓴다
