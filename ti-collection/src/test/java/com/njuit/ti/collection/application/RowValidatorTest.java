package com.njuit.ti.collection.application;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link RowValidator} 的用例（tasks 3.1.5；SCN-01、REQ-01、AC-02/AC-09、DC-01）。
 *
 * <p>核心语义是<b>逐行受理</b>：AC-02 的「3 行拒收、17 行入库」不能实现成整批回退。
 * 所以本组用例最要紧的一条是 {@link Rejection#rejectsOnlyBadRowsInBatch()}——
 * 断言通过数恰为 17，而不是「整批 0 条」。
 *
 * <p>plan 10.2 表 1 的 7 行里，第 5 行（同 URL 命中更新）与第 7 行（入库后置「未抽取」）
 * 不属于校验器职责，分别由 3.1.7 的判重与默认值保证；本类只覆盖校验类规则
 * （第 1/2/3/4/6 行）。把这两条硬塞进校验器，会让「校验」既改状态又判重。
 */
@DisplayName("逐行校验器（3.1.5）")
class RowValidatorTest {

    private RowValidator validator;

    @BeforeEach
    void setUp() {
        validator = new RowValidator();
    }

    @Nested
    @DisplayName("逐行受理")
    class Rejection {

        @Test
        @DisplayName("20 行里 3 行缺原始出处：17 过 3 拒，不是整批退")
        void rejectsOnlyBadRowsInBatch() {
            List<RowValidator.Row> rows = new ArrayList<>();
            for (int rowNo = 1; rowNo <= 20; rowNo++) {
                Map<String, String> values = completeRow();
                if (rowNo == 4 || rowNo == 9 || rowNo == 15) {
                    values.remove("sourceUrl");
                    values.put("externalNo", "");
                }
                rows.add(new RowValidator.Row(rowNo, values));
            }

            List<RowValidator.RowVerdict> verdicts = validator.validate(rows);

            assertThat(verdicts).hasSize(20);
            assertThat(verdicts.stream().filter(RowValidator.RowVerdict::accepted).count())
                    .as("AC-02：其余 17 行必须正常通过")
                    .isEqualTo(17);
            assertThat(verdicts.stream().filter(v -> !v.accepted()).map(RowValidator.RowVerdict::rowNo))
                    .containsExactly(4, 9, 15);
        }

        @Test
        @DisplayName("拒收原因带行号、字段、说明三要素")
        void carriesRowNoFieldAndReason() {
            Map<String, String> values = completeRow();
            values.remove("sourceUrl");
            values.put("externalNo", "");

            RowValidator.RowVerdict verdict = validator.validate(
                    List.of(new RowValidator.Row(7, values))).get(0);

            assertThat(verdict.accepted()).isFalse();
            assertThat(verdict.rowNo()).isEqualTo(7);
            assertThat(verdict.errorField()).isEqualTo("sourceUrl");
            assertThat(verdict.errorCode()).isEqualTo(String.valueOf(ErrorCode.PARAM_INVALID.code()));
            assertThat(verdict.errorMessage()).contains("原始出处");
        }

        @Test
        @DisplayName("缺来源渠道拒收")
        void rejectsMissingSourceChannel() {
            Map<String, String> values = completeRow();
            values.remove("sourceChannel");

            RowValidator.RowVerdict verdict = single(values);

            assertThat(verdict.accepted()).isFalse();
            assertThat(verdict.errorField()).isEqualTo("sourceChannel");
            assertThat(verdict.errorMessage()).contains("来源渠道");
        }

        @Test
        @DisplayName("缺采集时间拒收")
        void rejectsMissingCollectTime() {
            Map<String, String> values = completeRow();
            values.remove("collectTime");

            RowValidator.RowVerdict verdict = single(values);

            assertThat(verdict.accepted()).isFalse();
            assertThat(verdict.errorField()).isEqualTo("collectTime");
        }

        @Test
        @DisplayName("发布时间晚于采集时间：时序矛盾，拒收")
        void rejectsPublishAfterCollect() {
            Map<String, String> values = completeRow();
            values.put("originalPublishTime", "2026-11-05 10:00:00");
            values.put("collectTime", "2026-11-01 10:00:00");

            RowValidator.RowVerdict verdict = single(values);

            assertThat(verdict.accepted()).isFalse();
            assertThat(verdict.errorField()).isEqualTo("originalPublishTime");
            assertThat(verdict.errorMessage()).contains("晚于");
        }

        @Test
        @DisplayName("时间格式无法解析：拒收而非抛整批异常")
        void rejectsUnparseableTime() {
            Map<String, String> values = completeRow();
            values.put("collectTime", "下周三");

            RowValidator.RowVerdict verdict = single(values);

            assertThat(verdict.accepted()).isFalse();
            assertThat(verdict.errorField()).isEqualTo("collectTime");
        }

        @Test
        @DisplayName("招聘人数为 0 拒收（DC-07：缺失记 NULL，不记 0）")
        void rejectsZeroHeadcount() {
            Map<String, String> values = completeRow();
            values.put("headcount", "0");

            RowValidator.RowVerdict verdict = single(values);

            assertThat(verdict.accepted()).isFalse();
            assertThat(verdict.errorField()).isEqualTo("headcount");
        }

        @Test
        @DisplayName("薪资下限大于上限：拒收")
        void rejectsInvertedSalary() {
            Map<String, String> values = completeRow();
            values.put("salaryMin", "30000");
            values.put("salaryMax", "20000");

            RowValidator.RowVerdict verdict = single(values);

            assertThat(verdict.accepted()).isFalse();
            assertThat(verdict.errorField()).isEqualTo("salaryMin");
        }

        @Test
        @DisplayName("薪资只填一端：拒收（两列必须成对）")
        void rejectsHalfSalary() {
            Map<String, String> values = completeRow();
            values.put("salaryMin", "20000");
            values.remove("salaryMax");

            RowValidator.RowVerdict verdict = single(values);

            assertThat(verdict.accepted()).isFalse();
            assertThat(verdict.errorField()).isEqualTo("salaryMax");
        }

        @Test
        @DisplayName("缺岗位名称拒收")
        void rejectsMissingTitle() {
            Map<String, String> values = completeRow();
            values.put("titleNameRaw", "   ");

            RowValidator.RowVerdict verdict = single(values);

            assertThat(verdict.accepted()).isFalse();
            assertThat(verdict.errorField()).isEqualTo("titleNameRaw");
        }

        @Test
        @DisplayName("未知学历取值拒收，不静默落「未标注」")
        void rejectsUnknownEducation() {
            Map<String, String> values = completeRow();
            values.put("education", "博士后");

            RowValidator.RowVerdict verdict = single(values);

            assertThat(verdict.accepted()).isFalse();
            assertThat(verdict.errorField()).isEqualTo("education");
        }

        @Test
        @DisplayName("同一脏行两次校验给出相同原因（两条入口共用同一套文案）")
        void producesStableReasons() {
            Map<String, String> values = completeRow();
            values.remove("sourceUrl");

            String first = single(values).errorMessage();
            String second = single(values).errorMessage();

            assertThat(first).isEqualTo(second);
        }
    }

    @Nested
    @DisplayName("通过与其他")
    class Accepting {

        @Test
        @DisplayName("齐全行通过，不带任何错误信息")
        void acceptsCompleteRow() {
            RowValidator.RowVerdict verdict = single(completeRow());

            assertThat(verdict.accepted()).isTrue();
            assertThat(verdict.errorCode()).isNull();
            assertThat(verdict.errorField()).isNull();
            assertThat(verdict.errorMessage()).isNull();
        }

        @Test
        @DisplayName("有外部记录号、无链接也算来源齐全")
        void acceptsExternalNoWithoutUrl() {
            Map<String, String> values = completeRow();
            values.remove("sourceUrl");
            values.put("externalNo", "EXT-2026-0001");

            assertThat(single(values).accepted()).isTrue();
        }

        @Test
        @DisplayName("可选字段缺失不拒收：人数/薪资/学历/经验可空")
        void acceptsMissingOptionalFields() {
            Map<String, String> values = completeRow();
            values.keySet().removeAll(List.of("headcount", "salaryMin", "salaryMax", "education", "experience"));

            assertThat(single(values).accepted()).isTrue();
        }

        @Test
        @DisplayName("空批次返回空结果，不抛异常")
        void returnsEmptyForEmptyBatch() {
            assertThat(validator.validate(List.of())).isEmpty();
        }

        @Test
        @DisplayName("批次为 null 抛 40001")
        void rejectsNullBatch() {
            assertThatThrownBy(() -> validator.validate(null))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.PARAM_INVALID));
        }
    }

    private RowValidator.RowVerdict single(Map<String, String> values) {
        return validator.validate(List.of(new RowValidator.Row(1, values))).get(0);
    }

    /** 一行完全合规的数据（对应 plan 10.2 表 1 第 1 行）。 */
    private static Map<String, String> completeRow() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("sourceChannel", "招聘平台公开信息");
        values.put("collectTime", "2026-11-01 10:00:00");
        values.put("sourceUrl", "https://example.com/job/1001");
        values.put("externalNo", "EXT-1001");
        values.put("originalPublishTime", "2026-10-30 09:00:00");
        values.put("enterpriseNameRaw", "南京某科技有限公司");
        values.put("titleNameRaw", "Java 开发工程师");
        values.put("workCity", "南京");
        values.put("headcount", "3");
        values.put("salaryMin", "15000");
        values.put("salaryMax", "25000");
        values.put("education", "本科");
        values.put("experience", "3–5 年");
        values.put("jdText", "熟悉 Spring Boot 与 MySQL");
        return values;
    }
}
