import { defineConfig } from 'orval';

// api/openapi.yaml(계약 원본)에서 react-query 훅과 모델 타입을 만든다.
// 출력은 src/api/generated/ 이고 커밋하지 않는다(.gitignore). npm 스크립트가 dev/build/test/typecheck 전에 실행한다.
export default defineConfig({
  murabel: {
    input: { target: '../api/openapi.yaml' },
    output: {
      mode: 'tags-split',
      target: 'src/api/generated/endpoints.ts',
      schemas: 'src/api/generated/model',
      client: 'react-query',
      httpClient: 'fetch',
      clean: true,
      // 스펙의 servers.url(/api)을 경로 앞에 붙인다.
      baseUrl: { getBaseUrlFromSpecification: true },
      override: {
        mutator: { path: 'src/api/http.ts', name: 'customFetch' },
        // 응답 래퍼({ data, status, headers }) 없이 본문 타입을 그대로 반환한다. 오류는 customFetch 가 ApiError 로 던진다.
        fetch: { includeHttpResponseReturnType: false },
      },
    },
  },
});
