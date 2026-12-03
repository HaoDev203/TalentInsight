package com.njuit.ti.governance.domain;

import com.njuit.ti.common.enums.Province;
import com.njuit.ti.common.enums.SourceChannel;
import com.njuit.ti.common.enums.Track;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * tasks 2.2.1：企业的名称归一唯一、信用代码可空但填写即唯一、省枚举限定长三角、赛道 5 值。
 *
 * <p>期望值逐字抄自 spec 附录 B.1 与 {@code V1__init_schema.sql} 的
 * {@code ck_ent_01}（省）/ {@code ck_ent_02}（赛道）/ {@code ck_ent_06}（信用代码长度），
 * 不从实现反推。
 *
 * <p>「唯一」是跨行约束（仓储层 + 唯一索引），领域模型只能承担**归一比较**：两个仅差异
 * 于大小写/全半角的名称必须归一出同一个键。故此处测归一函数，不测「插入第二条被拒」。
 */
@DisplayName("2.2.1 企业（spec B.1）")
class EnterpriseTest {

    private static final LocalDateTime FIRST_SEEN = LocalDateTime.of(2026, 11, 30, 8, 0);

    @Test
    @DisplayName("名称归一：全半角差异视为同名")
    void nameNormalizationTreatsFullWidthAsSame() {
        assertThat(Enterprise.normalizeName("ABC"))
                .isEqualTo(Enterprise.normalizeName("ＡＢＣ"));
    }

    @Test
    @DisplayName("名称归一：大小写差异视为同名，首尾空白去除")
    void nameNormalizationIgnoresCaseAndBlanks() {
        assertThat(Enterprise.normalizeName("  Java 开发  "))
                .isEqualTo(Enterprise.normalizeName("ＪＡＶＡ 开发"));
    }

    @Test
    @DisplayName("名称非空：纯空白被拒（ck_ent_05）")
    void nameMustNotBeBlank() {
        assertThatThrownBy(() -> newEnterprise("   ", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("信用代码可空：不填不报错")
    void creditCodeMayBeNull() {
        assertThat(newEnterprise("南京某某科技有限公司", null).creditCode()).isNull();
    }

    @Test
    @DisplayName("信用代码填写即必须是 18 位（ck_ent_06）")
    void creditCodeWhenPresentMustBe18Chars() {
        assertThat(newEnterprise("南京某某科技有限公司", "91320100MA1XXXXX2Y").creditCode())
                .hasSize(18);
        assertThatThrownBy(() -> newEnterprise("南京某某科技有限公司", "91320100MA1XXXXX2"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("所在省恰 31 值，覆盖中国大陆全部省级行政区；非法值被拒（ck_ent_01，spec D-36）")
    void provinceCoversAllMainlandProvinces() {
        assertThat(Arrays.stream(Province.values()).map(Province::code).toList())
                .hasSize(31)
                .contains("北京", "天津", "上海", "江苏", "浙江", "安徽", "重庆", "广东", "新疆");
        assertThat(Province.of("北京")).isEqualTo(Province.BEIJING);
        assertThatThrownBy(() -> Province.of("纽约"))
                .isInstanceOf(IllegalArgumentException.class);
        // 带「省」字的全称也拒绝：库里存的是简称，混入全称会让 region 判省/判市失效
        assertThatThrownBy(() -> Province.of("江苏省"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("直辖市恰 4 个；扩到 31 值后不得仍只认上海（否则下钻产生假告警）")
    void municipalitiesAreFourNotOne() {
        assertThat(Arrays.stream(Province.values()).filter(Province::isMunicipality)
                .map(Province::code).toList())
                .containsExactlyInAnyOrder("北京", "天津", "上海", "重庆");
        assertThat(Province.JIANGSU.isMunicipality()).isFalse();
    }

    @Test
    @DisplayName("赛道恰 5 值；「未判定」以 null 承载，不是枚举成员（ck_ent_02）")
    void trackHasFiveValuesAndNullMeansUndetermined() {
        assertThat(Arrays.stream(Track.values()).map(Track::code).toList())
                .containsExactly("软件", "数据", "智能", "云计算", "其他");
        assertThat(Arrays.stream(Track.values()).map(Track::code).toList())
                .doesNotContain("未判定");
        assertThat(enterpriseWithTrack(null).track()).isNull();
    }

    private static Enterprise newEnterprise(String name, String creditCode) {
        return new Enterprise(1L, name, creditCode, Province.JIANGSU, "南京",
                Track.SOFTWARE, FIRST_SEEN, SourceChannel.RECRUITMENT_PLATFORM);
    }

    private static Enterprise enterpriseWithTrack(Track track) {
        return new Enterprise(1L, "南京某某科技有限公司", null, Province.JIANGSU, "南京",
                track, FIRST_SEEN, SourceChannel.RECRUITMENT_PLATFORM);
    }
}
