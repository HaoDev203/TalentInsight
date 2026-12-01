package com.njuit.ti.analysis.interfaces.dto;

import java.util.List;

/**
 * 区域下钻视图（`GET /query/regions/drilldown`；plan 6.2；tasks 4.4.4、REQ-11、AC-14）。
 *
 * <p><b>{@code warnings} 是判据的一部分，不是装饰。</b>「省市合计不一致」时接口必须让这个
 * 事实出现在响应体里（4.4.3 判据原文），而不是悄悄返回一组对不上的数字：差额被摊派掉之后，
 * 两条口径永远对得上，下一次真出问题谁也发现不了。
 *
 * @param province      省份
 * @param provinceTotal 省级岗位数
 * @param cities        各市岗位数（原样，不做摊派）
 * @param warnings      可展示的告警；一致时为空数组（空数组 ≠ 字段缺失）
 * @param singleNode    是否单节点（直辖市：省级即市级，下钻只有一层）
 */
public record RegionDrilldownVO(String province,
                                long provinceTotal,
                                List<CityVO> cities,
                                List<String> warnings,
                                boolean singleNode) {

    public RegionDrilldownVO {
        cities = List.copyOf(cities);
        warnings = List.copyOf(warnings);
    }

    /** @param city 市名；直辖市时与 {@code province} 同名 */
    public record CityVO(String city, long count) {
    }
}
