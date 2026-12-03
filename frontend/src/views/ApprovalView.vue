<script setup lang="ts">
import { APPROVALS_UNAVAILABLE, PERMS_UNAVAILABLE } from '@/api/system'

/**
 * 授权审批（tasks 6.11.3 / SCN-09 / REQ-34 / AC-41）。
 *
 * <p><b>本页端点缺失，如实呈现，不造界面。</b>`system.ts` 已把权限申请与授权审批登记为
 * 显式不可用（只保留取原因的常量，不提供可调用的成功路径）：tasks 4.7 只落了
 * User / Role / Param / Audit 四个 Controller，`/system/perm-requests` 与审批没有接口；
 * 领域层的两步审批（3.9.4 / `PermissionApprovalService`）没有被任何 Controller 暴露。
 *
 * <p><b>不伪造空列表与表单。</b>没有端点时渲染「待办 0 条」会被读成「没有申请要审」，
 * 渲染一张申请/审批表单则只能往不存在的 URL 提交或在前端假装成功。两者都违反
 * 「禁止把受限状态伪装成成功」。同理，本页不发起请求，因此也不显示加载中 / 查询失败 /
 * 无数据这三态——它们的取数结果都不存在，摆出来就是伪造；当前唯一真实状态是「端点不可用」。
 *
 * <p>下方约束是后端补齐后的核对项，不是本页已实现的功能。
 */
</script>

<template>
  <section class="page">
    <header class="head">
      <h2 class="title">授权审批</h2>
      <p class="subtitle">
        申请与生效分离、二级审批；驳回须填理由，申请态不生效，审批人不可自审。以下为待接入的核对项。
      </p>
    </header>

    <section class="notice" role="status">
      <p class="notice-title">端点缺失 · 本页不提供申请与审批操作</p>
      <p class="notice-line">{{ APPROVALS_UNAVAILABLE }}</p>
      <p class="notice-line">{{ PERMS_UNAVAILABLE }}</p>
      <p class="hint">
        登记偏差：tasks 4.7 只落了 User / Role / Param / Audit 四个 Controller；
        权限申请与授权审批没有接口。领域层 3.9.4 的两步审批已实现，但接口层未暴露，本页不能绕过去直连领域服务。
      </p>
      <p class="state">
        当前状态：端点不可用（未发起请求）。页面不调用 <code>listApprovals()</code> / <code>listPermRequests()</code>，
        它们会直接抛出不可用原因；这里只展示原因常量，避免「调用必然失败的端点」制造一次假请求。
      </p>
    </section>

    <section class="section">
      <h3 class="section-title">为什么这里没有列表和表单</h3>
      <ul class="list">
        <li>
          <strong>无待办列表</strong>：没有 <code>/system/perm-requests</code> 与审批端点，
          返回空数组会被读成「没有申请要审」；空列表与「取不到」是两回事。
        </li>
        <li>
          <strong>无申请 / 审批表单</strong>：提交只能打到不存在的 URL，或在前端假装成功；
          本页不渲染任何输入框、提交按钮、通过 / 驳回按钮。
        </li>
        <li>
          <strong>无加载 / 空 / 错误态</strong>：本页不取数，摆出「正在加载」「查询失败」「暂无数据」都是伪造。
          端点补齐后才按 <code>useAsync</code> 的三态接入。
        </li>
        <li>
          <strong>不显示「未生效」等状态</strong>：申请态只能来自真实申请记录，
          没有记录就不推断状态；也不把「端点缺失」画成一张空的状态表。
        </li>
      </ul>
    </section>

    <section class="section">
      <h3 class="section-title">后端补齐后须满足的约束（核对项，非本页实现）</h3>
      <ul class="list">
        <li>申请与生效表分离：审批通过前不得产生实际授权（REQ-34 / AC-41）。</li>
        <li>二级审批：系统管理员提交申请、安全管理员审批后生效，两步缺一不可（3.9.4）。</li>
        <li>驳回必须填理由；审批人不可自审（CK-57 / D-27）。</li>
        <li>冲突授权保存被拒时点名违反的约束（<code>SOF-HOLD-01/02/03</code>，BI-07），由账号与角色页展示。</li>
        <li>申请态不生效、审批动作本身可追溯，均需服务端按权限点全集裁决。</li>
      </ul>
      <p class="hint">
        判据 6.11.3「提交→审批两步走完」「未审批显示未生效」依赖上述端点，本轮按用户裁决登记偏差，不补后端、不改 SDD。
      </p>
    </section>
  </section>
</template>

<style scoped>
.page {
  max-width: var(--ti-content-max-width);
}

.head {
  margin-bottom: var(--ti-space-4);
}

.title {
  margin: 0;
  font-size: var(--ti-font-xl);
}

.subtitle,
.hint {
  margin: var(--ti-space-2) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.notice {
  margin-bottom: var(--ti-space-4);
  padding: var(--ti-space-4);
  border-left: 3px solid var(--ti-color-warning);
  border-radius: var(--ti-radius-md);
  background: var(--ti-color-warning-bg);
}

.notice-title {
  margin: 0 0 var(--ti-space-3);
  font-size: var(--ti-font-lg);
  font-weight: 600;
  color: var(--ti-color-warning-text);
}

.notice-line {
  margin: 0 0 var(--ti-space-2);
  font-size: var(--ti-font-md);
  font-weight: 600;
  color: var(--ti-color-warning-text);
}

.notice .hint,
.state {
  color: var(--ti-color-warning-text);
}

.state {
  margin: var(--ti-space-3) 0 0;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
}

.section {
  background: var(--ti-color-bg-elevated);
  border: 1px solid var(--ti-color-border);
  border-radius: var(--ti-radius-md);
  padding: var(--ti-space-4);
  margin-bottom: var(--ti-space-4);
}

.section-title {
  margin: 0;
  font-size: var(--ti-font-lg);
}

.list {
  margin: var(--ti-space-3) 0 0;
  padding-left: 18px;
  font-size: var(--ti-font-sm);
  line-height: var(--ti-line-normal);
  color: var(--ti-color-text-secondary);
}

.list li {
  margin-bottom: var(--ti-space-2);
}

.list strong {
  color: var(--ti-color-text);
}

code {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: var(--ti-font-xs);
  background: var(--ti-color-bg-hover);
  padding: 1px 4px;
  border-radius: var(--ti-radius-sm);
}
</style>
