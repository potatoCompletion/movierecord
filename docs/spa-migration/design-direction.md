# Murabel React SPA 디자인 방향 제안

작성일 2026-12-08. 근거 자료: `docs/images/*.png` 7장, `DESIGN.md`(2026-10-02 정적 분석), `backend/src/main/resources/static/css/colors_and_type.css`, `backend/src/main/resources/templates/**`, `.design-sync/previews/*.prompt.md`, `.design-sync/conventions.md`, 그리고 `origin/master` 의 PR #14(영화관별 예매하기 드롭다운, `fd67d82`·`1e01009`). 저장소 파일은 수정하지 않았다.

> 표기: **확인 필요** 는 라이선스·브라우저 지원·라이브러리 동작 중 이 문서 작성 시점에 직접 검증하지 못한 항목이다. 수치(hex, px)는 제안값이며 구현 시 대비 검사기로 재확인한다.

---

## 0. 한 줄 요약

**"영사실(Projection Room)"** — 화면은 잉크빛 남보라 어둠이고, 빛은 포스터에서 나온다. 금색은 "내가 남긴 흔적"(내 별점, 현재 위치, 저장)에만 켜지는 마키 전구다. 감상 기록은 카드가 아니라 **반쪽 티켓(스텁)** 이라는 실체를 갖는다. 대담함은 티켓 스텁 한 곳에 쓰고 나머지는 조용히 둔다.

---

## 1. 현재 UI 비평

### 1-1. 유지할 것 (브랜드 연속성)

