<script setup lang="ts">
import { computed, type Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  Aim,
  Avatar,
  Collection,
  Connection,
  Cpu,
  DataBoard,
  Document,
  EditPen,
  Folder,
  Notebook,
  PieChart,
  Reading,
  Search,
  Setting,
  Stamp,
  Tickets,
  TrendCharts,
  Upload,
  User,
} from '@element-plus/icons-vue'
import { logout } from '@/api/auth'
import { useUserStore } from '@/stores/user'
import { ROLE_LABELS, SCOPE_LABELS } from '@/types'
import type { RouteMeta } from '@/router'

/**
 * 管理端布局（tasks 1.5.8）：侧栏按角色渲染、顶栏含数据范围胶囊与用户菜单、内容区 router-view。
 *
 * <p><b>菜单按角色过滤，但这只是可见性，明确不作安全边界</b>（6.1.3 / plan 7.1）。
 * 真正的权限边界在网关鉴权与服务端数据范围校验；前端隐藏的作用是
 * 「不让用户点到必然失败的按钮」，不是「挡住不该看的数据」。
 * 手改 URL 越权由 `router` 守卫跳 `/403`，取数越权由服务端 40301 经 `request.ts` 统一提示。
 *
 * <p><b>顶栏不放全局时间框</b>（2026-12-09 用户裁决）：各分析页的 FilterBar 已有
 * 「时间范围必选」的页内筛选，顶栏再放一份既占宽度又容易让人误以为全局生效。
 * 时间窗默认「近 12 个自然月」且**永远不是「全部时间」**，理由见 `stores/filter.ts`。
 *
 * <p><b>用户菜单是真实入口，不是装饰</b>：个人信息与修改密码都指向 `/profile`
 * （后者带 `?action=password` 让个人信息页直接弹开改密弹窗），退出登录清会话回登录页。
 *
 * <p>2026-12-08 风格对齐：深蓝网格侧栏、品牌区、学院信息块、紧凑导航与顶栏胶囊。
 * **只改模板与 scoped 样式**，菜单推导、角色过滤、退出登录逻辑一律未动。
 * 顶栏「数据范围」胶囊读的是 store 里的真实 `dataScope`，不写死「全域」文案。
 * <p>2026-12-09 去模板化：删掉全大写 tracked-out 副标题、中点机构串、侧栏辉光与顶栏投影；
 * 品牌副标题与分组标签改为正常字距的中文，深蓝方向按参考图保留。
 */
const route = useRoute()
const router = useRouter()
const user = useUserStore()

/** 分组的展示顺序：先分析（最常看），再治理（干活），再课程，最后系统 */
const GROUP_ORDER = ['分析', '治理', '课程', '系统', '个人'] as const

/**
 * 图标名 → 组件。路由表里只写名字（纯数据），组件在这一层解析。
 *
 * <p>用名字而不是直接引组件，是为了让 `router/index.ts` 不依赖图标库：
 * 换图标库只改这张表。代价是名字可能打错，故下面 `menu` 的计算里对未知名字
 * 在开发环境告警——静默渲染成空白最难查。
 */
const ICON_MAP: Record<string, Component> = {
  Aim,
  Avatar,
  Collection,
  Connection,
  Cpu,
  DataBoard,
  Document,
  EditPen,
  Folder,
  Notebook,
  PieChart,
  Reading,
  Search,
  Setting,
  Stamp,
  Tickets,
  TrendCharts,
  Upload,
  User,
}

interface MenuItem {
  path: string
  title: string
  group: string
  icon?: Component
  order: number
}

/**
 * 从路由表推导菜单，而不是另外维护一份菜单数组：
 * 两份清单必然漂移（加了路由忘了加菜单，或反过来），而路由表本来就是唯一事实。
 */
