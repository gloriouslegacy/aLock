# aLock 설치 가이드

**컴퓨터에서 USB 로 설치한다.** 폰의 파일 앱으로 설치하면 Play 프로텍트가 막는다(2026-12-07 Titan 2 에서 확인, "기기 보호를 위해 앱 차단됨", 무시하고 설치하는 버튼 없음).

막는 이유: 한국에서는 파일 앱·브라우저·메신저로 설치하는 앱이 민감한 권한을 쓰면 Play 프로텍트가 차단한다([Google 설명](https://blog.google/intl/ko-kr/products/android-play-hardware/enhanced-fraud-protection-kr/)). aLock 은 접근성 권한을 쓴다 [추정: 차단 화면에는 "민감한 정보에 대한 액세스 권한"이라고만 나옴]. Play 프로텍트는 끄지 않는다.

## 1. 폰 준비
1. 설정 → 휴대전화 정보 → **빌드 번호**를 7번 눌러 개발자 옵션을 켠다(삼성은 휴대전화 정보 → 소프트웨어 정보)
2. 개발자 옵션에서 **USB 디버깅**을 켠다
3. 케이블로 연결하고 폰에 뜨는 "USB 디버깅을 허용하시겠습니까?"에서 **허용**을 누른다
4. 컴퓨터에서 `adb devices` 를 실행해 폰 옆에 `device` 가 나오는지 본다

`no permissions` 가 나오면 udev 규칙에 제조사 번호를 추가한다(Titan 2 `0e8d`, 삼성 `04e8`).

## 2. 설치
```
adb install --no-incremental ~/alock-release/alock-0.1.0.apk
```
- 폰이 두 대 연결돼 있으면 `adb -s <번호> install …` 로 고른다. 번호는 `adb devices` 에 나온다
- `INSTALL_FAILED_UPDATE_INCOMPATIBLE` 이 나오면 다른 키로 서명한 앱(시험판 등)이 깔려 있는 것이다. `adb uninstall app.alock` 으로 지우고 다시 설치한다. 앱의 로그와 접근성 권한도 지워진다

## 3. 설치 뒤 설정
| 폰 | 할 일 |
|---|---|
| Titan 2 | 설정 → 디스플레이에서 두 번 클릭 기능을 켠다 → aLock 자물쇠를 누른다 → **접근성 설정 열기** → aLock 을 켠다(바로가기는 켜지 않아도 됨) |
| 삼성(기본 홈 화면) | "두 번 눌러 화면 끄기"만 켠다. 접근성 권한은 필요 없다. 자물쇠를 누르면 빈 곳을 직접 두 번 터치하라는 안내가 나온다 |

- Titan 2 는 빠른 설정의 자물쇠 타일을 빼지 않는다(0.1.2 부터 이 타일로 끈다). 빼도 두 번 터치로 꺼지지만 약 0.4초가 2.4초로 늘어난다
- 접근성을 켤 때 "제한된 설정"으로 막히면 설정 → 앱 → aLock → **⋮ → 제한된 설정 허용**을 누르고 다시 켠다
- 설정이 끝나면 USB 디버깅은 꺼도 된다. 접근성 권한은 켜 둔다

## 4. 새 판 만들기
1. `app/build.gradle.kts` 의 `versionCode` 를 1 올리고 `versionName` 을 바꾼다
2. 레포 폴더에서 빌드한다
   ```
   ./gradlew :app:assembleRelease
   ```
3. 서명한다. `<판>` 은 새 `versionName` 이고, 키 비밀번호를 입력한다
   ```
   ~/Android/Sdk/build-tools/36.0.0/apksigner sign --ks ~/alock-release/alock.jks --out ~/alock-release/alock-<판>.apk app/build/outputs/apk/release/app-release-unsigned.apk
   ```
4. 앱을 지우지 않고 덮어 설치한다
   ```
   adb install -r --no-incremental ~/alock-release/alock-<판>.apk
   ```

서명 키 `~/alock-release/alock.jks` 와 비밀번호는 레포에 넣지 않고 다른 곳에도 백업한다. 하나라도 잃으면 앱을 지우고 새 키로 다시 설치해야 한다.

키가 없는 경우에만 새로 만든다:
```
mkdir -p -m 700 ~/alock-release
keytool -genkeypair -keystore ~/alock-release/alock.jks -alias alock -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=aLock"
```
