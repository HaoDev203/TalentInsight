package com.njuit.ti.governance.domain;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 受控条件表达式（`dq_rule.condition_expr`；REQ-07、AC-10、db-design §6.2.3）。
 *
 * <p><b>语法边界是人类的裁决（2026-11-30，方案 A）</b>：只支持单字段三形态
 * {@code field IS NULL} / {@code field = '值'} / {@code field != '值'}，其余写法一律 40001。
 * 之所以**不做**「静默放行不认识的表达式」，是因为放行的后果是「规则配好了、永远不命中」——
 * 命中数 0 看上去像「数据很干净」，实际是规则根本没跑。
 *
 * <p>代价要写在明处：db-design §6.2.3 举的例子是
 * {@code headcount IS NULL AND education='未标注'}（一个 {@code AND} 组合）。按本裁决它会被拒收，
 * 该示例需回写为单字段形态（已登记为 P-48）。宁可在配置页报错，也不在库里留一条永不命中的规则。
 */
@DisplayName("受控条件表达式 ConditionExpr（单字段三形态）")
class ConditionExprTest {

    @Nested
    @DisplayName("三种形态的求值")
    class Evaluation {

        @Test
        @DisplayName("field IS NULL：命中空值，不命中有值")
        void isNull() {
            ConditionExpr expr = ConditionExpr.parse("headcount IS NULL");

            assertThat(expr.matches(row("headcount", null))).isTrue();
            assertThat(expr.matches(row("headcount", "3"))).isFalse();
        }

        @Test
        @DisplayName("IS NULL 不接受空串冒充空值：DC-07 里「空值」与「空串」是两件事")
        void isNullDoesNotMatchEmptyString() {
            ConditionExpr expr = ConditionExpr.parse("workCity IS NULL");

            assertThat(expr.matches(row("workCity", ""))).isFalse();
        }

        @Test
        @DisplayName("关键字与空白大小写不敏感：headcount  is   NULL 等价")
        void keywordIsCaseAndSpaceInsensitive() {
            ConditionExpr expr = ConditionExpr.parse("  headcount   is   null  ");

            assertThat(expr.field()).isEqualTo("headcount");
            assertThat(expr.matches(row("headcount", null))).isTrue();
        }

        @Test
        @DisplayName("field = '值'：精确匹配，不做去空白与大小写归一")
        void equalsIsExact() {
            ConditionExpr expr = ConditionExpr.parse("education = '未标注'");

            assertThat(expr.matches(row("education", "未标注"))).isTrue();
            assertThat(expr.matches(row("education", "本科"))).isFalse();
            assertThat(expr.matches(row("education", " 未标注"))).isFalse();
        }

        @Test
        @DisplayName("field != '值'：值不同命中；值为 NULL 不命中（按 SQL 三值逻辑，避免 NULL 行被误清洗）")
        void notEqualsFollowsSqlThreeValuedLogic() {
            ConditionExpr expr = ConditionExpr.parse("education != '未标注'");

            assertThat(expr.matches(row("education", "本科"))).isTrue();
            assertThat(expr.matches(row("education", "未标注"))).isFalse();
            assertThat(expr.matches(row("education", null)))
                    .as("NULL != '未标注' 在 SQL 里是 unknown，不是 true；否则未标注行会被当成「非未标注」清掉")
                    .isFalse();
        }

        @Test
        @DisplayName("单引号内的内容允许中文与空格")
        void quotedValueAllowsText() {
            ConditionExpr expr = ConditionExpr.parse("workCity = '南京 江宁'");

            assertThat(expr.matches(row("workCity", "南京 江宁"))).isTrue();
        }
    }

    @Nested
    @DisplayName("不认识的写法一律 40001，不静默放行")
    class Rejection {

        @Test
        @DisplayName("AND 组合被拒：db-design 的示例形态需回写（P-48），本版不支持")
        void andCombinationRejected() {
            assertRejected("headcount IS NULL AND education='未标注'");
        }

        @Test
        @DisplayName("具名谓词被拒：CITY_NOT_IN_LIST 之类的注册表不在本期范围")
        void namedPredicateRejected() {
            assertRejected("CITY_NOT_IN_LIST");
        }

        @Test
        @DisplayName("缺单引号 / 少字段名 / 空表达式都被拒")
        void malformedRejected() {
            assertRejected("education = 未标注");
            assertRejected("= '未标注'");
            assertRejected("education");
            assertRejected("   ");
            assertRejected(null);
        }

        @Test
        @DisplayName("字段名必须是列名形态（字母下划线开头），拒收带引号或空格的写法")
        void illegalFieldNameRejected() {
            assertRejected("`headcount` IS NULL");
            assertRejected("head count IS NULL");
            assertRejected("1headcount IS NULL");
        }

        @Test
        @DisplayName("含 SQL 拼接字符的表达式被拒：合法条件里用不到 ; -- /*")
        void injectionSurfaceRejected() {
            assertRejected("headcount IS NULL; DROP TABLE job_post");
            assertRejected("workCity = '南京' -- 注释");
        }
    }

    private static void assertRejected(String expr) {
        assertThatThrownBy(() -> ConditionExpr.parse(expr))
                .as("表达式「%s」应被拒收", expr)
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ErrorCode.PARAM_INVALID);
    }

    private static Map<String, String> row(String field, String value) {
        Map<String, String> row = new LinkedHashMap<>();
        row.put("headcount", null);
        row.put("education", null);
        row.put("workCity", null);
        row.put(field, value);
        return row;
    }
}