const menu = computed<MenuItem[]>(() => {
  const seen = new Set<string>()
  const items: MenuItem[] = []

  for (const record of router.getRoutes()) {
    const meta = record.meta as Partial<RouteMeta>
    if (!meta.inMenu || !meta.group || !meta.title) {
      continue
    }
    const roles = meta.roles
    if (roles && roles.length > 0 && !user.hasRole(...roles)) {
      continue
    }
    if (seen.has(record.path)) {
      continue
    }
    seen.add(record.path)

    let icon: Component | undefined
    if (meta.icon) {
      icon = ICON_MAP[meta.icon]
      // 只有开发环境告警：生产环境静默降级为「无图标」比抛错更合适，
      // 图标缺失不该让整页侧栏白掉。
      if (!icon && import.meta.env.DEV) {
        console.warn(`[AdminLayout] 路由 ${record.path} 的 icon "${meta.icon}" 不在 ICON_MAP 中`)
      }
    }

    items.push({
      path: record.path,
      title: meta.title,
      group: meta.group,
      icon,
      // 未声明 order 的排在本组末尾，不猜它的位置
      order: meta.order ?? Number.MAX_SAFE_INTEGER,
    })
  }

  return items.sort((a, b) => {
    const ga = GROUP_ORDER.indexOf(a.group as (typeof GROUP_ORDER)[number])
    const gb = GROUP_ORDER.indexOf(b.group as (typeof GROUP_ORDER)[number])
    if (ga !== gb) {
      return ga - gb
    }
    if (a.order !== b.order) {
      return a.order - b.order
    }
    return a.path.localeCompare(b.path)
  })
})

const groupedMenu = computed(() => {
  const map = new Map<string, MenuItem[]>()
  for (const item of menu.value) {
    const list = map.get(item.group) ?? []
    list.push(item)
    map.set(item.group, list)
  }
  return [...map.entries()]
})

function onLogout(): void {
  // 后端无 /logout 端点：auth.ts 的 logout() 只清前端会话，不发请求
  logout()
  ElMessage.success('已退出登录')
  void router.push('/login')
}

function goProfile(): void {
  void router.push('/profile')
}

/** 修改密码：带 action 参数让个人信息页打开弹窗，省一次「点进页面再找入口」。 */
function goChangePassword(): void {
  void router.push({ path: '/profile', query: { action: 'password' } })
}

const roleText = computed(() =>
  user.roles.length > 0
    ? user.roles.map((r) => ROLE_LABELS[r] ?? r).join('、')
    : '未分配角色',
)

const userInitial = computed(() => (user.displayName || user.roles[0] || 'U').slice(0, 1).toUpperCase())

/** 顶栏胶囊显示的是会话里真实的数据范围，不是装饰文案。 */
const scopeText = computed(() => SCOPE_LABELS[user.dataScope] ?? '未指定')
</script>

