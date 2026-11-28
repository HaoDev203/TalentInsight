/// <reference types="vite/client" />

declare module '*.vue' {
  import type { DefineComponent } from 'vue'
  const component: DefineComponent<Record<string, unknown>, Record<string, unknown>, unknown>
  export default component
}

interface ImportMetaEnv {
  /** 接口前缀。与 Nginx 的 location /api 同源（plan 6.4） */
  readonly VITE_API_BASE_URL: string
  /** 开发期 /api 代理目标，默认指向网关 8080 */
  readonly VITE_API_PROXY_TARGET?: string
}

interface ImportMeta {
  readonly env: ImportMetaEnv
}
