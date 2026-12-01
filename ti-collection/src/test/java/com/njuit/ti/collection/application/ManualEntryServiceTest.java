package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.JobPost;
import com.njuit.ti.collection.domain.repository.InMemoryJobPostRepository;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link ManualEntryService} 的用例（tasks 3.1.9；SCN-01、REQ-04、AC-05）。
 *
 * <p>四条判据：
 * <ol>
 *   <li><b>缺原始出处保存被拒</b>——抛 40001，且<b>一行都没落库</b>（不是「先存后校验」）；</li>
 *   <li><b>来源标记为「手工补录」</b>——spec :274 原文，即使调用方在入参里写了别的渠道也以
 *       本服务的强制赋值为准，否则 AC-05 的「来源标记为手工补录」不成立；</li>
 *   <li><b>与导入数据同等参与统计</b>——落的是同一张 `job_post`、同一套来源三要素，
 *       统计侧不需要按渠道分叉；</li>
 *   <li><b>不改写入参</b>——覆盖渠道只能落在副本上。直接写入参会让调用方读到凭空多出的
 *       `sourceChannel`；而调用方传 `Map.of(...)` 时当场抛 `UnsupportedOperationException`，
 *       补录失败就成了 500 而不是 40001。</li>
 * </ol>
 *
 * <p>校验复用 {@link RowValidator}（3.1.6），本类不另写一套来源校验——两份口径必然出现
 * 「导入拒收、补录放行」的偏差。
 */
@DisplayName("手工补录服务（3.1.9）")
class ManualEntryServiceTest {

    private InMemoryJobPostRepository postRepository;
    private ManualEntryService service;

    @BeforeEach
    void setUp() {
        postRepository = new InMemoryJobPostRepository();
        service = new ManualEntryService(new RowValidator(), postRepository);
    }

    @Nested
    @DisplayName("拒收")
    class Rejection {

        @Test
        @DisplayName("缺原始出处：40001 且未落库")
        void rejectsMissingOriginWithoutPersisting() {
            Map<String, String> values = completeEntry();
            values.remove("sourceUrl");
            values.put("externalNo", "");

            assertThatThrownBy(() -> service.record(entry(values)))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.PARAM_INVALID));

            assertThat(postRepository.count()).as("校验不通过时不得先入库再回滚").isZero();
        }

        @Test
        @DisplayName("薪资上下限颠倒：40001 且未落库")
        void rejectsInvertedSalary() {
            Map<String, String> values = completeEntry();
            values.put("salaryMin", "30000");
            values.put("salaryMax", "20000");

            assertThatThrownBy(() -> service.record(entry(values)))
                    .isInstanceOf(BusinessException.class);
            assertThat(postRepository.count()).isZero();
        }

        @Test
        @DisplayName("入参为空：40001")
        void rejectsNullEntry() {
            assertThatThrownBy(() -> service.record(null))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                            .isEqualTo(ErrorCode.PARAM_INVALID));
        }
    }

    @Nested
    @DisplayName("入库")
    class Persisting {

        @Test
        @DisplayName("来源渠道强制为「手工补录」，忽略入参里的其他渠道")
        void forcesManualEntryChannel() {
            Map<String, String> values = completeEntry();
            values.put("sourceChannel", "招聘平台公开信息");

            JobPost saved = service.record(entry(values));

            assertThat(saved.sourceChannel()).isEqualTo(SourceChannel.MANUAL_ENTRY);
            assertThat(saved.sourceChannel().code()).isEqualTo("手工补录");
        }

        @Test
        @DisplayName("补录数据进同一张 job_post，可按来源键查出（与导入同等参与统计）")
        void sharesThemeLibraryWithImport() {
            JobPost saved = service.record(entry(completeEntry()));

            assertThat(postRepository.count()).isEqualTo(1);
            assertThat(postRepository.findBySourceKey(SourceChannel.MANUAL_ENTRY,
                    saved.sourceUrl(), null)).isPresent();
        }

        @Test
        @DisplayName("可选字段缺失仍可补录：人数/薪资/学历/经验可空")
        void acceptsMissingOptionalFields() {
            Map<String, String> values = completeEntry();
            values.keySet().removeAll(java.util.List.of("headcount", "salaryMin", "salaryMax", "education", "experience"));

            JobPost saved = service.record(entry(values));

            assertThat(saved.headcount()).isNull();
            assertThat(saved.salaryMin()).isNull();
        }

        @Test
        @DisplayName("校验通过后按入参的职位与内容入库")
        void persistsParsedContent() {
            JobPost saved = service.record(entry(completeEntry()));

            assertThat(saved.jobTitleId()).isEqualTo(42L);
            assertThat(saved.titleNameRaw()).isEqualTo("Java 开发工程师");
            assertThat(saved.workCity()).isEqualTo("南京");
            assertThat(saved.headcount()).isEqualTo(3);
            assertThat(saved.statMonth()).isEqualTo("2026-10");
        }

        @Test
        @DisplayName("入参为不可变 Map 也能补录：复制后再补渠道，不抛 UOE")
        void acceptsImmutableValues() {
            Map<String, String> values = Collections.unmodifiableMap(completeEntry());

            JobPost saved = service.record(entry(values));

            assertThat(saved.sourceChannel()).isEqualTo(SourceChannel.MANUAL_ENTRY);
            assertThat(postRepository.count()).isEqualTo(1);
        }

        @Test
        @DisplayName("不改写调用方的 Map：补渠道只作用于副本")
        void doesNotMutateCallerValues() {
            Map<String, String> values = completeEntry();

            service.record(entry(values));

            assertThat(values)
                    .as("服务改写入参会让调用方读到凭空多出的渠道")
                    .doesNotContainKey("sourceChannel");
        }
    }

    private static ManualEntryService.Entry entry(Map<String, String> values) {
        return new ManualEntryService.Entry(42L, values, 7L);
    }

    private static Map<String, String> completeEntry() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("collectTime", "2026-11-01 10:00:00");
        values.put("sourceUrl", "https://example.com/job/manual-1");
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