<template>
  <div class="layout">
    <aside class="sidebar">
      <div class="brand">
        <span class="brand-mark" aria-hidden="true">
          <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">
            <path d="M4 20V8l8-4 8 4v12" />
            <path d="M9 20v-5h6v5" />
            <path d="M8 10h.01M12 10h.01M16 10h.01" />
            <path d="M3 20h18" />
          </svg>
        </span>
        <span class="brand-copy">
          <span class="brand-text">产业人才智库</span>
          <span class="brand-subtitle">人才需求预测系统</span>
        </span>
      </div>

      <div class="school">
        <svg class="school-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">
          <path d="M12 3 4 6v6c0 4.4 3.2 7.6 8 9 4.8-1.4 8-4.6 8-9V6l-8-3Z" />
          <path d="m9 12 2 2 4-4" />
        </svg>
        <span class="school-copy">
          <span class="school-name">南京工业职业技术大学</span>
          <span class="school-detail">计算机与软件学院、人工智能学院</span>
        </span>
      </div>

      <nav class="nav">
        <section v-for="[group, items] in groupedMenu" :key="group" class="nav-section">
          <p class="nav-group">{{ group }}</p>
          <router-link
            v-for="item in items"
            :key="item.path"
            :to="item.path"
            class="nav-item"
            :class="{ active: route.path === item.path }"
            :aria-current="route.path === item.path ? 'page' : undefined"
          >
            <el-icon v-if="item.icon" class="nav-icon"><component :is="item.icon" /></el-icon>
            <span class="nav-label">{{ item.title }}</span>
          </router-link>
        </section>
      </nav>

      <footer class="sidebar-foot">© 2026 产业人才智库</footer>
    </aside>

    <div class="main">
      <header class="topbar">
        <div class="topbar-title">
          <span class="topbar-group">{{ (route.meta.group as string) || '工作台' }}</span>
          <span class="topbar-separator" aria-hidden="true">›</span>
          <span>{{ (route.meta.title as string) || '' }}</span>
        </div>

        <div class="topbar-tools">
          <span class="scope-chip" :title="`当前数据范围：${scopeText}`">
            <span class="scope-dot" aria-hidden="true"></span>{{ scopeText }}
          </span>

          <el-dropdown trigger="click">
            <span class="user-chip">
              <span class="user-avatar" aria-hidden="true">{{ userInitial }}</span>
              <span class="user-name">{{ user.displayName || roleText }}</span>
              <span class="user-caret" aria-hidden="true">⌄</span>
            </span>
            <template #dropdown>
              <el-dropdown-menu class="user-menu">
                <!-- 头部身份块：只读信息，不是可点的菜单项 -->
                <div class="menu-id">
                  <p class="menu-name">{{ user.displayName || '未提供展示名' }}</p>
                  <p class="menu-meta">{{ roleText }} · {{ scopeText }}</p>
                </div>
                <el-dropdown-item divided @click="goProfile">个人信息</el-dropdown-item>
                <el-dropdown-item @click="goChangePassword">修改密码</el-dropdown-item>
                <el-dropdown-item divided @click="onLogout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </header>

      <main class="content">
        <router-view />
      </main>
    </div>
  </div>
</template>

<style scoped>
/*
 * 布局分区（2026-12-08 风格对齐）。
 *
 * <p>参考图是「深蓝品牌面 + 浅色高密度工作区」：侧栏常驻海军蓝并带极淡的网格纹理，
 * 与内容区靠明度差分区，不靠一条描边。网格用 26px 的 repeating-linear-gradient，
 * 亮度压到 4.5%，只在近距离可见——它给深底一点「数据纸」的质感，不抢文字。
 *
 * <p>DOM 与菜单推导逻辑未动，只新增品牌区、学院信息块、数据范围胶囊与页脚四段静态外观。
 */
.layout {
  display: flex;
  height: 100%;
  background: var(--ti-color-bg);
}

.sidebar {
  width: var(--ti-sidebar-width);
  flex: 0 0 var(--ti-sidebar-width);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background:
    repeating-linear-gradient(0deg, var(--ti-brand-grid) 0 1px, transparent 1px 26px),
    repeating-linear-gradient(90deg, var(--ti-brand-grid) 0 1px, transparent 1px 26px),
    var(--ti-gradient-sidebar);
  /* 侧栏内沿一条极淡高光：深底与浅底直接相接时，交界处会显得「脏」 */
  box-shadow: inset -1px 0 0 var(--ti-brand-line);
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  height: 64px;
  flex: 0 0 64px;
  padding: 0 var(--ti-space-4);
  border-bottom: 1px solid var(--ti-brand-line);
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  flex: 0 0 34px;
  border: 1px solid rgba(255, 255, 255, 0.16);
  border-radius: var(--ti-radius-md);
  background: rgba(91, 155, 232, 0.2);
  color: #dceaff;
}

.brand-mark svg {
  width: 19px;
  height: 19px;
}

.brand-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.brand-text {
  font-size: var(--ti-font-lg);
  font-weight: 700;
  letter-spacing: 0.6px;
  color: var(--ti-brand-text);
  white-space: nowrap;
}

