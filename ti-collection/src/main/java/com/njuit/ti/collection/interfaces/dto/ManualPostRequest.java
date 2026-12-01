package com.njuit.ti.collection.interfaces.dto;

import java.time.LocalDateTime;

/**
 * 手工补录请求（`POST /posts`；plan 6.2；tasks 3.10.1、4.2.4）。
 *
 * <p>原始出处（originUrl）必填——spec :274 要求手工补录也须可溯源；来源渠道由服务端强制
 * 覆盖为「手工补录」（P-41 裁决），此处字段仅为 plan 6.2 的请求形态占位。
 *
 * <p><b>2026-12-01 补 4 个字段（tasks 4.2.4）</b>：plan 6.2 列的是「核心 Request」，
 * 而 `job_post` 的五条不变量要求企业名称、职位名称、工作城市、发布时间、所属企业职位
 * 齐全（{@code JobPost} 构造期强制）。只按 plan 6.2 那五个字段提交，任何一条都过不了
 * {@code RowValidator}——AC-05 的「该条入库」根本无法达成。补的是**领域本来就要求**的字段，
 * 不是新业务字段；plan 6.2 亦写明「字段级 schema 以 OpenAPI 为准」（4.8.2 落 doc）。
 *
 * @param sourceChannel       入参渠道；**服务端会覆盖为「手工补录」**，字段保留只为报文形状
 * @param collectedAt         本次采集/补录时刻
 * @param originUrl           原始出处，必填（DC-01）
 * @param originalPublishTime 原帖发布时间，不得晚于采集时间（{@code ck_post_14}）
 * @param jobTitleId          已存在的企业职位 id（`job_title` 归 governance 写，P-42）
 * @param enterpriseName      企业名称原文
 * @param title               职位名称原文
 * @param workCity            工作城市
 * @param jdText              原始 JD 文本
 */
public record ManualPostRequest(
        String sourceChannel,
        LocalDateTime collectedAt,
        String originUrl,
        LocalDateTime originalPublishTime,
        long jobTitleId,
        String enterpriseName,
        String title,
        String workCity,
        String jdText) {
}
