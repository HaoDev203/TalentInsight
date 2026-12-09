package com.njuit.ti.analysis.domain.metric;

import com.njuit.ti.analysis.domain.repository.MetricFilter;

/**
 * 「全库口径」指标的维度守卫（tasks 4.4.23；plan v0.68 的 6.2）。
 *
 * <p><b>为什么需要这个类。</b>MET-04「季度新增企业数」算的是「全库企业主体本季度比上季度多了几家」，
 * MET-10「数据质量」算的是「导入成功的行里有多少归到了标准岗位」——{@code imp_row_result}
 * 里没有企业 / 岗位 / 技能三列。给它们带维度切片时，取数拿不到对应的条件：
 * 要么返回全库数字（界面上看起来「筛过了」），要么抛一个没人预期到的异常。
 * 后者的危害更小：**用户以为看到的是这家企业 / 这个岗位的数据**，实际是全库的（BI-12）。
 *
 * <p>MET-02「技能标签数」属另一类：它的计数对象本身还没裁决（OI-14），当前统计的是标签词表
 * 按创建时间的规模，与企业 / 岗位 / 技能帖子无关。它同样不能带维度给数——但原因不是「按维度
 * 算不出来」，而是「这个数根本不是按帖子算的」，故理由单独写（否则用户会去找一个不存在的口径）。
 *
 * <p><b>为什么集中在 domain 而不是各填一处。</b>批量端点与单项端点各写一遍，
 * 就会出现「一个置空、一个照旧返回数字」的分叉——两个入口读同一份数据却给不同结论，
 * 谁也不知道该信哪个。规则只写这里，两个服务都问它。
 *
 * <p><b>为什么返回原因字符串而不是 {@code Optional} / 自定义异常。</b>调用方只有两种处置：
 * 「能算」与「不能算，原因是这句话」。返回 {@code null} 表示能算，是最少仪式的表达。
 *
 * <p><b>为什么两个入口都必须把原因原样放进 {@code MetricValue.reason}。</b>
 * 一度让单项端点抛 40001、批量端点回 {@code value=null}，被 5.8.3 的一致性用例当场拦住：
 * BI-11 要求同一指标同一条件在**两个入口逐字段相等**，一个抛错一个给值，
 * 调用方拿到的结论取决于它调了哪个端点——比「两边都算错」更难排查。
 * 故原因在这里就带上指标编码，两个服务都直接 {@code MetricValue.uncomputable(reason)}。
 *
 * <p><b>判断依据是「有没有维度切片」，不是「维度是不是企业」。</b>岗位 / 技能切片同样算不出来，
 * 只是原因不同（取数没有按它们聚合）。把三种维度一起拦，比只拦企业更早暴露问题——
 * 否则下一个人按岗位筛 MET-04，会重新踩一遍同一个坑。
 */
public final class GlobalOnlyMetrics {

    private GlobalOnlyMetrics() {
    }

    /**
     * 该指标在该筛选条件下是否算不出来。
     *
     * <p>返回的句子已带上指标编码（形如「MET-04 不可计算：…」）：两个入口都把它原样塞进
     * {@code MetricValue.reason}，前缀放在这里才能保证两边逐字相等（BI-11）。
     *
     * @param code   指标编码
     * @param filter 筛选条件；{@code null} 视为「不带维度」（时间窗另有守卫）
     * @return 不可计算的原因；{@code null} = 可以算
     */
    public static String unsupportedReason(MetricCode code, MetricFilter filter) {
        if (code == null || filter == null) {
            return null;
        }
        boolean sliced = filter.enterpriseId() != null
                || filter.stdPositionId() != null
                || filter.skillTagId() != null;
        if (!sliced) {
            return null;
        }
        return switch (code) {
            // 理由里不写 OI-14 / 表名：这段字会原样显示在业务界面上（4.4.22 的判据）。
            // 「计数对象待裁决」用「按标签词表统计、不区分帖子的企业与岗位」表达即可。
            case MET_02 -> code.code() + " 不可计算：技能标签数按标签词表统计（每个标签只算一次），"
                    + "不区分帖子来自哪家企业、哪个岗位；本次筛选带了这类条件，"
                    + "给全库的标签数会被读成「这家企业涉及这些标签」（BI-12）";
            case MET_04 -> code.code() + " 不可计算：季度新增企业数是全库口径"
                    + "（全库企业主体本季比上季的增量），不按企业 / 岗位 / 技能切片；"
                    + "本次筛选带了维度，故不给沿用全库条件的数字";
            case MET_10 -> code.code() + " 不可计算：数据质量是全库口径"
                    + "（按导入批次统计，分母是导入成功行数），导入行没有企业 / 岗位 / 技能维度，"
                    + "故不按这三种条件切片计算";
            // 其余指标的取数（countPostsFiltered / countByCity）本来就带这三种条件，不受影响
            default -> null;
        };
    }
}
