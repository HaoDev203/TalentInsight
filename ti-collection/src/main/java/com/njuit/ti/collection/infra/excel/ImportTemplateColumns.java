package com.njuit.ti.collection.infra.excel;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 导入模板的列定义（tasks 5.3.2 / 5.3.3；SCN-01、REQ-01、AC-01）。
 *
 * <p><b>单一事实来源</b>：{@link ImportTemplateParser} 靠它认表头，
 * {@link ImportTemplateExporter} 靠它生成模板与字段说明。两者共用一份定义，
 * 「说明与列一一对应」「示例行能被解析读回」才是结构保证，而不是两份清单碰巧写的一样。
 *
 * <p><b>别名表为什么在这里而不在解析器里</b>：业务人员在导入向导里改映射（3.1.3）
 * 与解析器认表头用的是同一批写法；写在解析器内部会让向导那套口径无从复用。
 * 这里与 {@code CollectionConfig.defaultHeaderAliases()} 的 12 个系统列保持一致
 * （{@link ImportTemplateParserTest} 有一条断言钉住这一点，防止两处漂移）。
 *
 * <p><b>不落库</b>：{@code imp_field_map} 已由 db-design DB-CUT-02 裁撤，
 * 原文即写明「字段对应关系属实现细节，映射规则写在解析器的列定义常量里」。
 */
public final class ImportTemplateColumns {

    /** 单元格文本上限，超过则截断并告警（不静默截断）。 */
    public static final int MAX_CELL_LENGTH = 500;

    /**
     * 系统列 → 该列在模板里可能出现的表头写法（首个为标准表头）。
     *
     * <p>标准表头自己也列进来：模板里直接写「职位名称」时就该命中，
     * 不能因为「那是标准写法所以不用配」而落到人工映射。
     * 三处刻意安排了别名，供 5.3.1 的「三类表头别名各一例」验证。
     * 2026-12-06 补 `experience` 的「经验」：这是模板里最常见的短写法，缺了会让
     * 整整一列落到「待人工」——字段映射建议的价值正是把这些列一次性认出来。
     */
    public static final Map<String, List<String>> HEADER_ALIASES = Map.ofEntries(
            Map.entry("titleNameRaw", List.of("职位名称", "岗位名称", "招聘职位")),
            Map.entry("enterpriseNameRaw", List.of("企业名称", "公司名称", "单位名称")),
            Map.entry("workCity", List.of("工作城市", "城市", "工作地点")),
            Map.entry("sourceUrl", List.of("原始链接", "链接", "来源链接")),
            Map.entry("externalNo", List.of("外部编号", "岗位编号")),
            Map.entry("headcount", List.of("招聘人数", "人数")),
            Map.entry("salaryMin", List.of("薪资下限", "最低薪资")),
            Map.entry("salaryMax", List.of("薪资上限", "最高薪资")),
            Map.entry("education", List.of("学历要求", "学历")),
            Map.entry("experience", List.of("经验要求", "工作经验", "经验")),
            Map.entry("jdText", List.of("职位描述", "岗位职责", "JD")),
            Map.entry("originalPublishTime", List.of("发布时间", "发布日期")));

    /** 模板必填列：缺任何一列，整批在格式级就失败（与逐行缺失区分）。 */
    public static final Set<String> REQUIRED_FIELDS =
            Set.of("titleNameRaw", "enterpriseNameRaw", "workCity");

    /**
     * 由**服务端补齐**、不参与字段映射的系统列。
     *
     * <p>{@code 来源渠道} 与 {@code 采集时间} 是来源三要素（BI-01）的一部分，由受理接口
     * 与解析编排统一写入（{@code ImportJobRunner#withProvenance}），**不采信表里的值**——
     * 否则用户随手写个渠道就能改写数据血缘。模板里保留这两列只为「导出后可原样回填」。
     *
     * <p>所以它们不是「无法识别的表头」：{@code FieldMappingSuggestService} 若把它们当未识别，
     * 每次对标准模板出建议都会白调一次模型。映射面板也不该让用户配它们。
     */
    public static final Set<String> SERVER_FILLED_FIELDS = Set.of("sourceChannel", "collectTime");

