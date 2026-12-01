package com.njuit.ti.collection.domain;

import com.njuit.ti.common.enums.EducationLevel;
import com.njuit.ti.common.enums.ExperienceLevel;
import com.njuit.ti.common.enums.SkillExtractState;
import com.njuit.ti.common.enums.SourceChannel;

import java.time.LocalDateTime;
import java.util.Objects;

/**
 * 发布帖（spec 附录 B.4、db-design §6.2.1 {@code job_post}）。
 *
 * <p>最小采集单元，也是去重对象。**一帖一行**：同一帖多次采集只覆盖更新，快照版本在原行自增
 * （BI-02 v2.0；{@code job_post_history} 已由 DB-CUT-08 裁撤，故本模块不再有 History 类）。
 *
 * <p>五条不变量在构造期落下：
 * <ol>
 *   <li>来源三要素：来源渠道 + 采集时间 + （原始链接 或 外部记录号）缺一即非法（DC-01）——
 *       无来源的数据不可追溯，事后无法判断它是采来的还是编的；</li>
 *   <li>发布时间不得晚于采集时间（{@code ck_post_14}）；</li>
 *   <li>{@code headcount} 缺失记 {@code null}，**不落 0**（DC-07）——数值列没有「未标注」
 *       这个枚举值可承载，填 0 会让「真的是 0」与「没填」不可区分，需求人数被少算；</li>
 *   <li>薪资上下限同空同非空且下限 ≤ 上限（{@code ck_post_16}）；</li>
 *   <li>快照版本 ≥ 1（{@code ck_post_20}）。</li>
 * </ol>
 *
 * <p>{@code statMonth} 由发布时间派生，**不接受外部传值**：统计月份一旦可外部指定，
 * 同一帖就能被写进任意月份，月度需求聚合会出现跨月重复计数。
 *
 * <p>对应 tasks 2.2.7 / 2.2.8。
 */
public final class JobPost {

    private final Long id;
    private final Long jobTitleId;
    private final SourceChannel sourceChannel;
    private final String sourceUrl;
    private final String externalNo;
    private final LocalDateTime originalPublishTime;
    private final LocalDateTime collectTime;
    private final String statMonth;
    private final String enterpriseNameRaw;
    private final String titleNameRaw;
    private final String workCity;
    private final Integer headcount;
    private final Integer salaryMin;
    private final Integer salaryMax;
    private final EducationLevel education;
    private final ExperienceLevel experience;
    private final String jdText;
    private final SkillExtractState skillExtractState;
    private final int snapshotVersion;
    private final int extractRetryCount;
    private final LocalDateTime extractNextRetryAt;
    private final LocalDateTime extractAt;

    /**
     * 采集侧构造（不含抽取簿记，等价于「未抽取、零重试」）。
     *
     * <p>抽取簿记三字段由 analysis 经回写接口置入（plan 6.2 的 {@code PUT /posts/skill-extract-status}），
     * 采集侧四条写入路径（模板导入 / 接口接入 / 手工补录 / 重采覆盖）生产的都是「刚入库」态，
     * 故保留这个不含簿记的构造器，避免每条路径都传三个 {@code 0/null}。
     */
    public JobPost(Long id, Long jobTitleId, SourceChannel sourceChannel, String sourceUrl, String externalNo,
                   LocalDateTime originalPublishTime, LocalDateTime collectTime,
                   String enterpriseNameRaw, String titleNameRaw, String workCity,
                   Integer headcount, Integer salaryMin, Integer salaryMax,
                   EducationLevel education, ExperienceLevel experience,
                   String jdText, SkillExtractState skillExtractState, int snapshotVersion) {
        this(id, jobTitleId, sourceChannel, sourceUrl, externalNo, originalPublishTime, collectTime,
                enterpriseNameRaw, titleNameRaw, workCity, headcount, salaryMin, salaryMax,
                education, experience, jdText, skillExtractState, snapshotVersion, 0, null, null);
    }