| 요소 | 근거 | 새 디자인에서 |
|---|---|---|
| 잉크빛 남보라 배경 `#0c0b18` | 모든 스크린샷의 기본 바탕. 순흑(#0B0B0B)이 아니라 푸른 기가 있는 어둠이라 포스터 색이 탁해지지 않는다 | `--ink-1` 로 그대로 승계 |
| 크림 텍스트 `#f0ebe0` | "스크린에 비친 빛" 같은 따뜻한 흰색 | `--screen` 으로 승계(미세 조정) |
| 골드 `#e8b84b` (마키 조명) | 가장 많이 쓰인 토큰(58회). 브랜드 인지의 핵심 | 유지하되 **쓰임을 좁힌다**(아래 1-2) |
| 포스터 톤으로 물드는 홈 히어로 | home.png: 배트맨 비긴즈 백드롭의 주황·갈색이 화면 전체 분위기를 만든다. 현재 UI에서 가장 좋은 순간 | 상세·기록 화면까지 확장하는 시스템으로 승격 |
| 감정 = 색 매핑 6종 | 칩·배지·도넛이 같은 색을 공유한다는 개념 자체는 옳다 | 개념 유지, 팔레트는 재조정 |
| 0.5 단위 별점 | 기록의 핵심 데이터 | 유지, 입력 방식만 개선 |
| 친근한 `-요` 체 한국어 카피 | "다시 돌아오셨군요", "방금 본 영화의 첫 한 줄을 남겨보세요" | 유지. 단 버튼 문구는 동작을 정확히 말하도록 정리 |
| 무라벨 로고(필름·바코드 글리프 + 한글 워드마크) | 모든 화면 좌상단 | 유지. 단 검은 사각 박스째로 쓰지 않는다(아래) |

### 1-2. 템플릿처럼 읽히거나 약한 것

**홈 (home.png, boxoffice.png)**
- 히어로 제목 "배트맨 비긴즈"가 약 24px로, 그 아래 줄거리 문단(4줄)보다 시각적 무게가 작다. 작품명이 주인공이어야 하는 자리에서 위계가 뒤집혀 있다.
- "오늘의 무라벨 스포트라이트" 앞의 가로줄 + 자간 넓힌 골드 eyebrow, "TMDB 평점 / ROTTEN TOMATOES" 대문자 라벨, "DAILY RANK · 9월 15일", "In Theaters Now", "Coming Soon", "Recent Records" 같은 **영문 eyebrow 가 모든 한국어 제목 위에 반복**된다. 한국어 서비스에서 영문 대문자 라벨은 정보가 아니라 장식이고, 생성형 템플릿의 대표적인 흔적이다.
- "더 알아보기 →" 아웃라인 버튼: 화살표를 붙인 범용 CTA. 무엇을 하는지(상세 보기)를 말하지 않는다.
- 포스터에 이중 테두리 프레임(바깥 골드 hairline + 안쪽 여백)이 있어 포스터가 "액자 속 썸네일"처럼 작아 보인다.
- 박스오피스 레일: 순위 숫자(3, 4, 5…)가 작은 세리프 골드로 관객수 옆에 붙어 있어, TOP 10 이라는 콘텐츠의 본질(순위)이 가장 약하게 표현된다. 좌우 끝의 포스터가 잘린 채 반투명으로 남는 엣지 처리도 의도보다 "덜 로드된" 느낌을 준다.

**헤더 (전 화면)**
- 로고가 검은 정사각형 박스째로 남보라 헤더 위에 놓여 "붙여넣은 이미지" 처럼 보인다(배경색 불일치). 투명 배경 SVG 로고 필요 — 원본 벡터 존재 여부 **확인 필요**.
- 로그인 상태 헤더에 "관리자(닉네임) · 마이페이지 · 관리자 페이지 · 로그아웃"이 같은 무게로 나열되어, 닉네임과 메뉴 구분이 안 된다(record-form.png, mypage.png).

**감상평 목록 (record-list.png)**
- 4열 가로형 카드 14장이 크기·간격·그림자·모서리가 모두 같은 "SaaS 카드 키트". 위계가 없다.
- 가로형이라 제목 영역이 좁아 "악마는 프라다를 입…", "쥬라기 월드: 새로…" 처럼 한국어 제목이 잘린다.
- 모든 카드에 "by 관리자"가 반복된다. "내 감상평" 필터에서는 무의미한 정보.
- 포스터 위 "★ 2.0" 배지와 채도 높은 감정 pill 이 포스터 자체의 색과 경쟁한다.

**기록 작성 (record-form.png)**
- 9개 필드가 같은 모양으로 세로로 쌓인 관리자 폼이다. 사용자가 가장 먼저 하고 싶은 일(별점, 감정)이 맨 아래에 있고, 제목·포스터·감상일 같은 메타데이터가 위를 차지한다.
- 포스터 미리보기가 좌측 정렬 작은 썸네일로 떠 있어, "이 영화를 기록한다"는 감각이 없다.
- 네이티브 date input 의 "연도-월-일" placeholder 그대로 노출.
- 폼 라벨이 대문자 마이크로 라벨 스타일(`--fs-label` 0.72rem, 0.09em 자간)인데, 한글에는 대소문자가 없어 그냥 작고 흐린 글씨가 된다.

**마이페이지 (mypage.png)**
- 통계 카드 4장 오른쪽 위의 흐릿한 원형 glow 는 정보가 없는 장식이다.
- 월별 막대: 0건인 달도 얇은 골드 막대로 그려져 "1건"처럼 보이고, 골드 그라디언트 막대는 차트 라이브러리 기본값처럼 읽힌다.
- 감정 도넛과 범례 숫자 사이가 화면 폭만큼 벌어져(라벨 x≈460, 숫자 x≈1175) 읽기 위해 눈이 가로로 왕복해야 한다.
- 사이드 내비게이션에서 "내 정보 / 수정", "로그 / 아웃", "관리자 / 페이지" 처럼 한국어 단어가 중간에서 줄바꿈된다 — `word-break: keep-all` 누락 + 사이드바 폭 부족(버그).

**로그인 (login.png)**
- 골드 그라디언트 버튼 + 골드 glow 그림자, 중앙 카드 + 방사형 비네팅, 로고 아래 필름 구멍 점선. 구성 요소 각각은 무난하지만 조합이 범용 로그인 템플릿이다.

**관리자 (admin.png)**
- 모든 행에 채도 높은 빨간 "탈퇴" 버튼이 있어 화면에서 가장 큰 시각 신호가 파괴적 동작이다. (스크린샷에는 마스킹된 회원 정보가 있으므로 이 문서에서는 내용을 옮기지 않는다.)

**타이포 이력에 대한 메모**
- record-form/mypage/list/login 스크린샷의 제목은 세리프로 보이는데, 커밋 `a330ca5` 이전 토큰이 `'Playfair Display', Georgia, 'Noto Serif KR', serif` 였기 때문이다. Playfair 에는 한글이 없어 한글 제목은 **의도치 않게** Noto Serif KR 또는 시스템 명조로 폴백됐다. 이후 Pretendard 단일 서체로 교체됐다(home.png 가 그 결과). 즉 "세리프가 실패했다"가 아니라 "한글이 없는 세리프를 썼다"가 문제였다. 이번 제안은 한글 세리프를 의도된 역할에만 다시 쓴다.

### 1-3. 시스템 부채 (DESIGN.md 요약)

- 0.70–0.95rem 사이에 글자 크기 토큰 10단계 — 눈으로 구분되지 않는 단계가 대부분. 1.2rem 이상 대형 단계는 3개뿐이라 큰 제목은 리터럴.
- 간격 값 약 60종, `--space-*`·`--shadow-*`·`--grad-*`·`--dur-*` 토큰은 정의만 있고 사용 0회.
- 별점 표현 7가지, 별 색도 `--accent` 와 IMDb 노랑 `#f5c518` 혼재.
- 에러 빨강 4종(`#e05252`/`#ff7575`/`#ff8585`/rgba), 반투명 표면이 크림 알파와 순백 알파 두 체계로 혼재.
- `--emo-tense: #d97757` 은 생성형 디자인에서 흔한 테라코타 값이고, `--emo-scary` 는 `--danger` 와 같은 값이라 "공포" 칩과 "삭제" 버튼이 같은 색이다.
- `prefers-reduced-motion` 대응이 CSS 에 없음(홈 히어로 JS 와 PR #14 예매 드롭다운만 대응).

React 재작성은 이 부채를 한 번에 정리할 기회다. 아래 토큰은 위 사용 빈도 상위값을 흡수하도록 설계했다.

---

## 2. 비주얼 방향: "영사실"

### 2-1. 개념

영화 기록 서비스의 사용자는 두 가지 일을 한다: **볼 영화를 찾는 것**(홈, 검색, 상세, 예매)과 **본 영화를 남기는 것**(기록, 목록, 통계). 앞의 것은 극장 로비, 뒤의 것은 지갑 속 티켓 스텁에 가깝다.

1. **어둠은 브랜드, 빛은 콘텐츠.** 배경은 잉크빛 남보라로 고정하고, 화면의 색은 포스터에서 추출한 ambient 색이 만든다. 상세 페이지마다 다른 빛이 돈다 — 영사기가 다른 필름을 걸었을 때처럼.
2. **금색은 '내 흔적'에만.** 현재는 금색이 CTA, 활성 탭, 별, 포커스, eyebrow, 테두리, 랭크, 그라디언트에 모두 쓰인다. 새 규칙: 금색 = 사용자가 직접 한 것(내 별점, 선택된 항목, 현재 위치, 저장 확인, 주 행동 1개). TMDB·IMDb 같은 남의 평점은 금색을 쓰지 않는다.
3. **기록은 티켓 스텁이다.** 감상 기록은 목록 카드가 아니라 절취선과 반원 노치가 있는 반쪽 티켓으로 그린다. 스텁의 종이색은 그 기록의 대표 감정색이 살짝 섞인 색이다 — 극장 티켓이 분홍·하늘·노랑 종이로 나오던 것처럼. 이것이 이 서비스의 "기억에 남는 하나"다.
4. **두 개의 목소리.** 정보와 조작은 고딕(Pretendard), 사용자의 말과 작품의 이름은 명조(한글 세리프). 같은 화면에서도 "시스템이 하는 말"과 "내가 쓴 말"이 서체로 구분된다.

### 2-2. 계획 점검 — 기본값으로 흐른 부분과 수정 내용

| 처음 떠오른 안 | 왜 기본값인가 | 수정 |
|---|---|---|
| 거의 검정 배경 + 금색 단일 포인트 (현행 유지) | 생성형 다크 UI 의 전형. 어느 영화 서비스에 써도 같은 결과 | 금색의 쓰임을 "내 흔적"으로 좁히고, 화면 색의 주도권을 포스터 ambient 로 넘김 |
| 기록 카드를 크림 종이 카드로 | 크림 배경 + 세리프 조합은 또 다른 전형 | 종이색은 스텁 한 오브젝트에만, 그것도 감정색을 섞어 기록마다 다르게. 페이지 바탕은 계속 어둠 |
| 섹션마다 영문 eyebrow + 한국어 제목 | 템플릿 크롬 | eyebrow 전부 제거. 필요한 맥락(예: "전일 기준")은 제목 옆 보조 텍스트로 |
| 카드 hover 시 위로 뜨며 그림자 | 모든 카드에 같은 hover = 생성형 흔적 | 포스터는 빛(밝기·림 라이트)으로만 반응. 움직임은 행동에 대한 대답(저장, 열기)에만 |
| 메타 정보를 `A · B · C` 로 나열 | 템플릿 크롬 | 연도·러닝타임·장르를 정의 목록/열로 배치하거나 의미 단위로 분리 |

### 2-3. 테마 정책

**다크 단일 테마**를 유지한다. 근거: (1) 극장이라는 맥락과 포스터 색 재현, (2) 브랜드 연속성(현행 다크 단일), (3) 포스터 ambient 시스템은 어두운 바탕에서만 텍스트 대비를 보장하기 쉽다. 다만 토큰을 primitive → semantic 2층으로 나눠 두어, 나중에 라이트 테마(예: 기록 상세를 "종이" 모드로 읽기)를 추가할 때 semantic 층만 바꾸면 되게 한다. 지금 라이트 테마를 만들 근거는 약하다.

### 2-4. 팔레트 (CSS custom properties)

```css
:root {
  color-scheme: dark;

  /* ── Primitive: ink (배경 계열, 기존 --bg 계승) ───────── */
  --ink-0: #08070f;   /* 히어로 비네팅 바닥 전용 */
  --ink-1: #0c0b18;   /* = 기존 --bg */
  --ink-2: #13121f;
  --ink-3: #1a1828;
  --ink-4: #232036;
  --ink-5: #2e2a45;

  /* ── Primitive: screen / marquee / paper ─────────────── */
  --screen: #efe9dc;          /* 크림 텍스트, 기존 #f0ebe0 미세 조정 */
  --marquee-300: #f4cf73;
  --marquee-400: #e8b84b;     /* = 기존 --accent */
  --marquee-600: #b8872a;
  --marquee-ink: #1b1405;     /* 금색 위 글자 (기존 리터럴 #0e0b1a 대체) */
  --paper: #e7dfcc;           /* 티켓 스텁 종이 — 스텁에서만 사용 */
  --paper-ink: #201c2c;       /* 스텁 위 글자 */

  /* ── Semantic: surface ───────────────────────────────── */
  --color-bg: var(--ink-1);
  --color-bg-sunken: var(--ink-0);
  --color-surface: var(--ink-2);          /* 패널, 입력 */
  --color-surface-raised: var(--ink-3);   /* 카드, 드롭다운 */
  --color-surface-overlay: var(--ink-4);  /* 다이얼로그, 시트 */
  --color-scrim: rgb(8 7 15 / 0.72);      /* 모달 뒤 (기존 오버레이 리터럴 10종 흡수) */

  /* ── Semantic: text (크림 알파 한 체계로 통일, 순백 알파 폐기) ── */
  --color-text: var(--screen);
  --color-text-secondary: rgb(239 233 220 / 0.70);
  --color-text-tertiary: rgb(239 233 220 / 0.54);  /* ink-1 위 약 4.6:1 — 구현 시 재검증 */
  --color-text-disabled: rgb(239 233 220 / 0.30);  /* 비활성 전용, 정보 텍스트 금지 */

  /* ── Semantic: line ──────────────────────────────────── */
  --color-line: rgb(239 233 220 / 0.08);
  --color-line-strong: rgb(239 233 220 / 0.16);
  --color-rim: rgb(255 255 255 / 0.06);   /* 표면 위쪽 1px 하이라이트 */

  /* ── Semantic: accent (= 내 흔적) ────────────────────── */
  --color-accent: var(--marquee-400);
  --color-accent-hover: var(--marquee-300);
  --color-accent-pressed: var(--marquee-600);
  --color-on-accent: var(--marquee-ink);
  --color-accent-wash: rgb(232 184 75 / 0.10);
  --color-focus: var(--marquee-300);

  /* ── Semantic: status (에러 4종 → 1종) ───────────────── */
  --color-danger: #f06464;
  --color-danger-wash: rgb(240 100 100 / 0.12);
  --color-success: #5fd39a;
  --color-success-wash: rgb(95 211 154 / 0.12);

  /* ── Rating ──────────────────────────────────────────── */
  --color-rating: var(--color-accent);              /* 무라벨 별점만 금색 */
  --color-rating-empty: rgb(239 233 220 / 0.18);
  --color-rating-external: var(--color-text-secondary); /* TMDB/IMDb 등: 로고 색 외에는 중립 */

  /* ── Emotion (카테고리 팔레트, 재조정) ────────────────── */
  --emo-funny:  #dcd56a;  /* 웃김 — 레몬. 금색과 혼동되지 않게 녹색 쪽으로 이동 */
  --emo-tense:  #f08a3c;  /* 긴장 — 앰버 오렌지. 테라코타 #d97757 탈피 */
  --emo-sad:    #6fa3e0;  /* 슬픔 */
  --emo-linger: #b394e0;  /* 여운 */
  --emo-scary:  #d9466f;  /* 공포 — 크림슨 마젠타. --color-danger 와 분리 */
  --emo-none:   #8d8a99;  /* 없음 — 잉크에 맞춘 차가운 회색 */

  /* ── Ambient (포스터에서 추출, 런타임 주입) ──────────── */
  --ambient-1: #2a2338;   /* 폴백: 브랜드 잉크 톤 */
  --ambient-2: #3a2f22;
}
```

운용 규칙
- **Ambient 색 추출은 서버에서** 한다. 포스터 캐시 시점에 TMDB `w92` 썸네일에서 대표색 2개를 뽑아 OKLCH 기준 L 0.22–0.32, C ≤ 0.08 로 클램프해 API 응답에 싣는다. 클라이언트 캔버스 추출은 CORS·성능 변수가 있다(TMDB 이미지 CORS 헤더 **확인 필요**). 현재 home.js 의 `data-c1/c2/accent` 폴백 3중 중복도 이 한 곳으로 정리된다.
- 감정 스텁 종이색: `color-mix(in oklch, var(--emo-x) 18%, var(--paper))`. `color-mix()`·OKLCH 지원 범위 **확인 필요**(대상 브라우저 결정 후). 미지원 시 서버/빌드 타임 계산값 폴백.
- 감정 팔레트 6색은 서로·배경·`--color-accent`·`--color-danger` 와의 구분, 색각 이상 시뮬레이션을 대비 검증 도구로 다시 확인한다(**확인 필요**). 감정은 색만으로 전달하지 않는다 — 칩·배지에 항상 한글 라벨, 차트에는 직접 라벨.
- 외부 브랜드색(IMDb 노랑, RT, Metacritic, Google, Naver)은 토큰 밖 "브랜드 예외"로 컴포넌트 내부에 격리한다.

### 2-5. 타이포그래피

**서체**

| 역할 | 서체 | 로딩 | 라이선스 |
|---|---|---|---|
| 고딕 — UI, 정보, 숫자 데이터 | **Pretendard Variable** (현행 유지) | npm `pretendard` 의 dynamic-subset CSS 를 Vite 로 셀프 호스팅. 현재 jsDelivr `@import`(렌더 블로킹) 제거 | OFL-1.1 (**확인 필요**) |
| 명조 — 작품 제목(디스플레이), 사용자가 쓴 글, 큰 별점·통계 숫자 | **Hahmlet** (가변 굵기 100–900) | npm `@fontsource-variable/hahmlet` 셀프 호스팅, 한글 unicode-range 분할 제공 여부 **확인 필요** | OFL-1.1 (**확인 필요**) |
| 명조 대안 | MaruBuri (네이버) — 본문 가독성이 더 차분함. 가변 폰트 아님 | 셀프 호스팅 | OFL (**확인 필요**) |

Hahmlet 를 고른 이유: 한글·라틴이 한 디자이너 손에서 짝지어져 "배트맨 비긴즈 / Batman Begins" 를 한 서체로 쓸 수 있고, 가변 굵기라 디스플레이(600)와 인용(400)을 파일 하나로 해결한다. 한글 획 끝이 붓보다 펜촉에 가까워 "손으로 쓴 감상" 느낌과 맞는다. 본문 크기(16–17px)에서의 장문 가독성은 실제 한줄평·좋았던 점 샘플로 MaruBuri 와 비교 테스트한다(**확인 필요**).

**쓰임 규칙**: 명조는 (1) 상세 히어로의 작품 제목, (2) 한줄평·좋았던 점·아쉬웠던 점 본문과 인용, (3) 스텁의 큰 별점 숫자, (4) 마이페이지 헤드라인 숫자에만. 버튼·라벨·내비게이션·테이블·폼 입력은 항상 고딕.

**스케일** (기본 16px — 현행 본문 0.93rem≈14.9px 는 한글 본문으로 작다. 1.25 비율)

| 토큰 | 값 | 서체 / 굵기 / 행간 / 자간 | 흡수 대상 |
|---|---|---|---|
| `--text-display` | `clamp(2.25rem, 1.5rem + 3vw, 3.5rem)` | 명조 600 / 1.15 / 0 | 상세 작품 제목, 히어로 제목 |
| `--text-h1` | 1.953rem (31px) | 고딕 700 / 1.25 / -0.02em | 페이지 제목 (기존 1.85, 2.1rem) |
| `--text-h2` | 1.563rem (25px) | 고딕 700 / 1.3 / -0.015em | 섹션 제목 (1.4–1.6rem) |
| `--text-h3` | 1.25rem (20px) | 고딕 600 / 1.4 | 카드·모달 제목 (1.15–1.3rem) |
| `--text-quote` | 1.125rem (18px) | 명조 400 / 1.8 | 한줄평, 사용자 글 |
| `--text-body` | 1rem (16px) | 고딕 400 / 1.7 | 본문 (0.9–0.95rem 6단계 흡수) |
| `--text-control` | 0.9375rem (15px) | 고딕 600 / 1 | 버튼, 입력, 칩 |
| `--text-caption` | 0.8125rem (13px) | 고딕 500 / 1.5 | 보조 설명, 메타 (0.78–0.85rem 흡수) |
| `--text-micro` | 0.75rem (12px) | 고딕 600 / 1.3 | 배지, 카운터. **최소 크기** (0.55–0.72rem 폐기) |

규칙
- 한국어 제목·본문 전부 `word-break: keep-all; overflow-wrap: anywhere;` — 마이페이지 사이드바 단어 쪼개짐 재발 방지.
- 제목 `text-wrap: balance`, 문단 `text-wrap: pretty`(지원 범위 **확인 필요**, 미지원 시 무해).
- 줄 길이: 고딕 본문 최대 `40em`(한글 기준 약 40자 내외), 명조 사용자 글 `36em` + 행간 1.8.
- 대문자 라벨·자간 넓힌 eyebrow 금지. 폼 라벨은 `--text-caption` 600, `--color-text-secondary`.
- 숫자: 별점·관객수·D-day·날짜·통계는 `font-variant-numeric: tabular-nums`. 별점은 항상 소수 한 자리.
- 굵기는 고딕 400/500/600/700, 명조 400/600 만.

### 2-6. 간격 · 레이아웃

```css
:root {
  --space-1: 4px;   --space-2: 8px;   --space-3: 12px;  --space-4: 16px;
  --space-5: 20px;  --space-6: 24px;  --space-8: 32px;  --space-10: 40px;
  --space-12: 48px; --space-16: 64px; --space-20: 80px; --space-24: 96px;

  --gutter: clamp(16px, 4vw, 40px);              /* 페이지 좌우 */
  --section-gap: clamp(56px, 6vw + 24px, 112px); /* 홈 섹션 사이 */
  --form-step-gap: var(--space-10);              /* 기록 폼 단계 사이 */
  --content-max: 1240px;
  --measure-sans: 40em;
  --measure-serif: 36em;
}
```

- 리듬은 균일하지 않게: 컴포넌트 내부 4–12px, 컴포넌트 사이 16–32px, 섹션 사이 56px 이상. 히어로 → 첫 섹션은 겹침(포스터가 히어로 하단 경계를 `-64px` 넘어 본문으로 걸침)으로 연결.
- 브레이크포인트 6종(480/560/720/820/960/1100)을 3종으로: `--bp-sm 600px`, `--bp-md 900px`, `--bp-lg 1200px`. 카드·스텁 내부 배치는 **container query** 로 처리해 레일·그리드·모달 어디에 놓여도 스스로 맞춘다.
- 정렬: 본문과 폼은 좌측 정렬. 중앙 정렬은 빈 상태·에러·인증 카드에만.

### 2-7. 모서리 · 고도

모서리는 "물체의 재질"을 따른다. 하나의 radius 를 모든 곳에 쓰지 않는다.

```css
:root {
  --radius-print: 4px;     /* 포스터 — 인쇄물. 기존 8/10px 축소 */
  --radius-control: 10px;  /* 버튼, 입력, 세그먼트 */
  --radius-card: 16px;     /* 패널, 드롭다운, 통계 타일 */
  --radius-sheet: 24px;    /* 다이얼로그, 모바일 바텀시트 상단 */
  --radius-pill: 999px;    /* 칩, 배지 */
  --stub-notch: 10px;      /* 스텁 절취선 반원 노치 반지름 (mask) */
}
```

어두운 바탕에서 고도는 그림자만으로 보이지 않는다. **표면 밝기 + 위쪽 림 라이트 + 그림자** 세 가지를 함께 올린다.

```css
:root {
  --elev-1: inset 0 1px 0 var(--color-rim), 0 1px 2px rgb(0 0 0 / 0.4);          /* 카드, 입력 */
  --elev-2: inset 0 1px 0 var(--color-rim), 0 12px 32px -8px rgb(0 0 0 / 0.6);   /* 드롭다운, 팝오버 */
  --elev-3: inset 0 1px 0 rgb(255 255 255 / 0.08), 0 32px 80px -16px rgb(0 0 0 / 0.75); /* 다이얼로그 */
  --glow-ambient: 0 40px 120px -40px var(--ambient-1);  /* 상세 포스터·스텁 전용 */
  --focus-ring: 0 0 0 2px var(--color-bg), 0 0 0 4px var(--color-focus);

  --z-header: 30; --z-popover: 40; --z-drawer: 50; --z-dialog: 60; --z-toast: 70;
}
```

골드 CTA glow(`--shadow-cta*`)와 골드 그라디언트 버튼은 폐기한다. 주 버튼은 단색 금색 + `--elev-1`. 빛나는 것은 포스터뿐이다.

### 2-8. 모션

```css
:root {
  --dur-instant: 90ms;  --dur-fast: 160ms;  --dur-base: 240ms;
  --dur-slow: 420ms;    --dur-scene: 640ms;
  --ease-out: cubic-bezier(0.22, 1, 0.36, 1);     /* 등장, 열림 */
  --ease-in-out: cubic-bezier(0.65, 0, 0.35, 1);  /* 위치 이동 */
  --ease-in: cubic-bezier(0.4, 0, 1, 1);          /* 퇴장 */
  --motion-distance: 8px;
}
@media (prefers-reduced-motion: reduce) {
  :root { --motion-distance: 0px; --dur-slow: 120ms; --dur-scene: 120ms; }
}
```

**원칙**
1. 움직임은 사용자 행동에 대한 대답이다. 자동 재생은 홈 히어로 하나뿐.
2. 포스터는 화면 사이를 이동하는 "같은 물체"다(공간 연속성).
3. 페이지가 바뀌면 빛이 바뀐다 — ambient 색이 `--dur-scene` 동안 전환된다. 영사기에 다른 필름을 거는 순간.

**페이지 전환**
- 목록/레일 → 상세: 클릭한 포스터가 상세 히어로 포스터 자리로 morph(View Transitions shared element). 나머지는 160ms crossfade + 본문만 `--motion-distance` 상승. 헤더·탭바는 전환에서 제외(고정 크롬이 흔들리지 않게).
- 구현: React Router 의 `viewTransition` prop 또는 React `<ViewTransition>` 컴포넌트. Context7 로 조회한 최신 React Router 문서는 `useViewTransitionState` 를 deprecated 로 표시하고 React `<ViewTransition>` 사용을 권한다. 채택할 React/React Router 버전에서의 안정성 **확인 필요**. View Transitions 미지원 브라우저는 애니메이션 없이 즉시 전환(점진적 향상).

**캐러셀**
- Swiper 대신 네이티브 `scroll-snap-type: x mandatory` + 작은 훅. 터치는 네이티브 관성, 데스크톱(pointer: fine)은 hover 시 좌우 버튼 노출, 키보드는 각 포스터 링크에 Tab.
- 좌우 엣지 페이드(`mask-image`)는 그 방향으로 더 스크롤할 수 있을 때만 켠다. 현행처럼 항상 잘린 반투명 포스터를 두지 않는다.
- 홈 히어로: 8초 자동 전환, crossfade 640ms + ambient 색 전환. hover·포커스·탭 비활성 시 정지, **정지 버튼 제공**(WCAG 2.2.2: 5초 넘게 자동으로 움직이는 콘텐츠). reduced-motion 이면 자동 전환 끔.

**카드 hover**
- 모든 카드가 떠오르는 lift 를 쓰지 않는다. 포스터는 빛으로 반응한다: `filter: brightness(.92 → 1)`, 위쪽 림 라이트, 하단에서 메타 띠(내 별점·감정색 스트립)가 `clip-path` 로 160ms 드러남. `@media (hover: hover) and (pointer: fine)` 에서만.
- 누름: `scale(.98)` 90ms. 포커스: `--focus-ring` (hover 효과와 같은 정보도 함께 노출).

**기록 저장 피드백** — 4-2 참고. 요약: 저장 시 미리보기 스텁에 절취선이 뜯기고(`clip-path`), 감상일 날인이 찍히는 420ms 시퀀스 후 목록으로 이동, 목록 맨 위에 그 스텁이 자리 잡음. 토스트 문구는 버튼과 같은 동사("기록 저장" → "기록을 저장했어요").

**reduced-motion**
- 변형(이동·스케일·morph·clip 애니메이션) 제거, 120ms 이하 opacity 전환만 유지.
- 히어로 자동 전환 끔, `scroll-behavior: smooth` 끔, View Transition 은 crossfade 로 대체(`::view-transition-group(*) { animation-duration: 120ms }` 수준).
- JS 쪽은 `usePrefersReducedMotion()` 훅 하나로 판단을 모은다.

---

## 3. React 컴포넌트 인벤토리

상태 약어: **H** hover · **F** focus-visible · **A** active/pressed · **S** selected/checked · **D** disabled · **L** loading · **E** empty · **Err** error. 출처는 현재 템플릿/클래스 또는 `.design-sync` 프리뷰.

### 3-1. 레이아웃 · 크롬

| 컴포넌트 | 변형 | 상태 | 사용 화면 | 출처 / 비고 |
|---|---|---|---|---|
| `AppShell` | 기본 / 인증(크롬 최소) / 에러 | 라우트 전환 중(상단 1px 진행선) | 전체 | `layout :: head/header/footer` |
| `SiteHeader` | 비로그인 / 로그인 / 관리자 | 스크롤 시 표면 불투명화 | 전체 | 닉네임은 `Avatar` 메뉴 안으로, "관리자 페이지"는 메뉴 항목으로 정리 |
| `HeaderSearch` (콤보박스) | 헤더 축약형 / 검색 페이지 전체폭 | H F · 입력 중 · L(결과 로딩) · E("검색 결과가 없어요") · Err | 전체, `/search` | `header-search.js`, `.header-search*`. 결과 행: 포스터·제목·연도·`MediaTypeBadge` |
| `SideDrawer` | — | 열림/닫힘, 포커스 트랩 | 모바일·태블릿 | `.side-drawer`, `drawer.js` |
| `MobileTabBar` | 4탭 + 중앙 "기록" | S(현재 탭) F A | 모바일 | `.tab-bar`. 현행 "홈"·"감상평" 동시 active 버그 해소 |
| `SiteFooter` | — | — | 전체 | `layout :: footer`. TMDB 로고와 국·영문 고지·저작권 표시를 서버 화면과 같게 유지한다(문구를 바꾸지 않는다). TMDB 이용 조건 **확인 필요** |
| `PageHeader` | 제목만 / 제목+보조 문구 / 제목+툴바 | — | 목록, 마이페이지, 관리자 | `.toolbar`, `.section-heading`(eyebrow 제거) |
| `Toast` | success / error / info | 등장·퇴장, 자동 닫힘 5초, hover 시 유지 | 저장·삭제·닉네임 변경 | `layout :: flash` 대체 |

### 3-2. 기본 컨트롤

| 컴포넌트 | 변형 | 상태 | 사용 화면 | 출처 / 비고 |
|---|---|---|---|---|
| `Button` | primary(금색, 화면당 1개) / secondary(라인) / ghost / danger / brand-google / brand-naver · 크기 sm(36) / md(44) · block · icon-only | H F A D L(라벨 유지 + 스피너, 폭 고정) | 전체 | `.btn*`, Button 프리뷰. 문구에 `→` 붙이지 않음 |
| `TextLink` | inline / back("목록으로") | H F | 전체 | `.back-link` |
| `FormField` | input / textarea / date · 필수 표시 | F, Err(필드 아래 문장형 메시지 + `aria-describedby`), D, 성공(닉네임 중복 확인) | 기록 폼, 로그인, 회원가입, 마이페이지 | `.form-group`/`.form-field` 두 체계 통합. FormField 프리뷰 |
| `TextArea` | 자동 높이 · 글자 수 카운터 | 한도 90% 경고색, 초과 Err | 기록 폼 | `.char-counter` |
| `DateField` | 기본값 오늘 | F Err D | 기록 폼 | 네이티브 placeholder "연도-월-일" 노출 해소 |
| `InputRow` | 입력 + 버튼 | 버튼 L | 마이페이지(닉네임 중복 확인) | `.input-row` |
| `SegmentedControl` | 2–3개 단일 선택 | H F S D | 기록 폼(몰입감·스토리·내 취향), 목록(전체/내 감상평) | 현행 라디오 칩을 세그먼트로 — "좋음/보통/별로"는 척도라 한 줄 세그먼트가 맞다 |
| `EmotionChip` + `EmotionChipGroup` | 6 감정 · 다중 선택 | H F S(감정색 채움 + 체크 아이콘) D · 그룹 Err(최소 1개) | 기록 폼 | EmotionChip 프리뷰. "없음" 선택 시 다른 감정 해제 규칙 여부 **확인 필요** |
| `StarRatingInput` | 0.5 단위, 크기 md / lg | H(미리보기 채움) F A S D Err(미선택) | 기록 폼 | StarRating 프리뷰. 시맨틱은 `input[type=range] step=0.5` 또는 radiogroup — 화살표키 0.5씩, 스크린리더 "4.5점" |
| `Select` | 정렬 | H F 열림 | 목록, 마이페이지 | `.sort-select` |
| `Tabs` | 밑줄형 | H F S | 관리자(회원 목록/탈퇴 회원), 마이페이지 섹션 | `.admin-*`, `.side-nav` |
| `Pagination` | 숫자 / 더 보기 | H F S D | 목록, 마이페이지, 관리자 | `.pagination`. 기록 목록은 무한 스크롤 대신 "더 보기" 권장 |
| `Dialog` | 일반 / 확인(파괴적) / 모바일 바텀시트 | 열림·닫힘, 포커스 트랩, Esc | 기록 상세 모달, 삭제·탈퇴 확인 | `record-modal :: detailModal`. 삭제는 반드시 확인 다이얼로그 |
| `Tooltip` | — | 지연 열림 | 차트, 아이콘 버튼 | 신규 |
| `Skeleton` | 포스터 / 텍스트 줄 / 스텁 / 버튼 자리 | 정적 + 느린 opacity 펄스(reduced-motion 이면 정적) | 모든 비동기 영역 | 신규. 스피너보다 우선 |
| `EmptyState` | 대(일러스트+CTA) / 소(한 줄) | — | 목록, 마이페이지, 검색, 상세 감상평 | EmptyState 프리뷰. "EMPTY REEL" 영문 텍스트 제거, SVG 1개로 공용화 |
| `ErrorState` | 페이지(404/500/503) / 섹션 인라인 | 재시도 버튼 L | 에러 페이지, 실패한 홈 섹션 | `.error-card`. 무엇이 실패했고 무엇을 하면 되는지 문장으로 |

### 3-3. 도메인 표시

| 컴포넌트 | 변형 | 상태 | 사용 화면 | 출처 / 비고 |
|---|---|---|---|---|
| `Poster` | 크기 xs(목록 썸네일)/sm/md/lg/hero · TMDB `srcset`(w92–w780) | L(ambient 색 플레이스홀더), Err/없음(폴백 SVG + 제목 타이포), lazy | 전체 | `.movie-thumb`, `.poster-art`(5회 복사), `poster-fallback.svg` 통합 |
| `RatingDisplay` | source: murabel(금색 별) / tmdb / imdb / rt / mc · 크기 sm/md/lg(명조 숫자) · 참여자 수 | E("아직 평점이 없어요") | 상세, 카드, 스텁, 홈 | **현행 7가지 별점 표현을 하나로** |
| `ExternalRatingBadge` | TMDB / IMDb / RT fresh·rotten / Metacritic 3색 | — | 상세, 홈 히어로 | `.rating-badge-external.*` — 브랜드색 예외 |
| `EmotionBadge` | 6 감정 · 크기 sm/md | — | 스텁, 기록 상세 | `.card-emotion-badge`(HTML+JS 이중 구현 해소) |
| `MediaTypeBadge` | 영화 / TV / 인물 | — | 검색, 상세 | `.media-type-badge` |
| `Avatar` | 이니셜 / 이미지 · 크기 | F(메뉴 트리거) | 헤더, 리뷰 스텁 | `.header-avatar`, `.rc-*` |

### 3-4. 도메인 복합

| 컴포넌트 | 변형 | 상태 | 사용 화면 | 출처 / 비고 |
|---|---|---|---|---|
| `HeroSpotlight` | 슬라이드 1–3 | 자동 전환/정지, L(ambient 폴백), Err(섹션 숨김) | 홈 | `.home-hero`, `home.js` |
| `Rail` (가로 스크롤) | 박스오피스 / 현재 상영 / 개봉 예정 / 명화 | L(스켈레톤 6개), E/Err(섹션 숨김 — 현행 장애 격리 정책과 일치) | 홈 | `.h-rail-track`, Swiper |
| `PosterCard` | boxoffice(큰 순위 숫자 + 관객수) / now-playing / upcoming(D-day, 재개봉 배지) / top-rated(순위 행) / search / filmography | H F A, 포스터 L/Err | 홈, 검색, 인물 상세 | `.boxoffice-card`, `.np-item`, `.up-item`, `.rating-row`, `.search-card`, `.filmography-card` — 6개 클래스 체계를 variant 로 |
| `SectionHeader` | 제목 + 보조 문구 + "더 보기" 링크 | — | 홈, 상세 | `.section-heading`(eyebrow·영문 제거) |
| `DetailHero` | movie / tv / person | L(포스터·ambient 먼저, 평점 뒤에), Err(503 페이지) | 영화·TV·인물 상세 | `.detail-hero`(movie/tv 중복 해소) |
| **`BookingMenu`** | 아래 3-5 참고 | L E Err(unavailable) H F A 열림 | 영화 상세 | PR #14 `booking-menu.js`, `.booking-*` |
| `RecordStub` (티켓 스텁) | full(기록 상세) / list(목록 행) / compact(상세 페이지 감상평 섹션) / review(홈 "최근 감상평") / preview(작성 중) | H F A, 포스터 L/Err, 내 기록/남의 기록 | 목록, 마이페이지, 상세, 홈, 기록 폼 | `.movie-card.style-side`, `.record-card`, `.review-card` 세 구현을 하나로 |
| `RecordForm` | 작성 / 수정 | 단계별 Err, 제출 L, 임시 저장 복원 안내 | `/records/new`, `/records/:id/edit` | `records/form.html`, `form.js` |
| `TitleSearchCombobox` | 기록 폼 전용(포스터 큰 행) | L E Err, 선택 후 "다른 작품 고르기" | 기록 폼 | `tmdb-search.js`, `.tmdb-dropdown` |
| `RecordDetail` | 페이지 / 다이얼로그 | 내 기록이면 수정·삭제 노출 | 기록 상세, 목록 모달 | `records/detail.html`, `record-modal` |
| `StatHeadline` | 숫자 + 라벨 + 비교(작년 대비 등, 데이터 있으면) | E | 마이페이지 | `.stat-card`(glow 장식 제거) |
| `MonthlyContactSheet` | 12개월 | H(달 강조 + 툴팁), E(0건 달은 빈 칸으로, 막대 없음) | 마이페이지 | 월별 막대 차트 대체(4-3) |
| `EmotionSpectrum` | 100% 누적 가로 막대 + 직접 라벨 | H, E | 마이페이지 | 도넛 + 원거리 범례 대체 |
| `TasteMatch` | 분수 표기 "12편 중 9편" + 가는 막대 | E | 마이페이지 | `.taste-*` |
| `AuthCard` | 로그인 / 회원가입 | 제출 L, Err(필드·폼 수준) | 인증 | `.auth-container`. 소셜 버튼은 Google·Naver 브랜드 가이드 준수 |
| `MemberTable` | 활성 / 탈퇴 | 행 H, 행 액션 메뉴(탈퇴는 메뉴 안 + 확인 다이얼로그), E, L | 관리자 | `.admin-*`. 행마다 빨간 버튼 제거 |

### 3-5. `BookingMenu` — 영화관별 예매하기 (origin/master PR #14 반영)

**현재 동작 요약** (`origin/master` 기준, 읽기 전용 확인)
- 서버(`BookingLinkService`)가 롯데시네마·메가박스 예매 가능 목록을 전용 풀에서 병렬로 읽고 최대 6초(`CATALOG_WAIT`) 기다린다. 두 목록 중 하나에 있거나 TMDB 현재 상영작(KR)이면 예매 가능.
- 예매 가능하면 링크 4줄: CGV(항상 `MAIN`), 롯데시네마·메가박스(목록에서 찾으면 `DIRECT` — 영화가 선택된 예매 화면, 못 찾으면 `MAIN`), 기타 영화관(`SEARCH` — 네이버 검색).
- 예매 불가이거나 컨트롤러에서 예외가 나면 빈 목록 → 버튼 자체를 렌더링하지 않는다. 즉 현재는 **"예매 불가"와 "조회 실패"가 화면에서 구분되지 않는다**.
- 인터랙션: hover 가능한 기기는 마우스 진입 시 열림, 클릭·탭·키보드로 열면 고정(pinned), 바깥 클릭·Esc·포커스 이탈·링크 선택 시 닫힘. `aria-haspopup`/`aria-expanded`/`aria-controls`, 링크는 새 탭(`rel="noopener noreferrer"`), `DIRECT` 행은 금색 점 + "이 영화로 바로 예매".

**SPA 에서 달라지는 점**: SSR 에서는 6초 대기가 페이지 응답 안에 숨어 있었지만, SPA 에서 상세 API 와 함께 받으면 히어로 전체가 그만큼 늦어진다. **예매 링크는 별도 엔드포인트로 분리해 지연 로드**할 것을 권장한다(예: `GET /api/movies/{id}/booking-links`, 이름은 제안). 응답에 상태를 명시하면 아래 상태 설계를 정확히 구현할 수 있다.

```ts
// 제안 응답 형태 (백엔드 변경 필요 — 확인 필요)
type BookingLinks =
  | { status: "bookable"; links: { cinema: string; url: string; kind: "DIRECT" | "MAIN" | "SEARCH" }[] }
  | { status: "not_bookable" }
  | { status: "unavailable" };   // 캐시/체인 전체 실패 등
```

**구성**: 트리거 버튼 "예매하기" + 펼침 표시(▾, 열리면 180° 회전) → 패널(`--elev-2`, `--radius-card`) 안에 링크 목록. 각 행: 영화관 이름(고딕 600) / 힌트 한 줄(`--text-caption`) / 외부 링크 아이콘. `DIRECT` 행만 금색 점 + 금색 힌트("이 영화로 바로 예매") — 금색 = "이 영화가 이미 골라져 있다"는 사용자 이득 신호로, 2-1 의 규칙과 맞는다. 스크린리더용 "(새 탭에서 열림)" 숨김 텍스트 추가.

**상태**

| 상태 | 조건 | 표현 |
|---|---|---|
| **loading** | 상세는 그려졌고 예매 링크 응답 대기 중 (최대 약 6초) | 히어로 액션 줄에 트리거 폭만큼 `Skeleton`(버튼 자리, `--radius-control`)을 예약하고 `aria-busy="true"`. 스피너나 비활성 버튼을 두지 않는다 — 곧 사라질 수도 있는 버튼을 "눌러볼 수 없는 버튼"으로 보여 주지 않기 위해. 액션 줄의 마지막 항목이라 사라져도 세로 레이아웃 이동은 없다. 펄스는 reduced-motion 이면 정적 |
| **ready** | `bookable` | 트리거 등장(120ms opacity). 링크 4줄, `DIRECT`/`MAIN`/`SEARCH` 힌트로 구분 |
| **부분 저하** | 한 체인 목록만 시간 초과 | 별도 경고 없음. 해당 체인이 `MAIN`("예매 페이지에서 선택")으로 표시될 뿐 — 사용자는 여전히 예매할 수 있으므로 오류를 노출할 이유가 없다 |
| **empty** | `not_bookable` (상영·예매 목록에 없음) | 트리거 자체를 그리지 않는다(현행 유지). "예매 불가" 문구를 넣지 않는다 — 대부분의 작품(옛 영화, TV)에서 소음이 된다 |
| **unavailable** | `unavailable` 또는 요청 실패(네트워크·5xx·타임아웃) | 기본안: 트리거를 그리지 않고 로그만 남긴다. 부가 영역은 빈 결과로 처리한다는 기존 장애 격리 원칙(docs/resilience.md)과 일치. 대안(제품 결정 **확인 필요**): 상영 여부를 모르는 상태이므로 예매 버튼 대신 조용한 텍스트 링크 "상영관 찾기"(네이버 검색, `SEARCH` 링크는 체인 목록과 무관하게 만들 수 있음) 1개만 노출. 재시도 버튼은 두지 않는다 |

**인터랙션 상태**: 트리거 H(표면 밝기 +1단계) · F(`--focus-ring`) · A(`scale(.98)`) · 열림(`aria-expanded="true"`, 펼침 표시 회전). 행 H/F(`--color-accent-wash` 배경, 외부 아이콘 2px 대각 이동) · A.
- hover 열기는 `(hover: hover) and (pointer: fine)` 에서만, 의도 지연(열기 약 100ms, 닫기 유예 약 250ms)으로 스쳐 지나갈 때 깜빡이지 않게. 트리거와 패널 사이 여백을 패널 hit 영역에 포함(현행 CSS 의 `padding-top` 기법 유지).
- 클릭/탭/키보드로 열면 고정. Esc → 닫고 트리거로 포커스 복귀. 바깥 클릭·포커스 이탈·링크 선택 → 닫힘(새 탭에서 돌아왔을 때 열린 채 남지 않게 — 현행 동작 유지).
- 모바일(`--bp-sm` 미만 또는 `pointer: coarse`): 앵커형 패널 대신 **바텀시트**(`--radius-sheet`, 행 높이 56px). 작품 포스터 썸네일과 제목을 시트 머리에 두어 "무엇을 예매하는지" 확인.
- 패턴: 링크 목록을 여는 disclosure/popover 로 구현한다. `role="menu"` 는 화살표 키 탐색 등 메뉴 계약을 요구하므로, 링크 4개에는 과하다(현행 마크업도 `ul` + 링크).

**히어로 행동 위계**: 화면당 primary 1개 규칙. 예매 가능 + 사용자가 아직 이 영화를 기록하지 않음 → "예매하기"가 primary, "기록하기"는 secondary. 그 외(예매 불가, 이미 기록함) → "기록하기"가 primary. loading 중에는 "기록하기"를 primary 로 두고, `bookable` 이 확정돼도 **primary 를 바꾸지 않는다**(눌러 보려던 버튼의 모양이 바뀌는 것을 막기 위해). 즉 위계 전환은 예매 정보가 상세와 함께 캐시에서 즉시 온 경우에만 적용한다. TV 상세에는 렌더링하지 않는다.

---

## 4. 시그니처 모먼트

대담함을 쓰는 곳은 4-2(티켓 스텁)이고, 나머지 셋은 같은 언어를 조용히 확장한다.

### 4-1. 상세 히어로 — "영사된 포스터"

```
┌──────────────────────────────────────────────────────────────┐
│ (백드롭: ambient-1→ink-1 수직 감쇠, 좌측 하단 ink-0 비네팅)        │
│                                                              │
│   ┌────────┐   배트맨 비긴즈                 ← 명조 display 600   │
│   │        │   Batman Begins                ← 명조 400, secondary│
│   │ POSTER │                                                 │
│   │  (lg)  │   2005   140분   액션 범죄 드라마  ← 열 배치, 점 구분 없음│
│   │        │                                                 │
│   │        │   ★ 4.2 무라벨 (12명)   TMDB 7.7  IMDb 8.2  RT 85%  │
│   │        │   [ 기록하기 ]  [ 예매하기 ▾ ]                      │
└───┤        ├──────────────────────────────────────────────────┘
    └────────┘  ← 포스터가 히어로 경계를 64px 넘어 본문에 걸침
    줄거리 (고딕 본문, 40em)          감상평 (스텁 compact × n)
```

- 목록·레일에서 누른 포스터가 그대로 이 자리로 morph 하고, 배경 빛이 ambient 색으로 640ms 동안 차오른다. 이 전환이 "다른 영화를 영사기에 걸었다"는 감각을 만든다.
- 포스터 아래로 `--glow-ambient` — 포스터 자신의 색으로 바닥에 빛이 번진다. 다른 어떤 요소도 glow 를 쓰지 않는다.
- 무라벨 평점만 금색 별 + 명조 숫자, 외부 평점은 중립색 배지 한 줄. 지금은 IMDb 노랑과 골드가 경쟁한다.
- 이중 프레임 제거, 포스터 모서리 4px(인쇄물).
- 로딩 순서: 포스터·제목·ambient(캐시) → 줄거리 → 외부 평점 → 예매 링크(3-5). 각자 자기 자리를 예약해 레이아웃 이동이 없다.

### 4-2. 기록 작성 — "티켓 발권"

현재 폼은 메타데이터가 위, 감정이 아래다. 순서를 사용자의 기억 순서로 뒤집고, 답할수록 티켓이 완성되는 것을 보여 준다.

```
데스크톱 (≥900px)                                   모바일
┌───────────────────────────────┬──────────────┐   ┌───────────────┐
│ 1 어떤 작품을 봤나요?           │  ┌ ─ ─ ─ ─ ┐ │   │ (스텁 미리보기  │
│   [ 제목 검색 콤보박스 ]        │  │ 포스터    │ │   │  축약, 상단 고정)│
│ 2 별점      ★★★★☆ 4.0          │  │ 모아나 2  │ │   ├───────────────┤
│ 3 어떤 감정이 남았나요? (여러 개) │  │ ★ 4.0    │ │   │ 단계들이        │
│   [웃김][긴장][슬픔][여운]…     │  ├○─ ─ ─ ─○┤ │   │ 세로로 이어짐    │
│ 4 몰입감 [좋음|보통|별로]        │  │"한줄평…"  │ │   │               │
│   스토리 [납득됨|그냥저냥|별로]   │  │ 2026.12.08│ │   │               │
│   내 취향 [맞음|안맞음]          │  └ ─ ─ ─ ─ ┘ │   │               │
│ 5 한 줄로 남긴다면?             │  (sticky)    │   │               │
│ ▸ 더 쓰기: 좋았던 점 / 아쉬웠던 점│              │   │               │
│ 감상일 [오늘 2026-12-08 ▾]       │              │   │ [ 기록 저장 ]   │
│                    [취소] [기록 저장]            │   └───────────────┘
└───────────────────────────────┴──────────────┘
```

- 단계는 실제 순서이므로 번호를 쓴다(장식용 번호 아님). 질문형 라벨로 한 번에 하나의 생각만 요구.
- 작품을 고르면 미리보기 스텁에 포스터와 제목이 들어가고 ambient 색이 폼 배경에 은은하게 깔린다. 별점을 주면 스텁의 명조 숫자가 바뀌고, 감정을 고르면 **스텁 종이색이 그 감정색으로 물든다**(여러 개면 처음 고른 감정, 또는 스텁 하단 색 띠로 모두 표시).
- 몰입감·스토리·취향은 척도이므로 칩 대신 `SegmentedControl` 한 줄. 좋았던/아쉬웠던 점은 접힌 "더 쓰기"로 — 필수가 아님을 레이아웃이 말한다.
- 감상일 기본값은 오늘, 바꿀 때만 펼침. 네이티브 placeholder 노출 해소.
- 입력 중 `localStorage` 임시 저장, 돌아오면 "작성 중이던 기록이 있어요" + [이어서 쓰기]/[새로 쓰기].
- 검증: 제출 시 첫 오류 단계로 스크롤·포커스, 오류 문장은 "별점을 골라 주세요"처럼 무엇을 하면 되는지.
- **저장 순간**: 버튼이 L 상태(라벨 유지 + 스피너) → 성공 응답 시 스텁의 절취선이 왼쪽에서 오른쪽으로 뜯기고(`clip-path`, 240ms), 감상일 날인이 살짝 기울어 찍힌 뒤(160ms, 스케일 1.08→1), 목록으로 이동하며 그 스텁이 목록 맨 위 자리로 morph. 토스트 "기록을 저장했어요". 실패 시 스텁은 그대로, 버튼 옆에 오류 문장 + 재시도. reduced-motion: 날인만 opacity 로 나타나고 즉시 이동.

### 4-3. 마이페이지 — "올해의 컨택트 시트"

- 상단 헤드라인: "올해 **31편**을 기록했어요" 같은 문장 하나. 숫자만 명조 큰 크기, 나머지는 본문. 통계 타일 4장(전체/올해/이번 달/평균)은 그 아래 작은 정의 목록으로 — glow 장식 제거.
- 월별 기록: 막대 대신 **월별 포스터 컨택트 시트**. 각 달 열에 그 달 본 작품의 작은 포스터(xs)가 아래에서 위로 쌓인다. 개수가 곧 높이가 되므로 막대 차트와 같은 정보를 주면서, 숫자가 아니라 "그 달에 본 영화"가 보인다. 0건인 달은 빈 칸 + 흐린 월 라벨(현행처럼 얇은 막대로 "1건"처럼 보이지 않게). 한 달 6편 초과 시 5장 + "+n". hover/포커스 시 그 달 제목 목록 툴팁.
- 감정 분포: 도넛 대신 **100% 누적 가로 막대 "감정 스펙트럼"** 한 줄 + 막대 바로 아래 직접 라벨(감정명·건수). 범례와 숫자가 화면 반대편에 떨어져 있던 문제 해소. 색은 감정 토큰, 세그먼트 사이 2px 간격으로 색 의존을 줄임.
- 취향 적중률: "12편 중 9편이 내 취향이었어요" + 가는 막대. 퍼센트는 보조.
- 차트는 라이브러리 없이 SVG/CSS 로 직접 그린다(데이터가 작고 형태가 고정). 구현 전 데이터 시각화 가이드라인으로 색·라벨 규칙 검증.
- 사이드 내비게이션은 상단 `Tabs` 로 바꾸고 `word-break: keep-all` 적용.

구현하면서 달라진 점(2026-12-17, `frontend/src/pages/my-page/`)
- **컨택트 시트는 하지 않았다.** `GET /api/me/stats` 에 월별 포스터가 없다. 대신 건수를 적은 월별 막대(단색 금색, 최대 폭 24px)로 그리고, 0건인 달은 막대 없이 흐린 월 라벨만 둔다. 해가 바뀌는 곳은 달 아래의 연도 묶음 선으로 보인다.
- 탭은 ARIA tablist 가 아니라 주소가 있는 링크(`nav` + `aria-current="page"`)다. 세 화면이 각각 URL 을 갖기 때문이다.
- 감정 토큰 6색은 색만으로 구분되지 않는 쌍이 있다(차트용 팔레트 검사에서 슬픔 `--emo-sad` 와 여운 `--emo-linger` 가 적색각 이상(protan) 시뮬레이션에서 거의 같음). 토큰은 바꾸지 않고, 막대 조각 안에 감정 이름을 적고(좁은 조각은 제외) 바로 아래에 같은 순서로 이름·건수·비율을 둔다.
- 막대마다 값이 적혀 있어 hover 툴팁은 두지 않았다.

### 4-4. 감상평 목록 — "티켓 보관함"

- 4열 동일 카드 그리드 대신, **월별로 묶인 스텁 행**. 월 머리글("2026년 5월 · 5편"이 아니라 "2026년 5월" 제목 + 오른쪽 "5편")이 sticky 로 따라온다.
- 각 스텁: 왼쪽 포스터(xs) │ 절취선 │ 제목(두 줄까지, 잘리지 않음)·명조 한줄평 한 줄·감정 배지 │ 오른쪽 금색 별점 숫자. 종이 바탕은 감정 혼색이라 목록을 내리면 한 달의 감정 흐름이 색으로 보인다.
- "전체 / 내 감상평" 세그먼트에서 "내 감상평"이면 작성자 표기를 숨긴다("by 관리자" 반복 제거). "전체"에서만 `Avatar` + 닉네임.
- 보기 전환: 스텁 목록(기본) / 포스터 그리드(빠른 훑기). 그리드에서는 포스터만, hover/포커스 시 메타 띠.
- 홈 "최근 감상평"과 영화 상세 "감상평" 섹션도 같은 `RecordStub` 의 review/compact 변형을 써서, 어디서 보든 기록은 같은 물체로 인식된다.

---

## 5. 스타일링 방식과 의존성

### 5-1. 권장: CSS Modules + 전역 토큰 CSS (+ `@layer`)

- **전역**: `styles/tokens.css`(2장 토큰), `styles/base.css`(리셋·타이포 기본·`keep-all`·focus-visible·reduced-motion), `styles/fonts.css`. `@layer reset, tokens, base, components, utilities;` 순서를 고정해 특정도 싸움을 구조적으로 막는다(현행 `.section` vs `.cta` 류 상쇄 문제 예방).
- **컴포넌트**: `Button.module.css` 처럼 컴포넌트 폴더에 동거. 변형·상태는 클래스 조합보다 `data-variant`, `data-size`, `aria-*`, (헤드리스 라이브러리의) `data-hovered`/`data-pressed` 속성 선택자로 표현.
- 근거
  - 현행 자산(plain CSS, custom property 토큰)을 거의 그대로 옮길 수 있다. `colors_and_type.css` → `tokens.css` 는 이름 정리 수준.
  - 런타임 비용 0, Vite 기본 지원(별도 플러그인 불필요).
  - 디자인 문서(이 문서, DESIGN.md)와 코드가 같은 토큰 이름을 공유해 리뷰가 쉽다.
  - 현대 CSS(중첩, `color-mix`, container query, `:has`, view transitions)를 그대로 쓴다. 중첩·OKLCH 등의 하위 브라우저 변환은 Vite 의 Lightning CSS 변환 옵션으로 처리 가능(설정·대상 브라우저 **확인 필요**).
- **Tailwind 를 권하지 않는 이유**: 토큰을 Tailwind 테마로 다시 매핑해야 하고, 이 문서의 핵심인 "재질별 radius", "감정 혼색 스텁", "ambient 주입" 같은 의미 단위 스타일이 유틸리티 나열 속에 흩어진다. 1인 프로젝트에서 디자인 시스템을 코드로 읽히게 하려는 목적과 반대.
- **vanilla-extract**: 토큰을 TS 타입으로 강제할 수 있는 장점이 있으나 빌드 플러그인과 학습 비용이 추가된다. 토큰 오타는 stylelint 규칙(선택)으로 충분히 잡는다. 필요해지면 그때 도입.

### 5-2. 헤드리스 컴포넌트: React Aria Components 1개로

| 후보 | 패키지 | 라이선스 | 판단 |
|---|---|---|---|
| **React Aria Components (권장)** | `react-aria-components` | Apache-2.0 (**확인 필요**) | 이 앱에 필요한 ComboBox(헤더 검색, 기록 폼 작품 검색 — 비동기 로딩 상태 지원), RadioGroup/ToggleButtonGroup(세그먼트), CheckboxGroup(감정), Dialog/Modal, Popover(예매 메뉴), Tabs, Select, DatePicker(ko-KR 로캘), Tooltip 을 **한 패키지**로 해결. 상태를 `data-*` 속성으로 노출해 CSS Modules 와 잘 맞고, 하위 경로 import 로 필요한 것만 번들. Toast 제공 여부·안정성 **확인 필요** |
| 대안 | `@radix-ui/react-dialog`, `-popover`, `-tabs`, `-toggle-group`, `-tooltip`, `-toast` 등 | MIT (**확인 필요**) | 개별 패키지가 가볍지만 Combobox·DatePicker 가 없어 `downshift`(MIT, **확인 필요**) 등 추가 의존이 생긴다 |

- 예매 메뉴의 hover-intent 열기는 어느 라이브러리든 기본 동작이 아니다. Popover 에 직접 포인터 이벤트를 얹는다(현행 `booking-menu.js` 로직 이식).
- 별점 입력은 라이브러리 없이 네이티브 `input[type=range]`(step 0.5) 시맨틱 위에 커스텀 시각을 얹는 것을 우선 검토(키보드·스크린리더 기본 제공).

### 5-3. 의존성 최소 목록

| 용도 | 선택 | 라이선스 |
|---|---|---|
| 라우팅 | `react-router` | MIT (**확인 필요**) |
| 헤드리스 UI | `react-aria-components` | Apache-2.0 (**확인 필요**) |
| 서버 상태(선택) | `@tanstack/react-query` — 예매 링크·홈 섹션처럼 독립 로딩·캐시·재시도가 많아 도입 가치가 있음 | MIT (**확인 필요**) |
| 폰트 | `pretendard`, `@fontsource-variable/hahmlet` | OFL-1.1 + 패키지 코드 라이선스 (**확인 필요**) |
| 캐러셀 | 없음 — CSS scroll-snap | — |
| 차트 | 없음 — SVG 직접 | — |
| 애니메이션 | 없음 — CSS transition/`@keyframes` + View Transitions. 스텁 날인의 탄성은 CSS `linear()` easing 으로(지원 **확인 필요**, 미지원 시 `--ease-out`) | — |
| 아이콘 | 없음 — 20개 내외 자체 SVG 스프라이트 | — |

모든 패키지는 설치 전 npm 레지스트리에서 공식 배포처·최신 버전·라이선스를 확인한다(공급망 정책).

### 5-4. 구현 시 보안·품질 메모

- 사용자 글(한줄평 등)은 항상 텍스트로 렌더링, `dangerouslySetInnerHTML` 금지.
- 외부 예매 링크는 서버가 조립한 URL 만 사용하고 `rel="noopener noreferrer"` 유지. 클라이언트에서 URL 을 문자열로 조립하지 않는다.
- 폰트·스크립트 셀프 호스팅으로 CSP 를 `'self'` 중심으로 좁힐 수 있다(현행 jsDelivr 의존 제거). TMDB 이미지 도메인은 `img-src` 허용 필요.
- 품질 바닥: 320px 까지 반응형, 모든 인터랙티브 요소 `--focus-ring`, reduced-motion, 대비 4.5:1(본문)·3:1(대형 텍스트·UI 경계).

---

## 6. 다음 단계 제안

1. 토큰 파일(`tokens.css`)과 서체 2종을 먼저 확정하고, `RecordStub` 하나를 프로토타입해 방향을 검증한다(가장 위험이 큰 결정).
2. Hahmlet vs MaruBuri 를 실제 한줄평 샘플 10개로 본문 크기에서 비교.
3. 백엔드: ambient 색 추출 필드, 예매 링크 분리 엔드포인트와 `status` 필드 — API 설계 확인.
4. 감정 팔레트 6색 대비·색각 검증.
