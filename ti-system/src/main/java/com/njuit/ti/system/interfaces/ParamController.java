package com.njuit.ti.system.interfaces;

import com.njuit.ti.common.enums.RoleCode;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.common.web.ApiResponse;
import com.njuit.ti.common.web.ErrorCode;
import com.njuit.ti.system.domain.port.SysParamReader;
import com.njuit.ti.system.interfaces.dto.ParamVO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 系统参数接口（tasks 4.7.4；SCN-09、AC-46、OI-07/OI-11、plan 6.2）。
 *
 * <p><b>只读本期</b>：`PUT` 要同时解决「谁确认的」「何时生效」「变更留痕」三件事，而
 * `sys_param_history` 已被 DB-CUT-15 裁掉（变更只记 `sys_op_log`），日志写入由 Phase 5 的
 * `@AuditLog` 切面统一接。现在先写一版 `PUT`，等于把留痕做成两套。归属登记在 P-66。
 *
 * <p><b>`isConfirmed=false` 必须原样下发</b>（4.7.4 判据）：AC-46 要求「未确认参数不得作为
 * 验收依据」，把它藏起来或折成默认值，前端就无从区分「采购人拍板了 50」与「建议值 50，还没批」。
 *
 * <p>权限按 spec 4.4「参数配置 / 任务调度 / 备份恢复」行：只给系统管理员 ●。
 */
@RestController
@RequestMapping("/api/v1/system/params")
public class ParamController {

    private static final RoleCode[] ADMINS = {RoleCode.SYS_ADMIN};

    private final SysParamReader reader;

    public ParamController(SysParamReader reader) {
        this.reader = reader;
    }

    /**
     * 按参数键批量读取。
     *
     * @param keys 逗号分隔的参数键；**必填**——不给键就读全表，等于给了一个「一次拖走所有口径」的入口
     */
    @GetMapping
    public ApiResponse<List<ParamVO>> list(AuthContext auth,
                                           @RequestParam(value = "keys", required = false) String keys) {
        auth.requireAnyRole(ADMINS);
        List<String> parsed = parseKeys(keys);
        List<ParamVO> rows = new ArrayList<>(parsed.size());
        for (SysParamReader.ParamEntry entry : reader.findByKeys(parsed)) {
            rows.add(ParamVO.of(entry));
        }
        return ApiResponse.ok(rows);
    }

    /** 去空白、去重、保序；空/缺参 `40001`。 */
    private static List<String> parseKeys(String keys) {
        if (keys == null || keys.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "keys 必填（逗号分隔的参数键）");
        }
        Set<String> distinct = new LinkedHashSet<>();
        for (String key : keys.split(",")) {
            String trimmed = key.trim();
            if (!trimmed.isEmpty()) {
                distinct.add(trimmed);
            }
        }
        if (distinct.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "keys 必填（逗号分隔的参数键）");
        }
        return List.copyOf(distinct);
    }
}