    /**
     * 全量构造（含抽取簿记三字段；tasks 4.2.3 的回写路径与 Phase 5 的 Mapper 用它复算聚合）。
     *
     * @param extractRetryCount  已重试次数，0 起；上限 5 由 {@code CK-19} 与
     *                           {@code ExtractRetryService} 共同守（后者负责算，这里只记）
     * @param extractNextRetryAt 下次可重试时刻；{@code null} = 不再自动重试（转人工或已终态）
     * @param extractAt          抽取完成时刻，由服务端置 {@code NOW}；非终态必须为空——
     *                           带着完成时刻却「未抽取」，会让「多久没抽出来」的统计失真
     */
    public JobPost(Long id, Long jobTitleId, SourceChannel sourceChannel, String sourceUrl, String externalNo,
                   LocalDateTime originalPublishTime, LocalDateTime collectTime,
                   String enterpriseNameRaw, String titleNameRaw, String workCity,
                   Integer headcount, Integer salaryMin, Integer salaryMax,
                   EducationLevel education, ExperienceLevel experience,
                   String jdText, SkillExtractState skillExtractState, int snapshotVersion,
                   int extractRetryCount, LocalDateTime extractNextRetryAt, LocalDateTime extractAt) {
        this.id = id;
        this.jobTitleId = requireArg(jobTitleId, "所属企业职位不能为空");
        this.sourceChannel = requireArg(sourceChannel, "来源渠道不能为空（DC-01）");

        String url = trimToNull(sourceUrl);
        String ext = trimToNull(externalNo);
        if (url == null && ext == null) {
            throw new IllegalArgumentException("原始链接与外部记录号至少填一个（DC-01）");
        }
        this.sourceUrl = url;
        this.externalNo = ext;

        this.originalPublishTime = Objects.requireNonNull(originalPublishTime, "发布时间不能为空");
        this.collectTime = Objects.requireNonNull(collectTime, "采集时间不能为空");
        if (originalPublishTime.isAfter(collectTime)) {
            throw new IllegalArgumentException("发布时间不得晚于采集时间（ck_post_14）");
        }
        this.statMonth = "%04d-%02d".formatted(originalPublishTime.getYear(),
                originalPublishTime.getMonthValue());

        this.enterpriseNameRaw = requireText(enterpriseNameRaw, "企业名称原文");
        this.titleNameRaw = requireText(titleNameRaw, "职位名称原文");
        this.workCity = requireText(workCity, "工作城市");

        if (headcount != null && headcount < 1) {
            throw new IllegalArgumentException("招聘人数必须 ≥ 1，缺失请传 null（DC-07）");
        }
        this.headcount = headcount;

        if ((salaryMin == null) != (salaryMax == null)) {
            throw new IllegalArgumentException("薪资上下限必须同时为空或同时有值（ck_post_16）");
        }
        if (salaryMin != null && salaryMin > salaryMax) {
            throw new IllegalArgumentException("薪资下限不得高于上限（ck_post_16）");
        }
        this.salaryMin = salaryMin;
        this.salaryMax = salaryMax;

        this.education = Objects.requireNonNull(education, "学历要求不能为空，缺失请传「未标注」");
        this.experience = Objects.requireNonNull(experience, "经验要求不能为空，缺失请传「未标注」");
        this.jdText = requireText(jdText, "原始 JD 文本");
        this.skillExtractState = Objects.requireNonNull(skillExtractState, "技能抽取状态不能为空");

        if (snapshotVersion < 1) {
            throw new IllegalArgumentException("快照版本必须 ≥ 1（ck_post_20）");
        }
        this.snapshotVersion = snapshotVersion;

        if (extractRetryCount < 0) {
            throw new IllegalArgumentException("抽取重试次数不能为负（ck_post_19）");
        }
        this.extractRetryCount = extractRetryCount;
        this.extractNextRetryAt = extractNextRetryAt;
        if (extractAt != null && skillExtractState == SkillExtractState.NOT_EXTRACTED) {
            throw new IllegalArgumentException(
                    "未抽取不得带抽取完成时刻（extract_at）：完成时刻只属于已抽取/无可抽取内容");
        }
        this.extractAt = extractAt;
    }

    /**
     * 按回写报文置值（tasks 4.2.3、plan 6.2 的 E-02 回写接口）。
     *
     * <p><b>置值而非自增</b>：报文里的 {@code retryCount} 是调用方算好的绝对值。
     * 若这里 {@code +1}，一次网络重放就多加一次，{@code CK-19} 的「5 次转人工」会被重试本身吃掉。
     *
     * <p><b>{@code extractAt} 由调用方（服务端）传入 {@code NOW}，不由本方法取时钟</b>：
     * 聚合保持无时钟依赖，退避与完成时刻的口径都在应用层，测试才能用固定 {@code Clock} 断言。
     *
     * <p><b>不触碰 {@code post_skill_tag}</b>：标签由 analysis 自己写（plan 6.2 的四点设计之末），
     * 采集侧只更新自己表上的三个状态列。
     */
    public JobPost withExtractState(SkillExtractState state, int retryCount,
                                    LocalDateTime nextRetryAt, LocalDateTime completedAt) {
        return new JobPost(id, jobTitleId, sourceChannel, sourceUrl, externalNo,
                originalPublishTime, collectTime, enterpriseNameRaw, titleNameRaw, workCity,
                headcount, salaryMin, salaryMax, education, experience, jdText,
                state, snapshotVersion, retryCount, nextRetryAt, completedAt);
    }

