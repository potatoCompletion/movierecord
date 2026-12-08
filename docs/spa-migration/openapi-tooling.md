# OpenAPI spec-first 도구 조사 (movierecord 모노레포)

조사일: 2026-12-08 / 대상: Spring Boot 4.0.5 · Java 21 · Gradle(Groovy) 백엔드 + Vite/React/TS SPA
범위: 읽기 전용 조사. 저장소는 수정하지 않았고 패키지도 설치하지 않았음.
표기: **확인 필요** = 1차 출처에서 직접 확인하지 못한 항목

---

## 0. 결론 요약

| 영역 | 권장 | 패키지(공식 좌표) | 라이선스 | 확인한 최신 버전 |
|---|---|---|---|---|
| 백엔드 코드 생성 | openapi-generator `spring` + `interfaceOnly` + `useSpringBoot4` + `useJackson3` | Gradle 플러그인 `org.openapi.generator` | Apache-2.0 | 7.28.0 (Gradle Plugin Portal, 2026-11-26) |
| (선택) nullable 지원 | 처음에는 `openApiNullable=false`로 의존성을 빼는 것을 권장 | `org.openapitools:jackson-databind-nullable` | Apache-2.0 | 0.2.13 (Maven Central, 2026-10-25) |
| 프론트 코드 생성 | **orval** (react-query + fetch) | `orval` (npm) | MIT | 8.52.0 (2026-12-05) |
| 스펙 린트 | **Redocly CLI** | `@redocly/cli` (npm) | MIT | 2.87.0 (2026-12-02) |
| REST Docs | asciidoctor와 REST Docs 의존성은 제거하고, MockMvc 테스트는 유지(+스펙 기반 계약 검증) | (선택) `com.atlassian.oai:openapi-request-validator-mockmvc` | Apache-2.0 | 3.0.0 (Boot 4 호환성 **확인 필요**) |

중요 발견: `openapi-typescript`/`openapi-fetch`는 2026-11-29 README에서 **maintenance mode**로 전환됐습니다("no longer receiving future updates"). 새 프로젝트 기본값으로는 고르지 않는 것이 좋습니다.

---

## 1. openapi-generator `spring` 생성기의 Spring Boot 4 지원

### 1.1 지원 여부: 지원함 (옵션명 `useSpringBoot4`)

- `spring` 생성기 공식 문서의 옵션 표:
  - `useSpringBoot4`: "Generate code and provide dependencies for use with Spring Boot 4.x. (Use jakarta instead of javax in imports). Enabling this option will also enable `useJakartaEe`." 기본값 `false`
  - `useSpringBoot3`: 기본값 **`true`**
  - `useJackson3`: "Set it in order to use jackson 3 dependencies (only allowed when `useSpringBoot4` is set)." 기본값 `false`
- 도입 시점: `useSpringBoot4`/`useJackson3`를 spring 생성기에 추가한 PR #22854("feature(jackson3) add jackson3 support for spring generator")는 2026-02-15 머지, 마일스톤 **7.20.0**. (OpenRewrite 레시피 문서 검색 결과에는 "7.16.0에서 도입"이라는 요약이 있었지만 원문을 열지 못했습니다. 7.16.0은 Java 클라이언트 쪽 도입일 수 있습니다. **확인 필요**)
- v7.28.0 `SpringCodegen.java` 소스 확인 결과:
  - `useSpringBoot4=true`면 코드가 `setUseSpringBoot3(false)`를 자동 호출합니다(따로 끌 필요 없음). Boot 3/4가 설정되면 `useJakartaEe=true`가 강제됩니다.
  - `useJackson3=true`인데 `useSpringBoot4`가 아니면 `IllegalArgumentException("useJackson3 is only available with Spring Boot >= 4")`가 납니다.
  - `useJackson3`에 따라 `JsonDeserialize` 등 databind 어노테이션 import가 `tools.jackson.*`과 `com.fasterxml.jackson.*` 사이에서 바뀝니다. `JsonSetter`/`Nulls` 같은 annotations 패키지는 Jackson 3에서도 `com.fasterxml.jackson.annotation` 그대로입니다(소스 주석: "Jackson 3.x intentionally keeps jackson-annotations at 2.x").
  - `interfaceOnly=true`면 Controller, Application, `application.properties`는 생성하지 않습니다. 다만 `pom.xml`/`README.md` 지원 파일은 여전히 outputDir에 생성됩니다(Gradle 빌드에는 영향 없음).
