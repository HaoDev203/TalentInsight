package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.gap.DemandSnapshot;
import com.njuit.ti.analysis.domain.repository.MetricFilter;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@link DemandTagSource} 的测试替身：可编排需求侧标签与支撑数。 */
public final class FakeDemandTagSource implements DemandTagSource {

    private List<DemandSnapshot.HotTag> hotTags = List.of();
    private List<DemandSnapshot.ShortageTag> shortageTags = List.of();
    private String dataVersion = "dv-1";
    private final Map<Long, TagSupport> support = new LinkedHashMap<>();
    private long defaultPostCount = 10;
    private long defaultEnterpriseCount = 5;
    private int loadCalls;

    public FakeDemandTagSource withHotTags(List<DemandSnapshot.HotTag> tags) {
        this.hotTags = List.copyOf(tags);
        return this;
    }

    public FakeDemandTagSource withShortageTags(List<DemandSnapshot.ShortageTag> tags) {
        this.shortageTags = List.copyOf(tags);
        return this;
    }

    public FakeDemandTagSource withDataVersion(String version) {
        this.dataVersion = version;
        return this;
    }

    /** 为某方向标签集合指定支撑数；未指定时用默认值。 */
    public FakeDemandTagSource withSupport(long postCount, long enterpriseCount, Long... tagIds) {
        for (Long id : tagIds) {
            support.put(id, new TagSupport(postCount, enterpriseCount));
        }
        return this;
    }

    public FakeDemandTagSource withDefaultSupport(long postCount, long enterpriseCount) {
        this.defaultPostCount = postCount;
        this.defaultEnterpriseCount = enterpriseCount;
        return this;
    }

    public int loadCalls() {
        return loadCalls;
    }

    @Override
    public DemandSnapshot loadDemand(MetricFilter filter, int topN) {
        loadCalls++;
        return new DemandSnapshot(hotTags, shortageTags, dataVersion);
    }

    @Override
    public TagSupport supportOf(Collection<Long> tagIds, MetricFilter filter) {
        long posts = 0;
        long enterprises = 0;
        boolean any = false;
        for (Long id : tagIds) {
            TagSupport s = support.get(id);
            if (s != null) {
                posts = Math.max(posts, s.postCount());
                enterprises = Math.max(enterprises, s.enterpriseCount());
                any = true;
            }
        }
        if (!any) {
            return new TagSupport(defaultPostCount, defaultEnterpriseCount);
        }
        return new TagSupport(posts, enterprises);
    }
}
