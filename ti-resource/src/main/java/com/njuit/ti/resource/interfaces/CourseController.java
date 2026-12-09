package com.njuit.ti.resource.interfaces;

import com.njuit.ti.common.enums.CourseStatus;
import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.common.web.PageQuery;
import com.njuit.ti.resource.application.CourseService;
import com.njuit.ti.resource.domain.Course;
import com.njuit.ti.resource.interfaces.dto.CoursePageVO;
import com.njuit.ti.resource.interfaces.dto.CourseRequest;
import com.njuit.ti.resource.interfaces.dto.CourseVO;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 课程维护接口（tasks 4.5.2；SCN-06、REQ-23、AC-29、plan 6.2）。
 *
 * <p><b>删除是软删（v4.96 起）</b>：`DELETE /{id}` 把课程与它下面全部知识技能点一起置
 * `is_deleted = 1`——行保留、列表与覆盖率的分母同时缩小。原 4.5.2 判据写的是「停开课用
 * 状态接口，不提供物理删除」，那句只否掉**物理**删除，却被读成「不许删」，于是误建的课
 * （真机上就有一门名叫「1」的课）在界面上没有任何出路。**停开与删除并存**：停开是
 * `PUT` 带 `status=停开`（课程还在，历史可查），删除是「整门课退出课程体系」。
 *
 * <p><b>`PUT` 目前只能改状态。</b>领域 {@code Course} 不提供「改名称/学分/学时」的出口
 * （除状态外全部字段 final），接口层若自己拼一个新实例就等于绕过领域不变量。
 * 该缺口登记在 tasks P-64，补 `with...` 方法属 2.2.x 的回改，不在接口层解决。
 *
 * <p><b>分页在内存切片。</b>端口只有 `findAll()`，Phase 4 不预写一个没人调用的分页端口方法
 * （会把 5.x 的 Mapper 逼成两套口径）；5.x 补 SQL 分页时只改适配器。
 *
 * <p>权限按 spec 4.4「课程体系与知识技能点维护」行：专业负责人 ●、
 * 教师 △（按矩阵读法第 2 条**默认拒绝**，故写操作只给负责人）。
 * 读放开到教师：SCN-06 要求教师提课程更新建议，若看不到课程现状该场景无法使用；
 * △ 待确认的是「维护」权限，不是只读。数据分析员该行为 —，读写皆拒。
 */
@RestController
@RequestMapping("/api/v1/resource/courses")
public class CourseController {

    private static final RoleCode[] READERS = {RoleCode.MAJOR_LEADER, RoleCode.TEACHER};
    private static final RoleCode[] WRITERS = {RoleCode.MAJOR_LEADER};

    private final CourseService service;

    public CourseController(CourseService service) {
        this.service = service;
    }

    /** 课程列表（分页）。 */
    @GetMapping
    public ApiResponse<CoursePageVO> list(AuthContext auth,
                                          @RequestParam(value = "page", required = false) Integer page,
                                          @RequestParam(value = "size", required = false) Integer size) {
        auth.requireAnyRole(READERS);
        PageQuery query = PageQuery.of(page, size);
        List<Course> all = service.list();
        int from = (int) Math.min(query.offset(), all.size());
        int to = Math.min(from + query.size(), all.size());
        List<CourseVO> rows = new ArrayList<>(to - from);
        for (Course course : all.subList(from, to)) {
            rows.add(CourseVO.of(course));
        }
        // total 是筛选后的总条数，不是本页条数（分页器据此算总页数）
        return ApiResponse.ok(new CoursePageVO(rows, all.size()));
    }

    /** 新建课程；返回体键名按 plan 6.2 原文 `{courseId}`。 */
    @PostMapping
    public ApiResponse<Map<String, Long>> create(AuthContext auth,
                                                 @Valid @RequestBody(required = false) CourseRequest request) {
        auth.requireAnyRole(WRITERS);
        if (request == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "课程信息必填");
        }
        try {
            // build 内含领域构造器：名称/专业为空、学分 ≤ 0、学时 ≤ 0 都会抛 IAE，
            // 必须在这里翻成 40001，否则全局兜底会把用户填错报成 50000
            return ApiResponse.ok(Map.of("courseId", service.create(build(request)).id()));
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "%s", e.getMessage());
        }
    }

    /**
     * 修改课程：本期只承载「停开 / 恢复在用」这一次状态变更。
     *
     * <p>`status` 缺失返回 40001 而不是「保持原状」——一个什么都没改的 PUT 会让前端以为
     * 保存成功，而实际上没有发生任何变更。
     */
    @PutMapping("/{id}")
    public ApiResponse<Void> update(AuthContext auth,
                                    @PathVariable long id,
                                    @RequestBody(required = false) CourseRequest request) {
        auth.requireAnyRole(WRITERS);
        if (request == null || request.status() == null || request.status().isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "修改课程本期只能改状态：status 必填（在用/停开）");
        }
        CourseStatus status = CourseStatus.of(request.status())
                .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                        "未知课程状态：%s（可选 在用/停开/拟新增）", request.status()));
        service.changeStatus(id, status);
        return ApiResponse.ok(null);
    }

    /**
     * 删除课程（tasks 4.5.9；AC-74 / AC-75）。
     *
     * <p>**软删 + 级联**：课程与其全部知识技能点一起从列表与覆盖率分母里消失，数据行保留
     * （`D-41` 的零 `DELETE` 不变）。不存在或已删过 → `404/40401`，不返回成功——
     * 否则界面会提示「已删除」而实际什么都没发生。
     *
     * <p><b>同名课程可以反复建、反复删</b>：软删时仓储层把课名改成「原名（已删除#id）」
     * （`Course.tombstoneName`），已删行因此不再占着课名（`uk_course_name (name, is_deleted)`，
     * DBD-04）。`409/40901` 只剩「腾名后与另一门在用课程重名」这一极端边界——不再出现
     * 「该课名已删除、请先归档」这类要使用者去处理唯一键的提示（那种提示没有对应功能，
     * 等于把课变成永远删不掉）。
     */
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(AuthContext auth, @PathVariable long id) {
        auth.requireAnyRole(WRITERS);
        service.delete(id);
        return ApiResponse.ok(null);
    }

    /**
     * DTO → 领域对象。
     *
     * <p>`credit` 由 `Integer` 转 `BigDecimal`：领域用十进制定点（{@code DECIMAL(4,1)}），
     * 转成 `double` 会在「总学分是否达标」这类比较里引入二进制浮点误差。
     * **`request.code()` 未使用**——领域 `Course` 没有该字段，登记在 P-64；
     * 这里不编一个内存编码，否则重启即变。
     */
    private static Course build(CourseRequest request) {
        CourseStatus status = request.status() == null || request.status().isBlank()
                ? CourseStatus.ACTIVE
                : CourseStatus.of(request.status())
                        .orElseThrow(() -> new BusinessException(ErrorCode.PARAM_INVALID,
                                "未知课程状态：%s", request.status()));
        return new Course(null, request.name(), request.major(),
                request.credit() == null ? null : BigDecimal.valueOf(request.credit()),
                request.hours() == null ? 0 : request.hours(), status);
    }
}
