/// <reference types="vitest/config" />
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    // 로컬 백엔드(./gradlew bootRun)로 API 를 넘긴다. 같은 오리진처럼 보이므로 CORS 설정이 필요 없다.
    // /images 는 헤더 로고처럼 Spring 정적 경로를 그대로 쓰는 이미지다(운영에서도 nginx 가 Spring 으로 넘긴다).
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: false },
      '/images': { target: 'http://localhost:8080', changeOrigin: false },
    },
  },
  build: {
    target: 'es2022',
    // Spring 정적 경로나 흔한 /assets/ 와 겹치지 않는 이름. 운영 nginx 가 이 접두사만 SPA 이미지로 보낸다.
    assetsDir: 'spa-assets',
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    // tokens.css 는 대비 검사(stubPaper.test.ts)가, Rail.module.css 는 가로 넘침 검사(Rail.test.tsx)가 ?raw 로 읽는다. 나머지 CSS 는 빈 값으로 둔다.
    css: { include: [/tokens\.css/, /Rail\.module\.css\?raw$/], modules: { classNameStrategy: 'non-scoped' } },
  },
});
