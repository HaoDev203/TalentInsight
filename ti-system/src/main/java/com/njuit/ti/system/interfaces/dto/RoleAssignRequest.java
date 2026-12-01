package com.njuit.ti.system.interfaces.dto;

import java.util.Set;

/**
 * 角色分配请求（`PUT /system/users/{id}/roles`；tasks 4.7.2）。
 *
 * <p>只有 `roles`，**没有 `userId`**：目标账号来自路径，报文里再带一个 id 只会带来「两个 id 不一致
 * 时听谁的」这个问题，而无论怎么答都会有人写错。
 *
 * <p>语义是**全量替换**（授权界面「勾完提交」）：增量语义下取消一个角色要另开一个接口，
 * 而漏传一项就等于「不取消」，权限会只增不减。
 */
public record RoleAssignRequest(Set<String> roles) {
}
