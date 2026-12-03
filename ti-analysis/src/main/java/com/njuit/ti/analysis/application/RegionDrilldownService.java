package com.njuit.ti.analysis.application;

import com.njuit.ti.analysis.domain.metric.MetricCalculator;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.domain.repository.MetricQueryRepository;
import com.njuit.ti.common.enums.Province;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * 区域两级下钻（tasks 3.3.8；SCN-03、REQ-11、AC-14）。
 *
 * <p><b>省级值与各市之和必须相等。</b>两者来自两条查询（省级聚合 vs 按市分组），
 * 只要筛选口径有偏差（例如省级含「城市为空」的帖子、按市分组却把它们丢了），两个数就会不等。
 * 此时<b>显式告警</b>：返回一条可展示的告警项，说明差额。**不做事后调整**——
 * 把差额摊给某个市（哪怕是最小的那个）会让两条口径永远对得上，而下一次真出问题时
 * 谁也发现不了；把省级值改成各市之和则等于用一条错误的查询覆盖另一条。
 *
 * <p><b>直辖市单节点。</b>直辖市没有下级地级市，下钻只有一层。硬造「北京市 → 北京市」的两层，
 * 界面上会出现一个永远只有一个子项的下钻箭头，看起来像少了数据。
 * 全国口径下有四个直辖市（北京 / 天津 / 上海 / 重庆），判定统一走
 * {@link Province#isMunicipality()}，不在本类里写死任何一个值。
 *
 * <p><b>不做「全省下钻」。</b>未指定省份时拒绝：那不是下钻，是「不筛区域」，
 * 应当走汇总查询（3.3.6）。允许它会让「区域」维度在界面上有两个入口，两条口径。
 *
 * <p>对应 tasks 3.3.8。
 */
@Service
public final class RegionDrilldownService {

    /** 直辖市集合由 {@link Province#isMunicipality()} 判定（全国口径下共四个）。 */
    private static final java.util.Set<String> MUNICIPALITY_CODES =
            Province.all().stream().filter(Province::isMunicipality)
                    .map(Province::code).collect(java.util.stream.Collectors.toUnmodifiableSet());

    private final MetricQueryRepository repository;

    public RegionDrilldownService(MetricQueryRepository repository) {
        this.repository = Objects.requireNonNull(repository, "指标取数端口不能为空");
    }

    /**
     * 下钻结果。
     *
     * @param province      省份
     * @param provinceTotal 省级岗位数
     * @param cities        各市岗位数（原样，不做摊派）
     * @param warnings      合计不一致等可展示告警；一致时为空
     * @param singleNode    是否单节点（直辖市）
     */
    public record RegionDrilldown(String province, long provinceTotal,
                                  List<MetricCalculator.CityCount> cities,
                                  List<String> warnings, boolean singleNode) {

        public RegionDrilldown {
            cities = List.copyOf(cities);
            warnings = List.copyOf(warnings);
        }
    }

    /**
     * 按省份下钻到市。
     *
     * @throws BusinessException 40001：筛选条件为空，或未指定省份
     */
    public RegionDrilldown drilldown(MetricFilter filter) {
        if (filter == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "筛选条件不能为空（AC-13）");
        }
        String province = filter.province();
        if (province == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "区域下钻必须指定省份：全省请走汇总查询（REQ-11 是两级下钻）");
        }

        long provinceTotal = repository.countPositions(filter).current();
        List<MetricCalculator.CityCount> cities = repository.countByCity(filter);
        boolean singleNode = isMunicipality(province);

        if (singleNode) {
            // 直辖市：省级即市级，单节点；此时「各市之和」恒等于省级值，不需要比对
            List<MetricCalculator.CityCount> node =
                    List.of(new MetricCalculator.CityCount(province, provinceTotal));
            return new RegionDrilldown(province, provinceTotal, node, List.of(), true);
        }

        long sum = 0;
        for (MetricCalculator.CityCount city : cities) {
            sum += city.count();
        }
        List<String> warnings = sum == provinceTotal
                ? List.of()
                : List.of("各市合计 " + sum + " 与省级值 " + provinceTotal
                        + " 不一致（差额 " + (provinceTotal - sum) + "），请核对筛选口径；本服务不摊派差额");
        return new RegionDrilldown(province, provinceTotal, cities, warnings, false);
    }

    private static boolean isMunicipality(String province) {
        return MUNICIPALITY_CODES.contains(province);
    }
}
