# 구조 색인
상태: 확정 2026-12-07 · 결정과 이유는 `docs/design/baseline.md`

Gradle 모듈은 `:app` 하나. 아래는 `app/src/main/kotlin/app/alock/` 안의 패키지다.

| 패키지 | 역할 | 명세 | 의존 |
|---|---|---|---|
| `home` | 홈 화면 요소를 분류하고 빈 곳을 찾는다 | F1, V2 | 없음 |
| `lock` | 아이콘을 누르면 홈 이동·두 번 터치·결과 확인을 한다 | F2, F5 | `home`, `setup`, `log` |
| `guide` | 제조사별·런처별 안내 표 | F3 표, F4, V1, V3 | 없음 |
| `setup` | 폰 상태를 읽고 준비·안내 화면을 보여 준다 | F3, F5 | `guide`, `log` |
| `log` | 로그 파일과 내보내기 | F6 | 없음 |

- `AlockApp` 이 앱 시작 때 `lock` 과 `log` 를 준비한다
- 금지: `setup → lock`, `home`·`guide`·`log` 에서 다른 패키지로
- `prototype/` 은 버리는 목업이다. 제품 코드가 쓰지 않는다