.brand-subtitle {
  font-size: 11px;
  line-height: 1.3;
  color: var(--ti-brand-text-faint);
  white-space: nowrap;
}

/* 学院信息块：深底上再叠一层半透明白，把「校 / 院」两级信息收成一块 */
.school {
  display: flex;
  align-items: flex-start;
  gap: var(--ti-space-2);
  margin: var(--ti-space-3) var(--ti-space-3) var(--ti-space-1);
  padding: 10px var(--ti-space-3);
  border: 1px solid var(--ti-brand-panel-border);
  border-radius: var(--ti-radius-md);
  background: var(--ti-brand-panel);
}

.school-icon {
  width: 15px;
  height: 15px;
  flex: 0 0 15px;
  margin-top: 2px;
  color: var(--ti-color-primary-light);
}

.school-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.school-name {
  font-size: var(--ti-font-sm);
  font-weight: 600;
  color: var(--ti-brand-text);
  white-space: nowrap;
}

.school-detail {
  font-size: 10px;
  line-height: 1.4;
  color: var(--ti-brand-text-faint);
}

.nav {
  flex: 1 1 auto;
  overflow-y: auto;
  padding: var(--ti-space-2) 10px var(--ti-space-3);
  scrollbar-width: thin;
  scrollbar-color: rgba(255, 255, 255, 0.18) transparent;
}

.nav::-webkit-scrollbar {
  width: 6px;
}

.nav::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.18);
  border-radius: 3px;
}

.nav::-webkit-scrollbar-track {
  background: transparent;
}

/* 分组之间用「留白 + 细线」切开：五个组连成一片 19 行会看不出分组 */
.nav-section + .nav-section {
  margin-top: var(--ti-space-2);
  padding-top: var(--ti-space-2);
  border-top: 1px solid var(--ti-brand-line);
}

.nav-group {
  margin: 0 0 6px;
  padding: 0 10px;
  font-size: 11px;
  font-weight: 600;
  line-height: 1.3;
  color: var(--ti-sidebar-group-text);
  user-select: none;
}

.nav-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 9px;
  height: 32px;
  padding: 0 10px;
  margin-bottom: 2px;
  border-radius: var(--ti-radius-sm);
  color: var(--ti-sidebar-text);
  font-size: 12.5px;
  line-height: 1.3;
  transition:
    background var(--ti-motion-fast) ease,
    color var(--ti-motion-fast) ease;
}

.nav-item:hover {
  background: var(--ti-sidebar-item-hover);
  color: var(--ti-sidebar-text-active);
  text-decoration: none;
}

/* 选中态：主色半透明块 + 左侧竖条。深底上只有半透明块会「陷下去」，竖条把它托住 */
.nav-item.active {
  background: var(--ti-sidebar-item-active);
  color: var(--ti-sidebar-text-active);
  font-weight: 600;
}

.nav-item.active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 50%;
  width: 2px;
  height: 18px;
  transform: translateY(-50%);
  border-radius: 0 2px 2px 0;
  background: #7db4ff;
}

/* 图标与文字同色：16px 线框在浅色下几乎糊掉，图标的意义就是「不读字也能认」 */
.nav-icon {
  flex: 0 0 auto;
  font-size: 14px;
  color: inherit;
  opacity: 0.92;
  transition:
    color var(--ti-motion-fast) ease,
    opacity var(--ti-motion-fast) ease;
}

.nav-item:hover .nav-icon,
.nav-item.active .nav-icon {
  opacity: 1;
}