- 최신 릴리스: GitHub release v7.28.0(2026-11-26) = Gradle Plugin Portal `org.openapi.generator` 7.28.0 "(latest)".
  - 참고: Maven Central의 `org.openapitools:openapi-generator-gradle-plugin` 메타데이터는 7.14.0에서 멈춰 있습니다. **`plugins { id ... }` DSL(Plugin Portal)로 받아야 합니다.**

### 1.2 Jackson 3 (Boot 4 기본값)

- Spring Boot 공식 문서: "Jackson 3 is the preferred and default library. Support for Jackson 2 is deprecated…"
- Boot 4.0.5 BOM 관리 버전: `jackson-bom` 3.1.0, `jackson-2-bom` 2.21.2, Spring Framework 7.0.6, `spring-restdocs` 4.0.0, `jakarta-annotation` 3.0.0
- 따라서 **`useJackson3=true`가 필수에 가깝습니다.** `false`로 두면 생성 모델이 `com.fasterxml.jackson.databind.annotation.*`(Jackson 2)을 import합니다. Jackson 3 런타임은 이 어노테이션을 무시하므로 조용한 직렬화 버그가 생길 수 있습니다. 현재 `jjwt-jackson`(runtimeOnly)이 Jackson 2 databind를 런타임 classpath에 올리기 때문에 이 문제가 더 잘 가려질 수 있습니다.

### 1.3 `openApiNullable`과 `jackson-databind-nullable`