    /** 模板列的展示顺序（LinkedHashMap 的 key 顺序即列序）。 */
    public static final List<String> ORDER = List.of(
            "sourceChannel", "collectTime", "sourceUrl", "externalNo",
            "originalPublishTime", "enterpriseNameRaw", "titleNameRaw", "workCity",
            "headcount", "salaryMin", "salaryMax", "education", "experience", "jdText");

    /**
     * 系统列 → 字段说明（生成模板的「字段说明」sheet）。
     *
     * <p>说明文字写的是「这一列是什么、怎么填」，不重复列名；
     * 与 1.3.1 建列一致的口径由列名本身承载，说明只补采集侧的填写约定。
     */
    public static final Map<String, String> DESCRIPTIONS = Map.ofEntries(
            Map.entry("sourceChannel", "来源渠道，如 招聘平台公开信息 / 行业资料 / 手工补录"),
            Map.entry("collectTime", "采集时间，支持 yyyy-MM-dd HH:mm:ss 或纯日期"),
            Map.entry("sourceUrl", "原始链接；与「外部编号」至少填一个（DC-01）"),
            Map.entry("externalNo", "外部记录号；与「原始链接」至少填一个（DC-01）"),
            Map.entry("originalPublishTime", "发布时间，不得晚于采集时间"),
            Map.entry("enterpriseNameRaw", "企业名称原文（归一前）"),
            Map.entry("titleNameRaw", "职位名称原文（归一前）"),
            Map.entry("workCity", "工作城市"),
            Map.entry("headcount", "招聘人数，整数且 ≥ 1；缺失留空"),
            Map.entry("salaryMin", "薪资下限，整数；与上限必须成对填写"),
            Map.entry("salaryMax", "薪资上限，整数；不得小于下限"),
            Map.entry("education", "学历要求；无法识别的取值会被拒收，缺失留空"),
            Map.entry("experience", "经验要求；取值 不限 / 1 年以下 / 1–3 年 / 3–5 年 / 5 年以上（连字符与空格写法会自动归一，如 3-5年、5年以上）；其余取值拒收，缺失留空"),
            Map.entry("jdText", "岗位描述正文；入库必需——缺失的行会被逐行拒收（原因「原始 JD 文本不能为空」）"));

    /** 系统列 → 示例值（模板示例行，且能被解析器原样读回）。 */
    public static final Map<String, String> EXAMPLES = Map.ofEntries(
            Map.entry("sourceChannel", "招聘平台公开信息"),
            Map.entry("collectTime", "2026-01-15 09:30:00"),
            Map.entry("sourceUrl", "https://example.com/jobs/1001"),
            Map.entry("externalNo", ""),
            Map.entry("originalPublishTime", "2026-01-14 10:00:00"),
            Map.entry("enterpriseNameRaw", "南京某科技有限公司"),
            Map.entry("titleNameRaw", "Java 开发工程师"),
            Map.entry("workCity", "南京"),
            Map.entry("headcount", "3"),
            Map.entry("salaryMin", "12000"),
            Map.entry("salaryMax", "18000"),
            Map.entry("education", "本科"),
            Map.entry("experience", "3–5 年"),
            Map.entry("jdText", "负责后端服务开发与维护"));

    /** 系统列 → 标准表头（说明 sheet 与模板表头行共用）。 */
    public static final Map<String, String> STANDARD_HEADERS = Map.ofEntries(
            Map.entry("sourceChannel", "来源渠道"),
            Map.entry("collectTime", "采集时间"),
            Map.entry("sourceUrl", "原始链接"),
            Map.entry("externalNo", "外部编号"),
            Map.entry("originalPublishTime", "发布时间"),
            Map.entry("enterpriseNameRaw", "企业名称"),
            Map.entry("titleNameRaw", "职位名称"),
            Map.entry("workCity", "工作城市"),
            Map.entry("headcount", "招聘人数"),
            Map.entry("salaryMin", "薪资下限"),
            Map.entry("salaryMax", "薪资上限"),
            Map.entry("education", "学历要求"),
            Map.entry("experience", "经验要求"),
            Map.entry("jdText", "职位描述"));

    private ImportTemplateColumns() {
    }
}
