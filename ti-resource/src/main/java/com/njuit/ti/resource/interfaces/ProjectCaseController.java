package com.njuit.ti.resource.interfaces;

import com.njuit.ti.common.enums.ProjectResourceType;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.storage.FileStorage;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.resource.application.ProjectCaseService;
import com.njuit.ti.resource.domain.CaseKnowledgePoint;
import com.njuit.ti.resource.domain.ProjectCase;
import com.njuit.ti.resource.interfaces.dto.DownloadTicketVO;
import com.njuit.ti.resource.interfaces.dto.ProjectCaseRequest;
import com.njuit.ti.resource.interfaces.dto.ProjectCaseVO;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
 * <p><b>两条写入路径，分工明确</b>（v4.71 / P-88）：`POST /project-cases` 仍只收**元信息**
 * （`fileName`/`contentType`/`sizeBytes`/`storagePath`），适用于「文件已在存储里、只需登记」；
 * `POST /project-cases/upload` 一次完成**字节落盘 + 元信息落库**，供界面直接上传。
 * 前者不改契约，是因为 plan 6.2 的既有 JSON 报文与 4.5.3 的用例都按它编写——把 `consumes`
 * 改成 multipart 会让原契约失效；后者存在，是因为在此之前**全系统只有下载端点**，
 * 界面即使做出表单也无处安放文件，只能让用户手填磁盘路径。
 *
 * <p><b>落盘不在本层造第二套规则</b>：`/upload` 调 {@link FileStorage#store}，类型白名单
 * （`xlsx/xls/csv/docx/pdf/zip/png/jpg/jpeg/txt`）与 20MB 上限都由存储实现决定。本层只做
 * 「读字节 → 交存储 → 拿相对路径 → 交给领域」。这样换对象存储时改实现即可，接口不动。
 *
 * <p>权限按 spec 4.4「项目案例与实践资源管理」行：专业负责人 ●、教师 ○ + 下载。
 * 教师的 △ 不在此行（本项目只读 + 下载），数据分析员为 —。上传与登记同属写操作，
 * 权限同为 {@link #WRITERS}。
 */
@RestController
@RequestMapping("/api/v1/resource/project-cases")
public class ProjectCaseController {

    private static final RoleCode[] READERS = {RoleCode.MAJOR_LEADER, RoleCode.TEACHER};
    private static final RoleCode[] WRITERS = {RoleCode.MAJOR_LEADER};

    private final ProjectCaseService service;
    private final FileStorage storage;

    public ProjectCaseController(ProjectCaseService service, FileStorage storage) {
        this.service = service;
        this.storage = storage;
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
     * 上传新案例：字节落盘 + 元信息落库，一次完成（v4.71 / P-88）。
     *
     * <p>与 `POST /project-cases` 的区别只在**谁写字节**：本端点自己调
     * {@link FileStorage#store}，调用方不必知道存储结构、也拿不到磁盘路径。
     *
     * <p>参数取舍：`kpIds` 用逗号分隔的 id 列表（`1,2,3`）而不是多次同名参数——multipart
     * 下同名参数虽可重复，但前端 `FormData.append` 的写法在两者间极易混淆，逗号分隔只有一种解。
     *
     * <p>`contentType` 可能为空（部分浏览器/客户端不送 Content-Type）：落 `application/octet-stream`
     * 兜底，因为 `project_case.content_type` 是 NOT NULL——留 null 会让整条记录插入失败，
     * 而「类型未知」本身是该用 octet-stream 表达的事实，不是我方做了个猜测。
     *
     * @throws BusinessException 40001：未上传文件 / 名称为空 / 类型不在白名单 / 超 20MB /
     *                           未关联知识点（DC-09，由领域层判）
     */
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<Map<String, Long>> upload(
            AuthContext auth,
            @RequestParam("file") MultipartFile file,
            @RequestParam("name") String name,
            @RequestParam("resourceType") String resourceType,
            @RequestParam(value = "industryScene", required = false) String industryScene,
            @RequestParam(value = "kpIds", required = false) List<Long> kpIds) {
        auth.requireAnyRole(WRITERS);
        if (file == null || file.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请上传案例文件");
        }
        byte[] content;
        try {
            content = file.getBytes();
        } catch (IOException e) {
            // 读上传流失败属请求侧问题（连接中断），不是系统故障：显式 40001 并保留原因
            throw new BusinessException(ErrorCode.PARAM_INVALID, "读取上传文件失败：" + e.getMessage());
        }
        String fileName = file.getOriginalFilename();
        String relative = storage.store(fileName, content);

        Map<String, Object> resource = new LinkedHashMap<>();
        resource.put("resourceType", resourceType);
        resource.put("fileName", fileName);
        resource.put("storagePath", relative);
        resource.put("contentType", file.getContentType() == null || file.getContentType().isBlank()
                ? MediaType.APPLICATION_OCTET_STREAM_VALUE : file.getContentType());
        // 用实际字节数，不用 getSize()：两者在流式上传下可能不一致，落库要与落盘一致
        resource.put("sizeBytes", content.length);
        if (industryScene != null && !industryScene.isBlank()) {
            resource.put("industryScene", industryScene);
        }
        try {
            // 复用 build：资源类型校验、名称校验、DC-09 全走同一套，不建第二条口径
            ProjectCase saved = service.create(build(
                    new ProjectCaseRequest(name, kpIds, List.of(resource)), auth.userId()));
            return ApiResponse.ok(Map.of("caseId", saved.id()));
        } catch (IllegalArgumentException e) {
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
