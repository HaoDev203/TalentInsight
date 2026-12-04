<script setup lang="ts">
import { computed, type Component } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  Aim,
  Avatar,
  Collection,
  Connection,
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
import { useFilterStore } from '@/stores/filter'
import { ROLE_LABELS, SCOPE_LABELS } from '@/types'
import type { RouteMeta } from '@/router'

/**
 * 管理端布局（tasks 1.5.8）：侧栏按角色渲染、顶栏含时间窗、内容区 router-view。
 *
 * <p><b>菜单按角色过滤，但这只是可见性，明确不作安全边界</b>（6.1.3 / plan 7.1）。
 * 真正的权限边界在网关鉴权与服务端数据范围校验；前端隐藏的作用是
 * 「不让用户点到必然失败的按钮」，不是「挡住不该看的数据」。
 * 手改 URL 越权由 `router` 守卫跳 `/403`，取数越权由服务端 40301 经 `request.ts` 统一提示。
 *
 * <p><b>顶栏的时间窗与 `useFilterStore` 双向绑定</b>：各分析页共用同一份筛选态，
 * 否则用户在看板选了 6 月、切到技能分析又得重选一次，而两次的结论会悄悄不同源。
 * 时间窗默认「近 12 个自然月」且**永远不是「全部时间」**，理由见 `stores/filter.ts` 的注释。
 * 顶栏只回显、不初始化：默认值由 store 一处给出，避免两处各算一次日期。
 */
const route = useRoute()
const router = useRouter()
const user = useUserStore()
const filter = useFilterStore()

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

/** el-date-picker 需要数组形态，store 里存的是两个独立字段 */
const timeRange = computed<[string, string] | null>({
  get: () =>
    filter.state.startDate && filter.state.endDate
      ? [filter.state.startDate, filter.state.endDate]
      : null,
  set: (value) => {
    if (value && value.length === 2) {
      filter.setTimeRange(value[0], value[1])
    } else {
      filter.setTimeRange(null, null)
    }
  },
})

function onLogout(): void {
  // 后端无 /logout 端点：auth.ts 的 logout() 只清前端会话，不发请求
  logout()
  ElMessage.success('已退出登录')
  void router.push('/login')
}

const roleText = computed(() =>
  user.roles.length > 0
    ? user.roles.map((r) => ROLE_LABELS[r] ?? r).join('、')
    : '未分配角色',
)

const userInitial = computed(() => (user.displayName || user.roles[0] || 'U').slice(0, 1).toUpperCase())
</script>

<template>
  <div class="layout">
    <aside class="sidebar">
      <div class="brand">
        <span class="brand-mark">TI</span>
        <span class="brand-copy">
          <span class="brand-text">TalentInsight</span>
          <span class="brand-subtitle">数据人才预测平台</span>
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
    </aside>

    <div class="main">
      <header class="topbar">
        <div class="topbar-title">
          <span class="topbar-group">{{ (route.meta.group as string) || '工作台' }}</span>
          <span class="topbar-separator" aria-hidden="true">/</span>
          <span>{{ (route.meta.title as string) || '' }}</span>
        </div>

        <div class="topbar-tools">
          <el-date-picker
            v-model="timeRange"
            type="daterange"
            value-format="YYYY-MM-DD"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            size="small"
            class="time-range"
          />
          <span class="range-hint">{{ filter.summary }}</span>

          <el-dropdown trigger="click">
            <span class="user-chip">
              <span class="user-avatar" aria-hidden="true">{{ userInitial }}</span>
              <span class="user-name">{{ user.displayName || roleText }}</span>
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>{{ roleText }}</el-dropdown-item>
                <el-dropdown-item disabled>数据范围：{{ SCOPE_LABELS[user.dataScope] ?? '未指定' }}</el-dropdown-item>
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
 * 布局分区（2026-12-03 视觉整理）。
 *
 * <p>原方案是「白侧栏 + 1px 灰线」贴白顶栏，导航区与工作区明度相同，只能靠一条线分界，
 * 整屏读起来像一张大表。现在侧栏常驻深蓝、内容区浅灰留白：两区靠明度差分区，
 * 边框退为次要线索。改动只在样式层，DOM 与菜单推导逻辑未动。
 */
.layout {
  display: flex;
  height: 100%;
  background: var(--ti-color-bg);
}

.sidebar {
  width: var(--ti-sidebar-width);
  flex: 0 0 var(--ti-sidebar-width);
  background: var(--ti-gradient-sidebar);
  /* 侧栏内沿一条极淡高光：深底与浅底直接相接时，交界处会显得「脏」 */
  box-shadow: inset -1px 0 0 rgba(255, 255, 255, 0.06);
  display: flex;
  flex-direction: column;
  /* 滚动交给 .nav：品牌区固定，菜单再长也不会把 Logo 滚走 */
  overflow: hidden;
}

.brand {
  display: flex;
  align-items: center;
  gap: 10px;
  height: var(--ti-header-height);
  flex: 0 0 var(--ti-header-height);
  padding: 0 var(--ti-space-4) 0 var(--ti-space-5);
  border-bottom: 1px solid var(--ti-sidebar-border);
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 30px;
  height: 30px;
  flex: 0 0 30px;
  border-radius: 9px;
  background: var(--ti-gradient-brand);
  box-shadow: var(--ti-shadow-brand);
  color: var(--ti-color-text-inverse);
  font-size: var(--ti-font-xs);
  font-weight: 700;
  letter-spacing: 0.5px;
}

