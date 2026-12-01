package com.njuit.ti.collection.interfaces.dto;

import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;

/**
 * 创建导入任务请求（`POST /import-tasks`；plan 6.2；tasks 3.10.1）。
 *
 * <p>纯数据契约：字段与 plan 6.2 接口清单逐字对应。格式校验注解（{@code @Valid}）在 Phase 4
 * 写 Controller、引入 validation starter 时加——此刻没有消费者，先加注解等于无主的依赖。
 * 模板结构的业务校验在 application 层（3.1.5 RowValidator），不放在 DTO。
 *
 * @param file          上传文件（Multipart，Controller 绑定）
 * @param sourceChannel 来源渠道编码
 * @param collectedAt   数据采集时刻
 */
public record ImportTaskCreateRequest(
        MultipartFile file,
        String sourceChannel,
        LocalDateTime collectedAt) {
}
