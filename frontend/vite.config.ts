/// <reference types="vitest/config" />
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    // 로컬 백엔드(./gradlew bootRun)로 API 를 넘긴다. 같은 오리진처럼 보이므로 CORS 설정이 필요 없다.
    // 헤더·푸터 로고(/images/*)는 public/images/ 의 파일이라 개발 서버가 직접 준다(운영에서는 nginx 가 이미지 안의 파일을 준다).
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: false },
    },
  },
  build: {
    target: 'es2022',
    // 흔한 /assets/ 와 겹치지 않는 이름. 운영 nginx 가 이 접두사를 장기 캐시로 준다(public/ 의 파일은 dist/ 바로 아래로 복사된다).
    assetsDir: 'spa-assets',
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    // tokens.css 는 대비 검사(stubPaper.test.ts)가, Rail.module.css 는 가로 넘침 검사(Rail.test.tsx)가 ?raw 로 읽는다. 나머지 CSS 는 빈 값으로 둔다.
    css: { include: [/tokens\.css/, /Rail\.module\.css\?raw$/], modules: { classNameStrategy: 'non-scoped' } },
  },
});
