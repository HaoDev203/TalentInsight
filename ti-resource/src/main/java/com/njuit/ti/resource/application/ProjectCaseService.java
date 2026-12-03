package com.njuit.ti.resource.application;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.storage.FileStorage;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.domain.KnowledgePoint;
import com.njuit.ti.resource.domain.ProjectCase;
import com.njuit.ti.resource.domain.repository.KnowledgePointRepository;
import com.njuit.ti.resource.domain.repository.ProjectCaseRepository;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;

/**
 * 项目案例维护与下载（tasks 3.6.6；SCN-06、REQ-24、AC-30/AC-60、DC-09、D-32）。
 *
 * <p>跨课程检索按「课程 → 技能点 → 案例关联」走，案例本身可挂多门课的技能点；
 * 关联至少 1 个技能点由领域构造器守（DC-09），服务不重复判断。
 *
 * <p>下载只返回 {@link FileStorage} 签发的短时令牌地址，磁盘路径不出服务；
 * 无文件的案例显式 40901，不给空令牌。覆盖率分子口径由 `CoverageCalculator` 的
 * `ProjectCase.countable()` 承担，本服务不另写「有没有文件」的判断。
 */
@Service
public final class ProjectCaseService {

    private static final Duration DOWNLOAD_TTL = Duration.ofMinutes(5);

    private final ProjectCaseRepository cases;
    private final KnowledgePointRepository points;
    private final FileStorage storage;

    public ProjectCaseService(ProjectCaseRepository cases, KnowledgePointRepository points,
                              FileStorage storage) {
        this.cases = Objects.requireNonNull(cases, "案例仓储不能为空");
        this.points = Objects.requireNonNull(points, "技能点仓储不能为空");
        this.storage = Objects.requireNonNull(storage, "文件存储端口不能为空");
    }

    public ProjectCase create(ProjectCase projectCase) {
        return cases.save(projectCase);
    }

    /** 按关键词 + 课程检索；同一案例关联多门课的技能点时，从任一门课都能命中。 */
    public List<ProjectCase> search(String keyword, long courseId) {
        List<Long> pointIds = points.findByCourse(courseId).stream()
                .map(KnowledgePoint::id).toList();
        // 关联判定走领域方法：覆盖率统计用的是同一句（见 ProjectCase.linkedToAny）
        return matching(cases.findAll().stream().filter(c -> c.linkedToAny(pointIds)).toList(), keyword);
    }

    /** 按关键词检索，不限课程（`GET /project-cases` 不给 courseId 时）。 */
    public List<ProjectCase> search(String keyword) {
        return matching(cases.findAll(), keyword);
    }

    /** 关键词命中名称 / 行业场景 / 文件名；空串视为「不筛」，与「筛一个空串」区分。 */
    private static List<ProjectCase> matching(List<ProjectCase> source, String keyword) {
        String needle = keyword == null ? "" : keyword.trim();
        return source.stream().filter(c -> needle.isEmpty() || contains(c, needle)).toList();
    }

    private static boolean contains(ProjectCase c, String needle) {
        return (c.name() != null && c.name().contains(needle))
                || (c.industryScene() != null && c.industryScene().contains(needle))
                || (c.fileName() != null && c.fileName().contains(needle));
    }

    public FileStorage.DownloadTicket download(long caseId) {
        ProjectCase projectCase = cases.findById(caseId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID, "案例不存在：%s", caseId));
        if (!projectCase.countable()) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "案例没有可下载文件：%s", caseId);
        }
        return storage.issueDownloadTicket(projectCase.storagePath(), DOWNLOAD_TTL);
    }
}
