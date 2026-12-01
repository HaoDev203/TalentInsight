package com.njuit.ti.resource.interfaces;

import com.njuit.ti.common.enums.ProjectResourceType;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.application.ProjectCaseService;
import com.njuit.ti.resource.domain.CaseKnowledgePoint;
import com.njuit.ti.resource.domain.ProjectCase;
import com.njuit.ti.resource.interfaces.dto.DownloadTicketVO;
import com.njuit.ti.resource.interfaces.dto.ProjectCaseRequest;
import com.njuit.ti.resource.interfaces.dto.ProjectCaseVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 项目案例接口（tasks 4.5.4；SCN-06、REQ-24、AC-30/AC-60/AC-61、D-30/D-32、plan 6.2）。
 *
 * <p><b>案例与技能点必须多对多</b>（D-30）：一个案例可挂多门课的技能点，这正是跨课程复用的
 * 唯一依据；也因此「检索」能从任一门课命中同一份案例。
 *
 * <p><b>下载只发令牌，不出路径</b>（4.5.4 判据）：响应是
 * {@link DownloadTicketVO}（令牌 + 临时地址 + 到期秒），磁盘路径既不在列表里也不在下载响应里。
 * 无文件的案例（上传中断、0 字节）返回 **40901** 而不是空令牌——发一个永远打不开的地址，
 * 用户会以为是链接过期。
 *
 * <p><b>上传的二进制落盘不在本层。</b>`resources[]` 里带的是已落盘文件的元信息
 * （`fileName`/`contentType`/`sizeBytes`/`storagePath`），字节写入由 `FileStorage.store`
 * 在 5.4.1 的存储服务里完成；4.5 只负责把元信息与关联关系落成聚合。这样拆分是因为
 * 「谁写字节」与「谁能查案例」是两条权限线（4.5.3 判据只要求下载侧鉴权）。
 *
 * <p>权限按 spec 4.4「项目案例与实践资源管理」行：专业负责人 ●、教师 ○ + 下载。
 * 教师的 △ 不在此行（本项目只读 + 下载），数据分析员为 —。
 */
@RestController
@RequestMapping("/api/v1/resource/project-cases")
public class ProjectCaseController {

    private static final RoleCode[] READERS = {RoleCode.MAJOR_LEADER, RoleCode.TEACHER};
    private static final RoleCode[] WRITERS = {RoleCode.MAJOR_LEADER};

    private final ProjectCaseService service;

    public ProjectCaseController(ProjectCaseService service) {
        this.service = service;
    }

    /**
     * 检索（可跨课程）。
     *
     * @param keyword  关键字，命中名称/行业场景/文件名；空 = 不筛
     * @param courseId 课程；给了就只看该课程技能点下的案例，空 = 全部
     */
    @GetMapping
    public ApiResponse<List<ProjectCaseVO>> search(AuthContext auth,
                                                   @RequestParam(value = "keyword", required = false) String keyword,
                                                   @RequestParam(value = "courseId", required = false) Long courseId) {
        auth.requireAnyRole(READERS);
        // 不给课程就是不跨课程筛选（服务层另有一个不带 courseId 的重载），
        // 不用哨兵值冒充「全部课程」——那样会把「这门课没有技能点」和「不筛课程」混成一个分支
        List<ProjectCase> cases = courseId == null
                ? service.search(keyword)
                : service.search(keyword, courseId);
        List<ProjectCaseVO> rows = new ArrayList<>(cases.size());
        for (ProjectCase projectCase : cases) {
            rows.add(ProjectCaseVO.of(projectCase));
        }
        return ApiResponse.ok(rows);
    }

    /** 新建案例；返回体键名按 plan 6.2 原文 `{caseId}`。 */
    @PostMapping
    public ApiResponse<Map<String, Long>> create(AuthContext auth,
                                                 @Valid @RequestBody(required = false) ProjectCaseRequest request) {
        auth.requireAnyRole(WRITERS);
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "案例信息必填");
        }
        try {
            ProjectCase saved = service.create(build(request, auth.userId()));
            return ApiResponse.ok(Map.of("caseId", saved.id()));
        } catch (IllegalArgumentException e) {
            // DC-09「至少关联 1 个技能点」、名称必填都在领域构造器里，IAE 一律是填错 → 40001
            throw new BusinessException(ErrorCode.PARAM_INVALID, "%s", e.getMessage());
        }
    }

    /**
     * 下载：签发短时令牌。
     *
     * @throws BusinessException 40901 案例没有可下载文件（D-32：路径空或 0 字节）
     */
    @GetMapping("/{id}/download")
    public ApiResponse<DownloadTicketVO> download(AuthContext auth, @PathVariable long id) {
        // 教师有下载权（矩阵「○ + 下载」），故与读取同一组角色
        auth.requireAnyRole(READERS);
        return ApiResponse.ok(DownloadTicketVO.of(service.download(id)));
    }

    /**
     * DTO → 领域对象。
     *
     * <p><b>关联行的 `caseId` 用 {@code -1L} 占位</b>：主键要等仓储插入后才有，而
     * {@link CaseKnowledgePoint} 要求 `caseId` 非空（关联表的外键语义）。占位值与本模块
     * 既有用例一致（见 `ProjectCaseServiceTest` 的「保存前占位，仓储分配 case id」），
     * 由仓储在落库时按新主键回填——**不改成允许 null**，那会让「关联行属于谁」失去约束。
     *
     * @param userId 上传人取身份头，报文里没有该字段（前端能传就能伪造上传人）
     */
    private static ProjectCase build(ProjectCaseRequest request, long userId) {
        List<Long> kpIds = request.kpIds() == null ? List.of() : request.kpIds();
        List<CaseKnowledgePoint> links = new ArrayList<>(kpIds.size());
        for (Long kpId : kpIds) {
            links.add(new CaseKnowledgePoint(null, -1L, kpId));
        }
        Map<String, Object> resource = request.resources() == null || request.resources().isEmpty()
                ? Map.of()
                : request.resources().get(0);
        return new ProjectCase(null, request.name(),
                resourceType(resource.get("resourceType")),
                text(resource.get("fileName")), text(resource.get("storagePath")),
                text(resource.get("contentType")), count(resource.get("sizeBytes")),
                text(resource.get("industryScene")), userId, LocalDateTime.now(), links);
    }

    private static ProjectResourceType resourceType(Object raw) {
        String text = text(raw);
        if (text == null) {
            // 资源类型是必填列；缺省填「案例文档」等于替用户做决定，故显式拒绝
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "资源类型必填：resourceType（案例文档/数据集/代码工程/实验指导）");
        }
        for (ProjectResourceType candidate : ProjectResourceType.values()) {
            if (candidate.code().equals(text) || candidate.name().equalsIgnoreCase(text)) {
                return candidate;
            }
        }
        throw new BusinessException(ErrorCode.PARAM_INVALID, "未知资源类型：%s", text);
    }

    private static String text(Object raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.toString().trim();
        return value.isEmpty() ? null : value;
    }

    private static long count(Object raw) {
        if (raw == null) {
            return 0;
        }
        try {
            return Long.parseLong(raw.toString().trim());
        } catch (NumberFormatException e) {
            // 字节数解析失败按 0 处理会让案例静默变成「不可下载」，与用户意图相反，故显式拒绝
            throw new BusinessException(ErrorCode.PARAM_INVALID, "sizeBytes 必须是整数：%s", raw);
        }
    }
}