.brand-copy {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.brand-text {
  font-size: var(--ti-font-md);
  font-weight: 600;
  letter-spacing: 0.2px;
  color: var(--ti-sidebar-text-active);
}

.brand-subtitle {
  font-size: 10px;
  line-height: 1.3;
  letter-spacing: 0.5px;
  color: var(--ti-sidebar-group-text);
}

.nav {
  flex: 1 1 auto;
  overflow-y: auto;
  padding: var(--ti-space-3) 10px var(--ti-space-4);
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

/*
 * 分组之间用「留白 + 细线」切开。
 * 原来的实现只靠 12px 外边距，五个组在视觉上连成一片 19 行，
 * 用户反馈「看不出分组」正是这个原因。深底上细线改为半透明白，
 * 用灰线会在深蓝上形成一条突兀的亮边。
 */
.nav-section + .nav-section {
  margin-top: var(--ti-space-2);
  padding-top: var(--ti-space-2);
  border-top: 1px solid var(--ti-sidebar-border);
}

/*
 * 分组标题。
 * 原色 --ti-color-text-disabled(#9aa2ad) 在白底上对比度约 2.6:1，
 * 低于 WCAG AA 对 12px 文字要求的 4.5:1，实际效果是「几乎看不见」——
 * 等于分组功能失效。深底方案改用半透明白（约 5:1）+ 600 字重 + 字距，
 * 不谈审美先谈能不能读。
 */
.nav-group {
  margin: 0 0 6px;
  padding: 0 10px;
  font-size: 11px;
  font-weight: 600;
  line-height: 1.3;
  letter-spacing: 1.2px;
  color: var(--ti-sidebar-group-text);
  user-select: none;
}

.nav-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  margin-bottom: 2px;
  border-radius: 8px;
  color: var(--ti-sidebar-text);
  font-size: var(--ti-font-md);
  line-height: 20px;
  transition:
    background var(--ti-motion-fast) ease,
    color var(--ti-motion-fast) ease;
}

.nav-item:hover {
  background: var(--ti-sidebar-item-hover);
  color: var(--ti-sidebar-text-active);
  text-decoration: none;
}

/* 选中态：主色半透明块 + 内描边。深底上只有半透明块会「陷下去」，描边把它托住 */
.nav-item.active {
  background: var(--ti-sidebar-item-active);
  box-shadow: inset 0 0 0 1px rgba(120, 168, 255, 0.18);
  color: var(--ti-sidebar-text-active);
  font-weight: 600;
}

/* 左侧竖条：窄栏里「哪一行是当前页」靠底色不够，加一个不占布局的定位锚点 */
.nav-item.active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 50%;
  width: 3px;
  height: 18px;
  transform: translateY(-50%);
  border-radius: 0 3px 3px 0;
  background: var(--ti-color-primary-light);
  box-shadow: 0 0 8px rgba(91, 143, 249, 0.7);
}

/*
 * 图标与文字同色。
 * 起初把图标压到 text-disabled（比文字淡一档），实测 16px 线框在浅色下几乎糊掉，
 * 等于 19 个图标一个也没起作用——图标的意义就是「不读字也能认」，看不清就不如不放。
 */
.nav-icon {
  flex: 0 0 auto;
  font-size: 16px;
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
  border-bottom: 1px solid var(--ti-color-border);
  /* 内容区滚动时顶栏不动，靠一层极浅投影把下方内容「压」回去 */
  box-shadow: 0 1px 3px rgba(16, 24, 40, 0.04);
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

.topbar-title > span:last-child {
  overflow: hidden;
  text-overflow: ellipsis;
  font-weight: 600;
}

.topbar-tools {
  display: flex;
  align-items: center;
  gap: var(--ti-space-3);
}

.time-range {
  width: 240px;
}

.range-hint {
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-secondary);
  white-space: nowrap;
}

/* 用户入口做成一枚「可点的胶囊」，与右侧工具条上的日期框同高，不再是一块灰底文字 */
.user-chip {
  display: inline-flex;
  align-items: center;
  gap: var(--ti-space-2);
  height: 32px;
  padding: 0 var(--ti-space-3) 0 var(--ti-space-2);
  cursor: pointer;
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-sm);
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
  max-width: 120px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.user-chip:hover {
  border-color: var(--ti-color-primary-light);
  background: var(--ti-color-bg-subtle);
  color: var(--ti-color-primary);
}

.content {
  flex: 1 1 auto;
  overflow-y: auto;
  padding: var(--ti-space-5) var(--ti-space-6) var(--ti-space-6);
}

@media (max-width: 960px) {
  .range-hint,
  .time-range {
    display: none;
  }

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
  .nav-group,
  .nav-label {
    display: none;
  }

  .brand {
    justify-content: center;
    padding: 0;
  }

  .nav-item {
    justify-content: center;
    padding: 10px 0;
  }

  .topbar-group,
  .topbar-separator {
    display: none;
  }
}
</style>
