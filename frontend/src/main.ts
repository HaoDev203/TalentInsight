import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/dist/index.css'
import App from './App.vue'
import router from './router'
import './styles/global.css'
// 内容页共享排版基线：必须在 global.css 之后（--ti-* 变量由它定义）
import './styles/content-pages.css'

/**
 * 应用入口（tasks 1.5.1）。
 *
 * 顺序有讲究：先装 Pinia 再装 Router——路由守卫与 `request.ts` 的拦截器都会在
 * 首次导航/首次请求时用到 store，Pinia 没装好就调用 `useUserStore()` 会抛
 * `getActivePinia() was called but there was no active Pinia`。
 */
const app = createApp(App)

app.use(createPinia())
app.use(router)
app.use(ElementPlus, { locale: zhCn })

app.mount('#app')