- `openApiNullable` 기본값은 **`true`**입니다. 스펙에 `nullable: true`(3.0) 또는 `type: [x, "null"]`(3.1) 필드가 있으면 모델이 `JsonNullable<T>`를 사용하고, 그러면 `org.openapitools:jackson-databind-nullable` 의존성이 필요합니다. 이 라이브러리는 Boot BOM이 관리하지 않으므로 버전을 직접 명시해야 합니다.
- 이력:
  - PR #22854(7.20.0)는 처음에 `openApiNullable`과 `useJackson3`를 같이 쓰지 못하게 막았습니다.
  - jackson-databind-nullable **0.2.10**에서 Jackson 3 지원(`JsonNullableJackson3Module`, `tools.jackson.databind.JacksonModule` 구현)이 추가됐습니다.
  - openapi-generator **7.22.0** "feat(spring): enable openApiNullable with useJackson3" (#23331)
  - 이슈 #24975: Boot 4용 pom 템플릿이 0.2.8에 고정돼 Jackson 3에서 깨지는 문제. **7.26.0**에서 수정(#24990)됐습니다. Gradle에서 직접 의존성을 선언한다면 영향이 없습니다.
- 모듈 등록: README에 따르면 classpath에 있으면 ServiceLoader로 자동 등록됩니다. Boot 문서도 "Any modules that participate in the Java ServiceLoader mechanism are, by default, found and added to the auto-configured JsonMapper.Builder" (`spring.jackson.find-and-add-modules`, 기본 true)라고 설명합니다. 따라서 Boot 4에서도 자동 등록될 것으로 예상하지만, 실제 동작은 테스트로 **확인 필요**합니다.
- **권장:** 이 SPA는 PATCH의 "미전송과 null 구분" 같은 요구가 없으므로 처음에는 `openApiNullable=false`로 시작하세요. 그러면 nullable 필드가 일반 타입(`String` 등)으로 생성돼 의존성이 하나 줄어듭니다. 필요해지면 `true`로 바꾸고 `jackson-databind-nullable:0.2.13`을 추가하면 됩니다.

### 1.4 권장 설정 (backend/build.gradle, Groovy)

```groovy
plugins {
    // ...기존 플러그인
    id 'org.openapi.generator' version '7.28.0'
}

def openApiOut = layout.buildDirectory.dir('generated/openapi')

openApiGenerate {
    generatorName = 'spring'
    library = 'spring-boot'
    inputSpec = rootProject.file('../api/openapi.yaml').absolutePath   // 모노레포 경로에 맞게 조정
    outputDir = openApiOut.get().asFile.absolutePath
    apiPackage = 'com.my.movierecord.api.generated'
    modelPackage = 'com.my.movierecord.api.generated.model'
    cleanupOutput = true            // 옵션 존재 여부 확인 필요 (스테일 파일 방지 목적)
    configOptions = [
        useSpringBoot4        : 'true',   // useSpringBoot3는 7.28.0에서 자동으로 false
        useJackson3           : 'true',
        interfaceOnly         : 'true',   // 인터페이스와 모델만 생성, 컨트롤러는 직접 구현
        useTags               : 'true',   // 태그 단위 인터페이스 (MoviesApi, RecordsApi ...)
        skipDefaultInterface  : 'true',   // default 메서드(501 반환)가 없어 미구현 시 컴파일 에러
        useResponseEntity     : 'true',
        useBeanValidation     : 'true',
        openApiNullable       : 'false',  // 1.3 참고
        documentationProvider : 'none',   // 스펙이 문서이므로 springdoc 어노테이션 불필요
        annotationLibrary     : 'none',   // swagger-annotations 의존성 제거
        requestMappingMode    : 'api_interface', // interfaceOnly에선 controller 모드면 클래스 레벨 매핑이 아무 데도 안 붙음
        hideGenerationTimestamp: 'true',
        sourceFolder          : 'src/main/java',
    ]
}

sourceSets.main.java.srcDir(openApiOut.map { it.dir('src/main/java') })
tasks.named('compileJava') { dependsOn tasks.named('openApiGenerate') }
```

- 각 옵션 의미와 기본값은 공식 문서 옵션 표로 확인했습니다(`interfaceOnly`, `useTags`, `skipDefaultInterface`, `documentationProvider` 기본 springdoc, `annotationLibrary` 기본 swagger2, `requestMappingMode` 기본 controller, `useResponseEntity` 기본 true, `useBeanValidation` 기본 true).
- `cleanupOutput` 플러그인 프로퍼티 이름과 존재 여부, `requestMappingMode=api_interface`와 servers base path(`/api` 등)의 조합은 실제로 한 번 생성해서 **확인 필요**합니다. 대안으로 스펙 paths에 `/api/...`를 직접 적으면 base path 문제가 없습니다.
- 생성 인터페이스는 `jakarta.annotation.Generated`를 import합니다. Boot 4.0.5 `spring-boot-starter`가 `jakarta.annotation-api`를 compile 의존성으로 포함하는 것을 확인했으므로 별도 추가는 필요 없습니다.
- `useBeanValidation=true`이면 `spring-boot-starter-validation`이 필요합니다. 이미 의존성에 있습니다.
- 컨트롤러 구현: `@RestController class RecordApiController implements RecordsApi { ... }`. Spring MVC는 인터페이스의 매핑과 파라미터 어노테이션을 상속합니다.

### 1.5 알려진 이슈 (2026-12 기준 열려 있는 것 위주)

| 이슈 | 상태 | 영향 / 회피 |
|---|---|---|
| #25249 비필수 `@RequestBody Optional<Dto>`에 HV000271 경고 (7.26.0) | OPEN | body를 required로 두거나 `useOptional`을 피하세요. `useSpringBuiltInValidation=true`도 언급됩니다 |
| #24198 oneOf discriminator `@JsonTypeName` 회귀 (7.23.0) | OPEN | 초기 스펙에서는 oneOf와 discriminator 다형성을 피하세요 |
| #25789 `useOneOfInterfaces=false`에서 병합 oneOf 클래스의 required가 모두 `@NotNull` | OPEN | 위와 동일 |
| #25463 default 없는 배열 query 파라미터에 `defaultValue = "null"` 생성 | OPEN | 배열 쿼리 파라미터에 default를 주거나 피하세요 |
| #23918 잘못된 생성자 생성 (Java) | OPEN | 내용 **확인 필요** |
| #24975 Boot 4 pom 템플릿의 nullable 0.2.8 고정 | CLOSED (7.26.0) | Gradle 직접 의존 시 무관 |
| #23324 openApiNullable + useJackson3 불가 | CLOSED (7.22.0) | 7.22.0 이상 사용 |

- 전반적으로 Kotlin 쪽 Boot 4 이슈가 많고, Java spring은 7.20~7.28 사이 꾸준히 보강됐습니다. Boot 4 + Jackson 3 지원은 "쓸 만한 수준"으로 판단합니다. 다만 oneOf, 다형성, nullable 조합은 버그가 잦으므로 스펙을 단순하게 유지하는 것이 핵심입니다.
- 3.1 스펙 지원 완성도는 이번 조사에서 확인하지 못했습니다. **확인 필요**: 모든 도구 호환을 우선한다면 OpenAPI 3.0.3으로 시작하는 것이 보수적인 선택입니다.

---

## 2. 대안 (Boot 4 지원이 약할 경우)

1. **수동 컨트롤러 + 테스트에서 스펙 검증**
   - `com.atlassian.oai:openapi-request-validator-mockmvc` 3.0.0 (Apache-2.0)
     - 기존 `com.atlassian.oai:swagger-request-validator-mockmvc`는 3.0.0에서 이 좌표로 relocation됐습니다(POM의 relocation 메시지 확인).
     - 부모 POM 기준 `spring.version` 7.0.7, `maven.compiler.release` 21, 내부적으로 Jackson 2.21.3 사용(테스트 스코프라 공존 가능).
     - mockmvc 모듈 POM에 `javax.servlet-api`가 보여 Boot 4(Jakarta Servlet 6.1) MockMvc와 실제로 동작하는지는 **확인 필요**합니다.
   - 장점: 생성기 버그와 무관합니다. 단점: 불일치가 컴파일이 아니라 테스트 시점에 드러나고, 테스트하지 않은 엔드포인트는 검증되지 않습니다.
2. **springdoc code-first (fallback)**
   - `org.springdoc:springdoc-openapi-starter-webmvc-api` / `-webmvc-ui` 3.2.1 (Maven Central 2026-11-20). POM이 Boot 4 모듈(`spring-boot-webmvc`)을 참조합니다. 라이선스는 Apache-2.0으로 알려져 있으나 **확인 필요**.
   - 이 경우 spec-first를 포기하게 됩니다. CI에서 `/v3/api-docs`를 덤프해 `api/openapi.yaml`과 diff하는 식으로 보완해야 합니다.
3. **결론**: 1.4 설정의 generator(interfaceOnly)를 기본으로 하세요. 인터페이스 시그니처 불일치는 컴파일 에러로 잡히고, 응답 본문 형태는 2-1 검증기로 보완하는 2단 구성을 권장합니다.

---

## 3. 프론트엔드 코드 생성기 비교 (React + TanStack Query)

| 항목 | openapi-typescript + openapi-fetch (+ openapi-react-query) | orval | @hey-api/openapi-ts |
|---|---|---|---|
| npm 최신 | openapi-typescript 7.13.0 / openapi-fetch 0.17.0 / openapi-react-query 0.5.4 (모두 2026-02-11) | 8.52.0 (2026-12-05) | 0.99.0 (2026-06-22), `next` 태그 0.0.0-next-20260930 |
| 라이선스 | MIT | MIT | MIT |
| 유지보수 | **2026-11-29 maintenance mode 공지**("no longer receiving future updates. Published versions will continue to work") | 매우 활발. 2026-12-05~07에도 커밋과 릴리스 있음, 열린 이슈 21개 | 0.x. 마지막 정식 publish 2026-06, 마지막 커밋 2026-09-30. 둔화 추세, 열린 이슈 684개 |
| 주간 다운로드(11/30~12/06) | openapi-typescript 약 1,993만 / openapi-fetch 약 1,977만 | 약 488만 | 약 884만 |
| 생성물 스타일 | `paths` 타입 1개 파일(런타임 코드 0). 호출은 `client.GET("/records/{id}", {params})`처럼 경로 문자열 기반 | 엔드포인트별 함수, `useXxx` 훅, `getXxxQueryKey`, `getXxxQueryOptions`, 모델 타입 파일. `tags-split` 모드로 태그별 분할, 선택적으로 MSW mock과 Zod 생성 | SDK 함수와 타입. TanStack 플러그인이 `xxxOptions()`(queryOptions)와 mutation 옵션 생성. 클라이언트 런타임(`client.gen.ts`)이 출력물에 포함됨(v0.73+) |
| 런타임 번들 영향 | openapi-fetch 약 6kB min(README 자체 표기) + react-query 어댑터 | 생성 코드 외 런타임 의존성 없음(`httpClient: 'fetch'` + 자체 mutator 사용 시). 엔드포인트 단위로 tree-shaking 가능 | 생성된 fetch 클라이언트 런타임 + SDK. 실측 크기 **확인 필요** |
| 기타 | 경로 문자열 API라 훅 이름 자동완성은 약함 | Node `>=22.18.0` 필요. prettier/typedoc은 optional peer. 개발 의존성 트리가 큼(esbuild, oxc-parser 등, 런타임 무관) | 설정 예시가 유료 플랫폼 입력(`hey-api/backend`)을 전면에 내세움. 로컬 파일 입력도 가능 |

- 번들 크기는 패키지별 실측(bundlephobia 등)을 하지 않았습니다. 위 수치는 README 표기 기준이며 **실측 확인 필요**합니다.
- **추천: orval** (`client: 'react-query'`, `httpClient: 'fetch'`, `mode: 'tags-split'`, `override.mutator`로 baseUrl, `credentials`, 에러 처리 공통화)
  - 이유 1: 세 후보 중 유일하게 활발히 유지보수됩니다.
  - 이유 2: TanStack Query 훅과 queryKey를 그대로 생성해 작은 SPA에서 보일러플레이트가 가장 적습니다.
  - 이유 3: 런타임 의존성이 `@tanstack/react-query`(npm 최신 5.108.6, MIT)뿐입니다.
  - 주의: 릴리스가 매우 잦으므로(주 2~3회) lockfile로 버전을 고정하고 업그레이드는 의도적으로 하세요.
- 예시 (`frontend/orval.config.ts`, 공식 문서 예시를 바탕으로 작성):
  ```ts
  import { defineConfig } from 'orval';
  export default defineConfig({
    movierecord: {
      input: { target: '../api/openapi.yaml' },
      output: {
        mode: 'tags-split',
        target: 'src/api/generated/endpoints.ts',
        schemas: 'src/api/generated/model',
        client: 'react-query',
        httpClient: 'fetch',
        override: { mutator: { path: 'src/api/http.ts', name: 'customFetch' } },
      },
    },
  });
  ```

---

## 4. 스펙 린트: Redocly CLI vs Spectral

| 항목 | Redocly CLI (`@redocly/cli`) | Spectral (`@stoplight/spectral-cli`) |
|---|---|---|
| 최신 / 라이선스 | 2.87.0 (2026-12-02) / MIT | 6.17.1 (2026-11-06) / Apache-2.0 |
| 활동 | 주 단위 릴리스, 활발 | 월 단위 릴리스, 유지 중 |
| 설정 | `redocly.yaml`: `extends: [recommended]` + 규칙별 severity | `.spectral.yaml`: `extends: spectral:oas` + JSONPath/함수 기반 커스텀 규칙 |
| 부가 기능 | `bundle`(분할 스펙을 단일 파일로), `build-docs`(정적 HTML 문서), `split`, `stats` | 린트 전용. 커스텀 룰 엔진이 강력함 |
| 주의 | 텔레메트리 수집. `REDOCLY_TELEMETRY=off` 또는 `redocly.yaml`에 `telemetry: off`로 끔(공식 문서) | 의존성에 `@scarf/scarf`(설치 통계) 포함. 비활성화 방법은 **확인 필요** |

- **추천: Redocly CLI.** 한 도구로 CI의 `lint`, 생성기 입력용 `bundle`, asciidoctor를 대체하는 `build-docs`(정적 API 문서)까지 처리할 수 있습니다. CI에서는 `REDOCLY_TELEMETRY=off`를 설정하세요. 커스텀 스타일 가이드를 많이 둘 계획이면 Spectral이 더 유연합니다.
- openapi-generator Gradle 플러그인의 `openApiValidate` 태스크는 구조 검증 수준입니다. 린트를 대체하지는 못하므로 보조로만 쓰세요.

---

## 5. Spring REST Docs 처리

> **적용 결과(PR #19, `feat/openapi-foundation`)**: 아래 1~3을 적용했습니다. `openapi-request-validator-mockmvc` 3.0.0은 Boot 4 MockMvc에서 그대로 동작했습니다(`PersonApiContractTest`). 스펙을 일부러 깨뜨리면 응답 검증이 실패하는 것도 확인했습니다. 4(문서 서빙)는 아직 적용하지 않았습니다.

현재 저장소 상태:
- `document(...)`는 `RecordControllerTest` 한 곳(Thymeleaf 폼과 리다이렉트 엔드포인트 6건)에서만 사용됩니다.
- `backend/src/docs/asciidoc` 디렉터리가 없어 `asciidoctor` 태스크가 실질적인 문서를 만들지 않습니다.
- 그런데도 `asciidoctor`가 `dependsOn test`로 연결돼 있습니다.

권장:
1. **asciidoctor 플러그인(`org.asciidoctor.jvm.convert`)과 `snippetsDir` 설정 제거**: 스펙이 단일 문서 소스가 되므로 HTML 문서는 `redocly build-docs api/openapi.yaml`로 만듭니다.
2. **REST Docs 의존성(`spring-boot-starter-restdocs`, `spring-restdocs-mockmvc`)과 `@AutoConfigureRestDocs`, `.andDo(document(...))` 제거**: 해당 MockMvc 테스트 자체는 Thymeleaf 화면의 행위 검증이므로 그대로 유지합니다.
3. **새 JSON API 컨트롤러 테스트는 계약 테스트로 작성**: 생성 인터페이스 구현으로 시그니처는 컴파일 시점에 보장됩니다. 응답 본문과 상태코드가 스펙과 맞는지는 `openapi-request-validator-mockmvc`(Boot 4 호환 **확인 필요**)의 MockMvc 매처로 검증합니다. 이 라이브러리가 호환되지 않으면 JSON Schema 검증으로 대체하세요. 예: `com.networknt:json-schema-validator`. 좌표, 라이선스, 버전 모두 **확인 필요**.
4. 개발 중 브라우저 문서가 필요하면 springdoc의 swagger-ui가 정적 스펙(`/openapi.yaml`)을 가리키게 하는 방법이 있습니다(설정 키 **확인 필요**). 또는 프론트 dev 서버에서 Redoc 정적 HTML을 서빙합니다.

---

## 출처

- openapi-generator spring 생성기 문서: https://openapi-generator.tech/docs/generators/spring/
- openapi-generator 릴리스: https://github.com/OpenAPITools/openapi-generator/releases (v7.28.0, 2026-11-26)
- SpringCodegen.java v7.28.0: https://github.com/OpenAPITools/openapi-generator/blob/v7.28.0/modules/openapi-generator/src/main/java/org/openapitools/codegen/languages/SpringCodegen.java
- PR #22854 (useSpringBoot4/useJackson3, 7.20.0): https://github.com/OpenAPITools/openapi-generator/pull/22854
- 이슈 #23324, #24975/#24990, #25249, #24198, #25789, #25463: https://github.com/OpenAPITools/openapi-generator/issues
- Gradle 플러그인 포털: https://plugins.gradle.org/plugin/org.openapi.generator
- Gradle 플러그인 README (Context7 `/openapitools/openapi-generator`)
- OpenRewrite 레시피(원문 미확인): https://docs.openrewrite.org/recipes/java/spring/boot4/migrateopenapigeneratortospringboot4
- jackson-databind-nullable: https://github.com/OpenAPITools/jackson-databind-nullable (README, releases), Maven Central metadata
- Spring Boot JSON 문서 (Context7 `/websites/spring_io_spring-boot`): https://docs.spring.io/spring-boot/reference/features/json.html , https://docs.spring.io/spring-boot/how-to/spring-mvc.html
- Spring Boot 4.0.5 BOM/스타터 POM: https://repo1.maven.org/maven2/org/springframework/boot/
- openapi-request-validator: https://repo1.maven.org/maven2/com/atlassian/oai/
- springdoc: https://repo1.maven.org/maven2/org/springdoc/springdoc-openapi-starter-webmvc-api/
- openapi-typescript README와 PR #2888(maintenance mode): https://github.com/openapi-ts/openapi-typescript
- orval 문서 (Context7 `/websites/orval_dev`): https://orval.dev/docs/guides/react-query/ , https://orval.dev/docs/reference/configuration/output/
- Hey API 문서 (Context7 `/websites/heyapi_dev`): https://heyapi.dev/docs/openapi/typescript/plugins/tanstack-query
- Redocly CLI 문서 (Context7 `/redocly/redocly-cli`): https://github.com/redocly/redocly-cli
- Spectral: https://github.com/stoplightio/spectral
- npm registry 메타데이터와 다운로드 통계: https://registry.npmjs.org/ , https://api.npmjs.org/downloads/
