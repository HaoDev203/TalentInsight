package com.njuit.ti.governance.domain;

import com.njuit.ti.common.enums.RuleAction;
import com.njuit.ti.common.enums.RuleType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.3.7：命中条件可序列化、执行只改目标字段、前后对照必留。
 *
 * <p>三条边界各自的理由：① {@code condition_expr} 只存受控 DSL——拒绝语句终止符与 SQL 注释，
 * 因为拼接进 SQL 只需要一个分号；② 执行只改 {@code target_field}，其余列逐字段断言相等，
 * 只断言「目标字段变了」等于没验「别的没被顺手动」（这是本任务判据点名的写法）；
 * ③ {@code CleaningDiff} 是**单字段**值对象：一条规则命中多字段就是多条 issue，
 * 一行里塞数组会让回退时无法判断哪个字段该还原成什么。
 */
@DisplayName("2.3.7 清洗规则（dq_rule · CK-43/44/45 · REQ-07）")
class CleaningRuleTest {

    @Test
    @DisplayName("命中条件必填，且拒绝语句终止符与 SQL 注释")
    void conditionIsControlledDsl() {
        assertThatThrownBy(() -> rule("   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rule("work_city = '南京' ; DROP TABLE job_post"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rule("work_city = '南京' -- 注释"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> rule("work_city = '南京' /* x */"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(rule("work_city = '南京'").conditionExpr()).isEqualTo("work_city = '南京'");
    }

    @Test
    @DisplayName("目标表限 4 张白名单（CK-44）")
    void targetTableIsWhitelisted() {
        assertThatThrownBy(() -> new CleaningRule(null, "城市错字", RuleType.CLEANING,
                "sys_user", "work_city", "work_city = '南京'", RuleAction.REPLACE, "南京", true, 1L))
                .isInstanceOf(IllegalArgumentException.class);
        for (String table : new String[]{"job_post", "ent_enterprise", "job_title", "std_position"}) {
            assertThat(new CleaningRule(null, "规则" + table, RuleType.CLEANING,
                    table, "work_city", "1 = 1", RuleAction.MARK, null, true, 1L).targetTable())
                    .isEqualTo(table);
        }
    }

    @Test
    @DisplayName("替换必须带目标值；其余动作不得带（免得配了却不生效）")
    void replacementOnlyForReplace() {
        assertThatThrownBy(() -> new CleaningRule(null, "城市错字", RuleType.CLEANING,
                "job_post", "work_city", "work_city = '南京'", RuleAction.REPLACE, "  ", true, 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new CleaningRule(null, "标记空值", RuleType.CLEANING,
                "job_post", "work_city", "1 = 1", RuleAction.MARK, "多余的替换值", true, 1L))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("清洗类规则必须指明目标字段（行级检测规则可空）")
    void cleaningRequiresTargetField() {
        assertThatThrownBy(() -> new CleaningRule(null, "城市错字", RuleType.CLEANING,
                "job_post", "  ", "1 = 1", RuleAction.MARK, null, true, 1L))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new CleaningRule(null, "重复检测", RuleType.DUPLICATE,
                "job_post", null, "1 = 1", RuleAction.MARK, null, true, 1L).targetField())
                .isNull();
    }

    @Test
    @DisplayName("执行只改目标字段，其余字段逐一相等")
    void applyTouchesOnlyTargetField() {
        Map<String, String> row = new LinkedHashMap<>();
        row.put("enterprise_name_raw", "某科技有限公司");
        row.put("work_city", "南京??");
        row.put("headcount", "3");

        Map<String, String> cleaned = replaceCityRule().applyTo(row);

        assertThat(cleaned.get("work_city")).isEqualTo("南京");
        assertThat(cleaned.get("enterprise_name_raw")).isEqualTo(row.get("enterprise_name_raw"));
        assertThat(cleaned.get("headcount")).isEqualTo(row.get("headcount"));
        assertThat(row.get("work_city")).isEqualTo("南京??");  // 原行不被就地改动
    }

    @Test
    @DisplayName("前后对照必留：diff 为 (field, before, after) 单字段值对象")
    void diffCarriesBeforeAndAfter() {
        CleaningDiff diff = replaceCityRule().diffFor("南京??");

        assertThat(diff.field()).isEqualTo("work_city");
        assertThat(diff.before()).isEqualTo("南京??");
        assertThat(diff.after()).isEqualTo("南京");
        assertThat(diff.changed()).isTrue();

        // 未命中变化时 changed() 为 false，仍留痕（可据此跳过写 issue）
        assertThat(replaceCityRule().diffFor("南京").changed()).isFalse();
    }

    @Test
    @DisplayName("置空把值清成 null；标记与合并不动值")
    void actionSemantics() {
        Map<String, String> row = new LinkedHashMap<>();
        row.put("work_city", "南京??");

        CleaningRule blank = new CleaningRule(null, "越界置空", RuleType.CLEANING,
                "job_post", "work_city", "1 = 1", RuleAction.BLANK, null, true, 1L);
        assertThat(blank.applyTo(row).get("work_city")).isNull();
        assertThat(blank.diffFor("南京??").after()).isNull();

        CleaningRule mark = new CleaningRule(null, "先留痕", RuleType.CLEANING,
                "job_post", "work_city", "1 = 1", RuleAction.MARK, null, true, 1L);
        assertThat(mark.applyTo(row).get("work_city")).isEqualTo("南京??");
        assertThat(mark.diffFor("南京??").changed()).isFalse();
    }

    private static CleaningRule replaceCityRule() {
        return new CleaningRule(null, "城市错字纠正", RuleType.CLEANING,
                "job_post", "work_city", "work_city = '南京??'", RuleAction.REPLACE, "南京", true, 1L);
    }

    private static CleaningRule rule(String condition) {
        return new CleaningRule(null, "城市错字纠正", RuleType.CLEANING,
                "job_post", "work_city", condition, RuleAction.REPLACE, "南京", true, 1L);
    }
}
