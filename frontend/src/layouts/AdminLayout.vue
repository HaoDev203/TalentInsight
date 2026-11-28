<script setup lang="ts">
import { computed } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { useFilterStore } from '@/stores/filter'
import { ROLE_LABELS, SCOPE_LABELS, type RoleCode } from '@/types'
import type { RouteMeta } from '@/router'

/**
 * 管理端布局（tasks 1.5.8）：侧栏按角色渲染、顶栏含时间窗、内容区 router-view。
 *
 * <p><b>菜单按角色过滤，但这只是可见性</b>（plan 7.1）。真正的权限边界在网关与服务端；
 * 前端隐藏的作用是「不让用户点到必然失败的按钮」，不是「挡住不该看的数据」。
 *
 * <p><b>顶栏的时间窗与 `useFilterStore` 双向绑定</b>：各分析页共用同一份筛选态，
 * 否则用户在看板选了 6 月、切到技能分析又得重选一次，而两次的结论会悄悄不同源。
 * 时间窗默认为空——**不预填「全部时间」**，理由见 `stores/filter.ts` 的注释。
 */
const route = useRoute()
const router = useRouter()
const user = useUserStore()
const filter = useFilterStore()

/** 分组的展示顺序：先分析（最常看），再治理（干活），再课程，最后系统 */
const GROUP_ORDER = ['分析', '治理', '课程', '系统', '个人'] as const

interface MenuItem {
  path: string
  title: string
  group: string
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
    if (roles && roles.length > 0 && !user.hasRole(...(roles as RoleCode[]))) {
      continue
    }
    if (seen.has(record.path)) {
      continue
    }
    seen.add(record.path)
    items.push({ path: record.path, title: meta.title, group: meta.group })
  }

  return items.sort((a, b) => {
    const ga = GROUP_ORDER.indexOf(a.group as (typeof GROUP_ORDER)[number])
    const gb = GROUP_ORDER.indexOf(b.group as (typeof GROUP_ORDER)[number])
    if (ga !== gb) {
      return ga - gb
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
  user.clear()
  ElMessage.success('已退出登录')
  void router.push('/login')
}

const roleText = computed(() =>
  user.roles.length > 0 ? user.roles.map((r) => ROLE_LABELS[r]).join('、') : '未分配角色',
)
</script>

<template>
  <div class="layout">
    <aside class="sidebar">
      <div class="brand">
        <span class="brand-mark">TI</span>
        <span class="brand-text">TalentInsight</span>
      </div>

      <nav class="nav">
        <template v-for="[group, items] in groupedMenu" :key="group">
          <p class="nav-group">{{ group }}</p>
          <router-link
            v-for="item in items"
            :key="item.path"
            :to="item.path"
            class="nav-item"
            :class="{ active: route.path === item.path }"
          >
            {{ item.title }}
          </router-link>
        </template>
      </nav>
    </aside>

    <div class="main">
      <header class="topbar">
        <div class="topbar-title">{{ (route.meta.title as string) || '' }}</div>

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
              {{ user.displayName || roleText }}
            </span>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item disabled>{{ roleText }}</el-dropdown-item>
                <el-dropdown-item disabled>数据范围：{{ SCOPE_LABELS[user.dataScope] }}</el-dropdown-item>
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
.layout {
  display: flex;
  height: 100%;
}

.sidebar {
  width: var(--ti-sidebar-width);
  flex: 0 0 var(--ti-sidebar-width);
  background: var(--ti-color-bg-elevated);
  border-right: 1px solid var(--ti-color-border);
  display: flex;
  flex-direction: column;
  overflow-y: auto;
}

.brand {
  display: flex;
  align-items: center;
  gap: var(--ti-space-2);
  height: var(--ti-header-height);
  padding: 0 var(--ti-space-4);
  border-bottom: 1px solid var(--ti-color-border);
}

.brand-mark {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 26px;
  height: 26px;
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-primary);
  color: var(--ti-color-text-inverse);
  font-size: var(--ti-font-xs);
  font-weight: 700;
  letter-spacing: 0.5px;
}

.brand-text {
  font-size: var(--ti-font-lg);
  font-weight: 600;
  letter-spacing: 0.2px;
}

.nav {
  padding: var(--ti-space-3) var(--ti-space-2);
}

.nav-group {
  margin: var(--ti-space-3) 0 var(--ti-space-1);
  padding: 0 var(--ti-space-2);
  font-size: var(--ti-font-xs);
  color: var(--ti-color-text-disabled);
  letter-spacing: 0.4px;
}

.nav-item {
  display: block;
  padding: 7px var(--ti-space-3);
  margin-bottom: 2px;
  border-radius: var(--ti-radius-sm);
  color: var(--ti-color-text-secondary);
  font-size: var(--ti-font-md);
}

.nav-item:hover {
  background: var(--ti-color-bg-hover);
  text-decoration: none;
}

.nav-item.active {
  background: var(--ti-color-bg-hover);
  color: var(--ti-color-primary);
  font-weight: 600;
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
}

.topbar-title {
  font-size: var(--ti-font-lg);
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
  color: var(--ti-color-text-disabled);
  white-space: nowrap;
}

.user-chip {
  cursor: pointer;
  padding: 4px var(--ti-space-3);
  border-radius: var(--ti-radius-sm);
  background: var(--ti-color-bg-hover);
  font-size: var(--ti-font-sm);
  color: var(--ti-color-text-secondary);
}

.content {
  flex: 1 1 auto;
  overflow-y: auto;
  padding: var(--ti-space-5);
}
</style>
