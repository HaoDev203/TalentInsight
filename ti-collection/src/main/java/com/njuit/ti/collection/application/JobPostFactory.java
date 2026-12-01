package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.enums.SourceChannel;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;

/**
 * 把已通过校验的一行文本装配成 {@link JobPost}（包内共用）。
 *
 * <p>三条入口（模板导入 / 接口接入 / 手工补录）都走这里，保证同一份文本装配出同样的聚合：
 * 学历与经验缺失落「未标注」（DDL 的 NOT NULL DEFAULT，DB-CF-07），技能抽取状态落
 * 「未抽取」（BI-09：AI 不可用时先入库、后补抽，不能因为抽取不可用就拒收）。
 *
 * <p><b>不做校验。</b>调用前提是 {@link RowValidator} 已判定该行通过；这里的
 * {@code IllegalArgumentException} 只应作为「校验漏了一条规则」的警报，不是常规分支。
 *
 * <p><b>{@code jobTitleId} 是入参而不是在这里建。</b>`job_title` 的写权限归 governance
 * （plan 4.1 权限表：`ti_collection` 只写 `job_post`/`import_task`/`post_snapshot`），
 * 采集侧只能拿到已存在的职位 id。谁负责在入库前建职位，是跨服务编排（缺口 P-42）。
 */
final class JobPostFactory {

    private JobPostFactory() {
    }

    static JobPost assemble(long jobTitleId, SourceChannel channel, Map<String, String> values) {
        if (jobTitleId < 1) {
            throw new IllegalArgumentException("企业职位 id 必须为正数：" + jobTitleId);
        }
        LocalDateTime publishTime = ImportValues.parseDateTime(
                ImportValues.text(values, "originalPublishTime"));
        LocalDateTime collectTime = ImportValues.parseDateTime(ImportValues.text(values, "collectTime"));
        if (publishTime == null || collectTime == null) {
            throw new IllegalArgumentException("发布时间或采集时间缺失/不可解析，该行不应到达装配阶段");
        }

        String headcountText = ImportValues.text(values, "headcount");
        Integer headcount = headcountText == null ? null : ImportValues.parseInt(headcountText);
        String salaryMinText = ImportValues.text(values, "salaryMin");
        String salaryMaxText = ImportValues.text(values, "salaryMax");

        return new JobPost(null, jobTitleId, channel,
                ImportValues.text(values, "sourceUrl"),
                ImportValues.text(values, "externalNo"),
                publishTime, collectTime,
                ImportValues.text(values, "enterpriseNameRaw"),
                ImportValues.text(values, "titleNameRaw"),
                ImportValues.text(values, "workCity"),
                headcount,
                salaryMinText == null ? null : ImportValues.parseInt(salaryMinText),
                salaryMaxText == null ? null : ImportValues.parseInt(salaryMaxText),
                educationOf(values),
                experienceOf(values),
                ImportValues.text(values, "jdText"),
                SkillExtractState.NOT_EXTRACTED,
                1);
    }

    private static EducationLevel educationOf(Map<String, String> values) {
        return Optional.ofNullable(ImportValues.text(values, "education"))
                .flatMap(EducationLevel::of)
                .orElse(EducationLevel.UNMARKED);
    }

    private static ExperienceLevel experienceOf(Map<String, String> values) {
        return Optional.ofNullable(ImportValues.text(values, "experience"))
                .flatMap(ExperienceLevel::of)
                .orElse(ExperienceLevel.UNMARKED);
    }
}
