package com.njuit.ti.governance.domain;

import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.SourceChannel;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 发布帖只读投影（`job_post`；REQ-06/07/09、AC-07/08/09/10/12）。
 *
 * <p><b>为什么需要投影而不是直接引用 {@code JobPost}。</b>`job_post` 归 {@code ti-collection} 写，
 * 治理侧只有 SELECT（`V2__grants_and_views.sql` B-2 段已授 `ti_governance`）。plan 2.6 S-02 禁止
 * 业务模块之间出现类引用，跨服务也不能共享 DTO，所以治理侧只能持有自己的只读视图：**这一层不写库、
 * 不做覆盖更新、不派生统计**，只把质检与溯源需要的列搬过来。
 *
 * <p>与 {@code JobPost} 的分工：那边管「写入时的五条不变量」（来源三要素、时序、人数、薪资、版本）；
 * 这边管「读出来之后能不能被检测与回溯」。故本类只校验**读模型必须成立的事实**（主键、来源三要素、
 * 枚举非空、人数与薪资的 CHECK），不在治理侧重复实现采集侧的入库校验——两处各写一遍，
 * 迟早会在某一条上分叉。
 *
 * <p>{@link #asRow()} 供受控条件表达式（{@code ConditionExpr}）求值：规则的 {@code condition_expr}
 * 只有列名与字面值，没有对象图，必须先摊平成「列名 → 文本」。`null` 保持 `null`（不转空串）——
 * 「IS NULL」与「= ''」在数据字典里是两件事（DC-07）。
 *
 * <p>对应 tasks 2.5.1（端口）、3.2.4 / 3.2.10。
 */
public record PostRecord(Long id, Long jobTitleId, SourceChannel sourceChannel, String sourceUrl,
                         String externalNo, LocalDateTime originalPublishTime, LocalDateTime collectTime,
                         String enterpriseNameRaw, String titleNameRaw, String workCity,
                         Integer headcount, Integer salaryMin, Integer salaryMax,
                         EducationLevel education, ExperienceLevel experience, int snapshotVersion) {

    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    public PostRecord {
        if (id == null) {
            throw new IllegalArgumentException("发布帖 id 不能为空");
        }
        if (jobTitleId == null) {
            throw new IllegalArgumentException("所属企业职位不能为空（FK-06）");
        }
        if (sourceChannel == null) {
            throw new IllegalArgumentException("来源渠道不能为空（DC-01）");
        }
        String url = trimToNull(sourceUrl);
        String ext = trimToNull(externalNo);
        if (url == null && ext == null) {
            throw new IllegalArgumentException("原始链接与外部记录号至少填一个（ck_post_80）");
        }
        sourceUrl = url;
        externalNo = ext;
        if (originalPublishTime == null || collectTime == null) {
            throw new IllegalArgumentException("原始发布时间与采集时间都不能为空（ck_post_14）");
        }
        if (originalPublishTime.isAfter(collectTime)) {
            throw new IllegalArgumentException("发布时间不得晚于采集时间（ck_post_14）");
        }
        enterpriseNameRaw = requireText(enterpriseNameRaw, "企业名称原文");
        titleNameRaw = requireText(titleNameRaw, "职位名称原文");
        workCity = requireText(workCity, "工作城市");
        if (headcount != null && headcount < 1) {
            throw new IllegalArgumentException("招聘人数必须 ≥ 1，缺失请传 null（ck_post_15）");
        }
        if ((salaryMin == null) != (salaryMax == null)) {
            throw new IllegalArgumentException("薪资上下限必须同时为空或同时有值（ck_post_16）");
        }
        if (salaryMin != null && salaryMin > salaryMax) {
            throw new IllegalArgumentException("薪资下限不得高于上限（ck_post_16）");
        }
        if (education == null || experience == null) {
            throw new IllegalArgumentException("学历与经验为 NOT NULL，缺失应落「未标注」（DB-CF-07）");
        }
        if (snapshotVersion < 1) {
            throw new IllegalArgumentException("采集版本必须 ≥ 1（ck_post_20）");
        }
    }

    /**
     * 摊平成「列名 → 文本」，供受控条件表达式求值。
     *
     * <p>列名用数据库列名而非属性名：规则里的 {@code condition_expr} 由管理界面按数据字典填写，
     * 若这里改成 Java 属性名，同一张表就会出现两套叫法（{@code headcount} 与 {@code headCount}），
     * 规则「看起来配好了」却永远不命中。
     */
    public Map<String, String> asRow() {
        Map<String, String> row = new LinkedHashMap<>();
        row.put("enterpriseNameRaw", enterpriseNameRaw);
        row.put("titleNameRaw", titleNameRaw);
        row.put("workCity", workCity);
        row.put("headcount", headcount == null ? null : headcount.toString());
        row.put("salaryMin", salaryMin == null ? null : salaryMin.toString());
        row.put("salaryMax", salaryMax == null ? null : salaryMax.toString());
        row.put("education", education.code());
        row.put("experience", experience.code());
        row.put("sourceChannel", sourceChannel.code());
        row.put("sourceUrl", sourceUrl);
        row.put("externalNo", externalNo);
        row.put("collectTime", ISO.format(collectTime));
        row.put("originalPublishTime", ISO.format(originalPublishTime));
        return row;
    }

    /** 溯源三要素（AC-12）：渠道 → 采集时间 → 原始出处。 */
    public Provenance provenance() {
        return new Provenance(sourceChannel, collectTime,
                sourceUrl != null ? sourceUrl : "外部记录号：" + externalNo);
    }

    /**
     * 原始出处三要素。
     *
     * @param origin 原始链接；接口接入无链接时退化为「外部记录号：xxx」，不给空串——
     *               空串在台账上看起来像「没查到」，而实际是「这类来源本来就没有链接」
     */
    public record Provenance(SourceChannel channel, LocalDateTime collectTime, String origin) {
    }

    private static String requireText(String value, String field) {
        String text = trimToNull(value);
        if (text == null) {
            throw new IllegalArgumentException(field + "不能为空");
        }
        return text;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
