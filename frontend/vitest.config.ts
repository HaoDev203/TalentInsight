import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vitest/config'
import vue from '@vitejs/plugin-vue'

/**
 * Vitest 配置（tasks 1.5.9）。
 *
 * 单独成文件而不是塞进 vite.config.ts：测试要 jsdom 与覆盖率，构建不要；
 * 放一起会让 `vite build` 也去加载 jsdom 相关插件，构建变慢且多一层无关依赖。
 *
 * `passWithNoTests` 由 package.json 的脚本传入（1.5.9 要求「无测试文件时退出码 0」），
 * 这里不写死——否则 1.5.10 之后加了用例，它反而会掩盖「测试文件没被匹配到」。
 */
export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  test: {
    environment: 'jsdom',
    globals: true,
    include: ['src/**/*.spec.ts'],
    coverage: {
      provider: 'v8',
      reporter: ['text', 'html'],
      include: ['src/api/**', 'src/stores/**', 'src/composables/**'],
    },
  },
})
