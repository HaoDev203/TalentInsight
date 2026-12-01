package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.domain.gap.SupplySnapshot;
import com.njuit.ti.analysis.domain.repository.MetricFilter;

import java.util.List;

/** {@link CourseCoverageReader} 的测试替身：可编排课程覆盖，模拟视图未建（空快照）。 */
public final class FakeCourseCoverageReader implements CourseCoverageReader {

    private List<SupplySnapshot.Course> courses = List.of();
    private List<SupplySnapshot.CoveredTag> coveredTags = List.of();
    private String dataVersion = "sv-1";

    public FakeCourseCoverageReader withCourses(List<SupplySnapshot.Course> courses) {
        this.courses = List.copyOf(courses);
        return this;
    }

    public FakeCourseCoverageReader withCoveredTags(List<SupplySnapshot.CoveredTag> tags) {
        this.coveredTags = List.copyOf(tags);
        return this;
    }

    public FakeCourseCoverageReader withDataVersion(String version) {
        this.dataVersion = version;
        return this;
    }

    @Override
    public SupplySnapshot load(MetricFilter filter) {
        return new SupplySnapshot(courses, coveredTags, dataVersion);
    }
}
