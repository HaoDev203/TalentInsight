package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.analysis.domain.gap.SupplySnapshot;
import com.njuit.ti.analysis.domain.port.CourseCoverageReader;
import com.njuit.ti.analysis.domain.repository.MetricFilter;
import com.njuit.ti.analysis.infra.mapper.AnalysisQueryMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 课程供给快照（v_course_skill_coverage，V3 段视图；ti_analysis 只授 SELECT）。
 *
 * <p>视图不含课程编号列，{@code SupplySnapshot.Course.code} 传空串 —— 它是展示字段，
 * 传空串表示「本视图未提供」，不是编一个 SE201 出来。已登记为缺口。
 * dataVersion 用取数时刻，保证缓存键含数据版本（spec :480）；视图本身没有版本列。
 */
@Profile("!test")
@Repository
public class CourseCoverageReaderImpl implements CourseCoverageReader {

    private final AnalysisQueryMapper mapper;
    private final Clock clock;

    public CourseCoverageReaderImpl(AnalysisQueryMapper mapper, Clock clock) {
        this.mapper = mapper;
        this.clock = clock;
    }

    @Override
    public SupplySnapshot load(MetricFilter filter) {
        Map<Long, CourseAcc> courses = new LinkedHashMap<>();
        Map<Long, TagAcc> tags = new LinkedHashMap<>();
        for (Map<String, Object> row : mapper.courseCoverage()) {
            long courseId = SqlValues.num(row, "course_id");
            long tagId = SqlValues.num(row, "skill_tag_id");
            String courseName = SqlValues.str(row, "course_name");
            String tagName = SqlValues.str(row, "skill_tag_name");
            if (courseId <= 0 || tagId <= 0 || courseName == null || tagName == null) {
                continue;
            }
            courses.computeIfAbsent(courseId, k -> new CourseAcc(courseName)).tagIds.add(tagId);
            tags.computeIfAbsent(tagId, k -> new TagAcc(tagName)).courseNames.add(courseName);
        }
        List<SupplySnapshot.Course> courseList = courses.entrySet().stream()
                .map(e -> new SupplySnapshot.Course(e.getKey(), "", e.getValue().name, e.getValue().tagIds))
                .toList();
        List<SupplySnapshot.CoveredTag> tagList = tags.entrySet().stream()
                .map(e -> new SupplySnapshot.CoveredTag(e.getKey(), e.getValue().name, e.getValue().courseNames))
                .toList();
        return new SupplySnapshot(courseList, tagList,
                "v_course_skill_coverage@" + clock.instant());
    }

    private static final class CourseAcc {
        private final String name;
        private final List<Long> tagIds = new ArrayList<>();

        private CourseAcc(String name) {
            this.name = name;
        }
    }

    private static final class TagAcc {
        private final String name;
        private final List<String> courseNames = new ArrayList<>();

        private TagAcc(String name) {
            this.name = name;
        }
    }
}
