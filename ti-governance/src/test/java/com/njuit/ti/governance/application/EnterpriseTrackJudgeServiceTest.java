package com.njuit.ti.governance.application;

import com.njuit.ti.common.enums.Province;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.Track;
import com.njuit.ti.governance.domain.Enterprise;
import com.njuit.ti.governance.domain.repository.EnterpriseJdReader;
import com.njuit.ti.governance.domain.repository.FakeEnterpriseJdReader;
import com.njuit.ti.governance.domain.repository.InMemoryEnterpriseRepository;
import com.njuit.ti.governance.infra.llm.FakeLlmClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 企业赛道判定（tasks 3.4.16/3.4.17；SCN-03、REQ-41、AC-48、BI-12）。
 *
 * <p>五条分支：3 条数仓岗 → `DATA`；1 条行政岗 → NULL（**不是「其他」**）；
 * 已判定的企业不重复调用（Fake 计数为 0）；模型非法值 → NULL；无 JD → 不调用。
 * 只 UPDATE 自有表 `ent_enterprise`，代码里不出现 `target_enterprise`。
 */
class EnterpriseTrackJudgeServiceTest {

    private InMemoryEnterpriseRepository enterprises;
    private FakeEnterpriseJdReader jds;
    private FakeLlmClient llm;
    private EnterpriseTrackJudgeService service;

    @BeforeEach
    void setUp() {
        enterprises = new InMemoryEnterpriseRepository();
        jds = new FakeEnterpriseJdReader();
        llm = new FakeLlmClient();
        service = new EnterpriseTrackJudgeService(enterprises, jds, llm);
        enterprises.insert(enterprise("南京某某数据科技有限公司"));
        jds.withJds(1L,
                new EnterpriseJdReader.JdFeature("数据仓库开发工程师", List.of("SQL", "数仓建模", "Hive")),
                new EnterpriseJdReader.JdFeature("BI 工程师", List.of("Tableau", "SQL")),
                new EnterpriseJdReader.JdFeature("数据治理专员", List.of("元数据管理")));
    }

    private static Enterprise enterprise(String name) {
        return new Enterprise(null, name, null, Province.JIANGSU, "南京", null,
                LocalDateTime.of(2026, 1, 1, 0, 0), SourceChannel.TEMPLATE_IMPORT);
    }

    private static EnterpriseJdReader.JdFeature jd(String title, String... skills) {
        return new EnterpriseJdReader.JdFeature(title, List.of(skills));
    }

    @Test
    @DisplayName("3 条数仓类 JD → track=数据，理由引用具体技能词")
    void judgesDataTrack() {
        llm.returning("{\"track\":\"数据\",\"reason\":\"3 条岗位均为数仓/BI 方向，技能集中于 SQL、Hive\"}");

        List<EnterpriseTrackJudgeService.TrackOutcome> outcomes = service.judge(10);

        assertThat(outcomes).singleElement().satisfies(o -> {
            assertThat(o.track()).isEqualTo(Track.DATA);
            assertThat(o.reason()).contains("SQL");
        });
        assertThat(enterprises.findById(1L).orElseThrow().track()).isEqualTo(Track.DATA);
    }

    @Test
    @DisplayName("仅 1 条行政岗 → NULL，不是「其他」（未判定≠其他）")
    void administrativeStaysUndetermined() {
        enterprises.insert(enterprise("南京某某贸易有限公司"));
        jds.withJds(2L, jd("行政专员", "Office"));
        llm.returning("{\"track\":\"未判定\",\"reason\":\"仅 1 条行政岗，无技术方向\"}");

        service.judge(10);

        assertThat(enterprises.findById(2L).orElseThrow().track()).isNull();
    }

    @Test
    @DisplayName("已判定企业不重复调用模型（Fake 计数 0），也不重复写行")
    void alreadyJudgedIsSkipped() {
        enterprises.updateTrack(1L, Track.SOFTWARE, "已有判定");
        llm.returning("{\"track\":\"数据\",\"reason\":\"不应被调用\"}");

        List<EnterpriseTrackJudgeService.TrackOutcome> outcomes = service.judge(10);

        assertThat(outcomes).isEmpty();
        assertThat(llm.callCount()).isZero();
        assertThat(enterprises.findById(1L).orElseThrow().track()).isEqualTo(Track.SOFTWARE);
    }

    @Test
    @DisplayName("模型返回非法赛道 → NULL 且理由有值，不写「其他」兜底")
    void illegalTrackStaysNull() {
        llm.returning("{\"track\":\"区块链\",\"reason\":\"越界值\"}");

        List<EnterpriseTrackJudgeService.TrackOutcome> outcomes = service.judge(10);

        assertThat(outcomes).singleElement().satisfies(o -> {
            assertThat(o.track()).isNull();
            assertThat(o.reason()).isNotBlank();
        });
        assertThat(enterprises.findById(1L).orElseThrow().track()).isNull();
    }

    @Test
    @DisplayName("无任何 JD → 不调用模型，直接留 NULL")
    void noJdsSkipsModel() {
        enterprises.insert(enterprise("南京某某咨询有限公司"));
        llm.returning("{\"track\":\"数据\",\"reason\":\"不应被调用\"}");

        service.judge(10);

        assertThat(llm.callCount()).isEqualTo(1); // 只为有 JD 的第 1 家调用
        assertThat(enterprises.findById(2L).orElseThrow().track()).isNull();
    }

    @Test
    @DisplayName("模型不可用 → NULL + 原因，不阻塞、不写「其他」")
    void unavailableStaysNull() {
        llm.failing("timeout:trace-4");

        List<EnterpriseTrackJudgeService.TrackOutcome> outcomes = service.judge(10);

        assertThat(outcomes).singleElement().satisfies(o -> {
            assertThat(o.track()).isNull();
            assertThat(o.reason()).contains("trace-4");
        });
        assertThat(enterprises.findById(1L).orElseThrow().track()).isNull();
    }
}