.nav-label {
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.sidebar-foot {
  flex: 0 0 auto;
  padding: 10px var(--ti-space-4);
  border-top: 1px solid var(--ti-brand-line);
  font-size: 10px;
  color: var(--ti-brand-text-faint);
}

.main {
  flex: 1 1 auto;
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.topbar {
  height: var(--ti-header-height);
  flex: 0 0 var(--ti-header-height);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: var(--ti-space-4);
  padding: 0 var(--ti-space-5);
  background: var(--ti-color-bg-elevated);
  border-bottom: 1px solid var(--ti-color-border-strong);
}

/* 顶栏只保留轻量面包屑：当前分组退后，当前页面置前，避免与页内大标题重复。 */
.topbar-title {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  min-width: 0;
  font-size: var(--ti-font-md);
  letter-spacing: 0.2px;
  color: var(--ti-color-text);
  white-space: nowrap;
}

.topbar-group,
.topbar-separator {
  color: var(--ti-color-text-disabled);
  font-weight: 400;
}

.topbar-separator {
  font-size: var(--ti-font-lg);
  line-height: 1;
}

.topbar-title > span:last-child {
  overflow: hidden;
  text-overflow: ellipsis;
  font-weight: 600;
}

.topbar-tools {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
}

/* 数据范围胶囊：读 store 的真实值，绿点只表示「会话已就绪」，不宣称数据同步状态 */
.scope-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 26px;
  padding: 0 10px;
  border: 1px solid var(--ti-color-border);
  border-radius: 999px;
  background: var(--ti-color-bg-subtle);
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-xs);
  white-space: nowrap;
}

.scope-dot {
  width: 6px;
  height: 6px;
  flex: 0 0 6px;
  border-radius: 50%;
  background: var(--ti-color-success);
}

/* 用户入口做成一枚「可点的胶囊」，与右侧工具条上的日期框同高 */
.user-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 30px;
  padding: 0 var(--ti-space-3) 0 4px;
  cursor: pointer;
  border: 1px solid var(--ti-color-border);
  border-radius: 999px;
  background: var(--ti-color-bg-elevated);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
  transition:
    border-color var(--ti-motion-fast) ease,
    color var(--ti-motion-fast) ease,
    background var(--ti-motion-fast) ease;
}

.user-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 22px;
  height: 22px;
  flex: 0 0 22px;
  border-radius: 50%;
  background: var(--ti-color-primary-bg);
  color: var(--ti-color-primary);
  font-size: var(--ti-font-xs);
  font-weight: 600;
}

.user-name {
  max-width: 110px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.user-caret {
  font-size: var(--ti-font-md);
  line-height: 1;
  color: var(--ti-color-text-disabled);
}

.user-chip:hover {
  border-color: var(--ti-color-primary-light);
  background: var(--ti-color-bg-subtle);
  color: var(--ti-color-primary);
}

/*
 * 下拉菜单头部身份块：scoped 样式罩不到 teleport 到 body 的弹出层，
 * 走 el-dropdown-menu 的 class 挂全局选择器（本组件内部使用，不污染他处）。
 */
.user-menu .menu-id {
  padding: 10px var(--ti-space-4) 8px;
  border-bottom: 1px solid var(--ti-color-border);
  cursor: default;
}

.user-menu .menu-name {
  margin: 0;
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-text);
}

.user-menu .menu-meta {
  margin: 4px 0 0;
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-secondary);
}

.content {
  flex: 1 1 auto;
  overflow-y: auto;
  padding: var(--ti-space-5) var(--ti-space-6) 28px;
}

@media (max-width: 1100px) {
  .scope-chip {
    display: none;
  }
}

@media (max-width: 960px) {
  .topbar {
    padding: 0 var(--ti-space-4);
  }

  .content {
    padding: var(--ti-space-4);
  }
}

@media (max-width: 640px) {
  .sidebar {
    width: 64px;
    flex-basis: 64px;
  }

  .brand-copy,
  .school,
  .nav-group,
  .nav-label,
  .sidebar-foot {
    display: none;
  }

  .brand {
    justify-content: center;
    padding: 0;
  }

  .nav-item {
    justify-content: center;
    padding: 0;
  }

  .topbar-group,
  .topbar-separator {
    display: none;
  }
}
</style>