    /**
     * 重复采集覆盖更新：快照版本 +1，其余字段原样（一帖一行，BI-02）。
     *
     * <p>之所以不是「新增一条历史」，是因为 {@code job_post_history} 已裁撤——
     * 覆盖动作靠本方法自增版本 + 操作日志留痕，不再累积副本。
     */
    public JobPost reCollected(LocalDateTime newCollectTime) {
        return new JobPost(id, jobTitleId, sourceChannel, sourceUrl, externalNo,
                originalPublishTime, newCollectTime, enterpriseNameRaw, titleNameRaw, workCity,
                headcount, salaryMin, salaryMax, education, experience, jdText,
                skillExtractState, snapshotVersion + 1);
    }

    /**
     * 重复导入命中时的覆盖：**保留既有 id、采纳新内容、快照版本 +1**（plan 5.1、BI-02、AC-04）。
     *
     * <p>与 {@link #reCollected} 的区别在「内容取谁」：{@code reCollected} 是同一份帖子的
     * 再次采集（职位描述没变，只刷新采集时间与版本）；本方法用于<b>同一来源键、内容已更新</b>
     * 的再次导入——此时若沿用旧文本，用户改过的 JD 永远进不了库，界面上却显示「导入成功」。
     *
     * @param latest 本次导入解析出的新内容（id 为空）
     */
    public JobPost overwrittenBy(JobPost latest) {
        if (latest == null) {
            throw new IllegalArgumentException("覆盖用的新内容不能为空");
        }
        return new JobPost(id, latest.jobTitleId, latest.sourceChannel, latest.sourceUrl,
                latest.externalNo, latest.originalPublishTime, latest.collectTime,
                latest.enterpriseNameRaw, latest.titleNameRaw, latest.workCity,
                latest.headcount, latest.salaryMin, latest.salaryMax, latest.education,
                latest.experience, latest.jdText, latest.skillExtractState,
                snapshotVersion + 1);
    }

    public Long id() {
        return id;
    }

    public Long jobTitleId() {
        return jobTitleId;
    }

    public SourceChannel sourceChannel() {
        return sourceChannel;
    }

    public String sourceUrl() {
        return sourceUrl;
    }

    public String externalNo() {
        return externalNo;
    }

    public LocalDateTime originalPublishTime() {
        return originalPublishTime;
    }

    public LocalDateTime collectTime() {
        return collectTime;
    }

    /** 由发布时间派生，格式 {@code YYYY-MM}。 */
    public String statMonth() {
        return statMonth;
    }

    public String enterpriseNameRaw() {
        return enterpriseNameRaw;
    }

    public String titleNameRaw() {
        return titleNameRaw;
    }

    public String workCity() {
        return workCity;
    }

    /** 可为 {@code null}：{@code null} = 未标注，不是 0。 */
    public Integer headcount() {
        return headcount;
    }

    public Integer salaryMin() {
        return salaryMin;
    }

    public Integer salaryMax() {
        return salaryMax;
    }

    public EducationLevel education() {
        return education;
    }

    public ExperienceLevel experience() {
        return experience;
    }

    public String jdText() {
        return jdText;
    }

    public SkillExtractState skillExtractState() {
        return skillExtractState;
    }

    public int snapshotVersion() {
        return snapshotVersion;
    }

    public int extractRetryCount() {
        return extractRetryCount;
    }

    /** {@code null} = 不再自动重试（转人工或已终态），不是「立刻重试」。 */
    public LocalDateTime extractNextRetryAt() {
        return extractNextRetryAt;
    }

    /** 抽取完成时刻；非终态为 {@code null}。 */
    public LocalDateTime extractAt() {
        return extractAt;
    }

    private static String requireText(String value, String field) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(field + "不能为空");
        }
        return value.trim();
    }

    /** 必填对象为 null 时抛 {@link IllegalArgumentException} 而非 NPE——这是业务数据缺失，不是编程错误。 */
    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
