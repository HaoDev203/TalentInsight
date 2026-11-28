import { fileURLToPath, URL } from 'node:url'
import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

/**
 * Vite 配置（tasks 1.5.1）。
 *
 * 两点值得说明：
 * 1. `@` 别名与 tsconfig 的 `paths` 必须同时配，少一边就是「编辑器能跳转、构建报找不到」，
 *    或者反过来。vitest.config.ts 里也要再写一次——vitest 不读 vite.config 的 alias
 *    （本文件用 defineConfig 的闭包形式拿 env，vitest 另有自己的配置入口）。
 * 2. 开发期把 /api 代理到网关而不是直连各服务：前端只认一个源，
 *    与生产环境 Nginx 的 location /api 同构（plan 6.4），避免「开发能跑、上线 404」。
 */
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')

  return {
    plugins: [vue()],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
    },
    server: {
      port: 5173,
      proxy: {
        '/api': {
          target: env.VITE_API_PROXY_TARGET || 'http://127.0.0.1:8080',
          changeOrigin: true,
        },
      },
    },
    build: {
      outDir: 'dist',
      // 生产不产 sourcemap：校内单机部署，产物越小越好；排障靠后端的 traceId 链路
      sourcemap: false,
      chunkSizeWarningLimit: 1200,
    },
  }
})
