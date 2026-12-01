package com.njuit.ti.governance.domain;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 受控条件表达式（`dq_rule.condition_expr`；REQ-07、AC-10、db-design §6.2.3）。
 *
 * <p><b>只支持单字段三形态</b>（人类裁决 2026-11-30，方案 A）：
 * <ul>
 *   <li>{@code field IS NULL}</li>
 *   <li>{@code field = '值'}</li>
 *   <li>{@code field != '值'}</li>
 * </ul>
 * 其余写法——{@code AND} 组合、{@code OR}、具名谓词、比较运算——**一律 40001，不静默放行**。
 *
 * <p><b>为什么不放行不认识的表达式。</b>放行等于「规则存进去了、执行时跳过」：命中数恒为 0，
 * 界面上看不出任何异常，而使用者会认为「这批数据很干净」。宁可配置时就报错。
 *
 * <p><b>为什么不支持 {@code AND}（要写在明处）。</b>db-design §6.2.3 的举例正是
 * {@code headcount IS NULL AND education='未标注'}。按本裁决它会被拒收，该示例需回写为单字段形态
 * （登记为 P-48）。支持组合要引入括号、优先级与求值错误定位，而 AC-10 只要求「一条清洗规则可配、
 * 可执行、命中数可查」，本期不为此扩语法。
 *
 * <p><b>求值语义按 SQL 走</b>：{@code IS NULL} 只认 {@code null}（空串不是空值，DC-07 里两者不同）；
 * {@code !=} 遇 {@code null} 不命中（SQL 三值逻辑：{@code NULL != 'x'} 是 unknown 而非 true）。
 * 若按 Java 语义让 {@code null != 'x'} 为真，「把非未标注的学历改成某事」这类规则会连带扫走
 * 未标注行——数据被改坏，且改坏的方向恰好是「看起来更干净」。
 *
 * <p>对应 tasks 3.2.4（异常检测）与 3.2.6（清洗执行）。
 */
public final class ConditionExpr {

    /** 列名形态：字母/下划线开头，只含字母数字下划线。反引号、空格、数字开头都不接受。 */
    private static final String FIELD = "[A-Za-z_][A-Za-z0-9_]*";

    private static final Pattern IS_NULL = Pattern.compile("^(" + FIELD + ")\\s+IS\\s+NULL$",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern COMPARISON = Pattern.compile("^(" + FIELD + ")\\s*(!=|=)\\s*'([^']*)'$");

    private static final String[] INJECTION_TOKENS = {";", "--", "/*", "*/"};

    private enum Op {
        IS_NULL, EQUALS, NOT_EQUALS
    }

    private final String field;
    private final Op op;
    private final String value;
    private final String expression;

    private ConditionExpr(String field, Op op, String value, String expression) {
        this.field = field;
        this.op = op;
        this.value = value;
        this.expression = expression;
    }

    /**
     * 解析受控表达式。
     *
     * @param expr 规则配置中的条件原文
     * @return 可求值的表达式
     * @throws BusinessException 40001 当语法不在三形态之内、字段名非法或含 SQL 拼接字符
     */
    public static ConditionExpr parse(String expr) {
        if (expr == null || expr.trim().isEmpty()) {
            throw invalid("命中条件不能为空");
        }
        String text = expr.trim();
        for (String token : INJECTION_TOKENS) {
            if (text.contains(token)) {
                throw invalid("命中条件含 SQL 拼接字符「" + token + "」，只接受受控 DSL：" + text);
            }
        }

        Matcher isNull = IS_NULL.matcher(text);
        if (isNull.matches()) {
            return new ConditionExpr(isNull.group(1), Op.IS_NULL, null, text);
        }
        Matcher comparison = COMPARISON.matcher(text);
        if (comparison.matches()) {
            Op op = "!=".equals(comparison.group(2)) ? Op.NOT_EQUALS : Op.EQUALS;
            return new ConditionExpr(comparison.group(1), op, comparison.group(3), text);
        }
        throw invalid("命中条件只支持「字段 IS NULL」「字段 = '值'」「字段 != '值'」三形态，实际："
                + text);
    }

    /**
     * 按行求值。
     *
     * @param row 列名 → 文本；缺失的列按 {@code null} 处理（等同数据库空值）
     * @throws IllegalArgumentException row 为 {@code null}（编程错误，不是业务错误）
     */
    public boolean matches(Map<String, String> row) {
        if (row == null) {
            throw new IllegalArgumentException("待求值的数据行不能为空");
        }
        String actual = row.get(field);
        return switch (op) {
            case IS_NULL -> actual == null;
            case EQUALS -> Objects.equals(actual, value);
            case NOT_EQUALS -> actual != null && !actual.equals(value);
        };
    }

    public String field() {
        return field;
    }

    /** 解析时的原文，用于台账描述与排查（回显「哪条条件命中的」）。 */
    public String expression() {
        return expression;
    }

    private static BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.PARAM_INVALID, message);
    }
}
