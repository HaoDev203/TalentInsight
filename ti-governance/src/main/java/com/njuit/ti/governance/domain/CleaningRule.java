package com.njuit.ti.governance.domain;

import com.njuit.ti.common.enums.RuleAction;
import com.njuit.ti.common.enums.RuleType;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 清洗/检测规则（`db-design` §6.2.6 {@code dq_rule}；REQ-06/07）。
 *
 * <p>规则命中条件存**受控 DSL 字符串**，不是可执行 SQL：拼接进 SQL 只需要一个分号，
 * 所以在入口就拒掉 {@code ;}、{@code --}、{@code /*}——这些字符在合法条件表达式里没有用途，
 * 出现在这里只可能是想越界。真正的表达式求值在 3.x 规则引擎，本类只回答
 * 「命中之后怎么改」，不承担「怎么判命中」。
 *
 * <p>{@code target_table} 限 4 张白名单（{@code CK-44}）：清洗只能碰采集与归一后的主数据，
 * 放到 {@code sys_*} 上就是越权改系统表，放到视图上则改不动还查不出错。
 *
 * <p><b>动作与目标值成对校验</b>：{@code 替换} 必须给 {@code replacement}；其余动作不得给——
 * 「配了替换值却选了置空」这种配置一定不会报错，只会在跑完之后发现值没变成想要的样子。
 *
 * <p>对应 tasks 2.3.8。
 */
public final class CleaningRule {

    /** {@code CK-44} 白名单，与 DDL 逐字同值。 */
    private static final Set<String> ALLOWED_TABLES =
            Set.of("job_post", "ent_enterprise", "job_title", "std_position");

    private final Long id;
    private final String ruleName;
    private final RuleType ruleType;
    private final String targetTable;
    private final String targetField;
    private final String conditionExpr;
    private final RuleAction action;
    private final String replacement;
    private final boolean enabled;
    private final Long createdBy;

    public CleaningRule(Long id, String ruleName, RuleType ruleType, String targetTable, String targetField,
                        String conditionExpr, RuleAction action, String replacement,
                        boolean enabled, Long createdBy) {
        this.id = id;
        this.ruleName = requireText(ruleName, "规则名不能为空（UK-22）");
        this.ruleType = requireArg(ruleType, "规则类型不能为空（CK-43）");

        String table = requireText(targetTable, "目标表不能为空");
        if (!ALLOWED_TABLES.contains(table)) {
            throw new IllegalArgumentException("目标表不在白名单内（CK-44）：" + table);
        }
        this.targetTable = table;

        String field = trimToNull(targetField);
        if (ruleType.isCleaning() && field == null) {
            throw new IllegalArgumentException("清洗类规则必须指明目标字段（target_field）");
        }
        this.targetField = field;

        String expr = requireText(conditionExpr, "命中条件不能为空");
        rejectInjectionSurface(expr);
        this.conditionExpr = expr;

        this.action = requireArg(action, "规则动作不能为空（CK-45）");
        String target = trimToNull(replacement);
        if (action.requiresReplacement() && target == null) {
            throw new IllegalArgumentException("动作「替换」必须给出替换值（replacement）");
        }
        if (!action.requiresReplacement() && target != null) {
            throw new IllegalArgumentException(
                    "动作「" + action.code() + "」不使用替换值，请清空 replacement 以免误配");
        }
        this.replacement = target;

        this.enabled = enabled;
        this.createdBy = createdBy;
    }

    /**
     * 按动作算出目标字段执行后的值。
     *
     * <p>{@code 标记} 与 {@code 合并} 不改本字段的值：前者只是把问题行标出来，后者改的是
     * 「哪些帖计入需求」而不是字段内容。这两类命中仍然留痕（{@link CleaningDiff#changed()} 为 false）。
     */
    public String afterValue(String before) {
        return switch (action) {
            case REPLACE -> replacement;
            case BLANK -> null;
            case MARK, MERGE -> before;
        };
    }

    /** 生成一条前后对照；调用方据此写 {@code dq_issue.before_value / after_value}。 */
    public CleaningDiff diffFor(String before) {
        return new CleaningDiff(requireTargetField(), before, afterValue(before));
    }

    /**
     * 对一行数据执行清洗，返回**副本**：只替换目标字段，其余键值原样保留。
     *
     * <p>不就地改入参——原行还要用于写 issue 的 {@code before_value}，就地改完就没有「前」了。
     */
    public Map<String, String> applyTo(Map<String, String> row) {
        requireArg(row, "待清洗数据行不能为 null");
        String field = requireTargetField();
        Map<String, String> cleaned = new LinkedHashMap<>(row);
        cleaned.put(field, afterValue(row.get(field)));
        return cleaned;
    }

    private String requireTargetField() {
        if (targetField == null) {
            throw new IllegalStateException("行级规则（" + ruleType.code() + "）没有目标字段，不能执行清洗");
        }
        return targetField;
    }

    private static void rejectInjectionSurface(String expr) {
        for (String token : new String[]{";", "--", "/*", "*/"}) {
            if (expr.contains(token)) {
                throw new IllegalArgumentException(
                        "命中条件含 SQL 拼接字符「" + token + "」，只接受受控 DSL");
            }
        }
    }

    public Long id() {
        return id;
    }

    public String ruleName() {
        return ruleName;
    }

    public RuleType ruleType() {
        return ruleType;
    }

    public String targetTable() {
        return targetTable;
    }

    public String targetField() {
        return targetField;
    }

    public String conditionExpr() {
        return conditionExpr;
    }

    public RuleAction action() {
        return action;
    }

    public String replacement() {
        return replacement;
    }

    public boolean enabled() {
        return enabled;
    }

    public Long createdBy() {
        return createdBy;
    }

    /** 必填引用缺失按「业务数据不合法」处理（IAE），不抛 NPE：{@code null} 来自调用方漏填，
     *  不是空指针解引用事故，前端应拿到 400 而不是 500。 */
    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    private static String requireText(String value, String message) {
        String text = trimToNull(value);
        if (text == null) {
            throw new IllegalArgumentException(message);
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
