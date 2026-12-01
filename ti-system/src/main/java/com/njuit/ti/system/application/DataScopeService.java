package com.njuit.ti.system.application;

import com.njuit.ti.common.security.AuthContext;
import com.njuit.ti.system.domain.DataScopeResolver;
import com.njuit.ti.system.domain.DataScopeResolver.DataScopeConstraint;
import com.njuit.ti.system.domain.DataScopeResolver.QueryShape;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 数据范围应用服务（tasks 3.9.10；SCN-09、REQ-33、AC-13、BI-08、plan 7.3）。
 *
 * <p>2.4.19/2.4.20 的 {@link DataScopeResolver} 只回答「约束是什么」（internalOnly / hiddenFields），
 * 本类把约束**应用到数据**：明细按 internalOnly 过滤校外行、聚合按 hiddenFields 剔除企业级字段。
 * 约束只从 {@link AuthContext} 取（BI-08），不接受调用方自报角色或范围。
 *
 * <p>数据载体用通用 {@link ScopedRow}（internal 标记 + payload）——业务实体分属 analysis/collection，
 * 放进 system 会撞「业务模块零类引用」门禁；调用方（各业务服务的查询层）把自己的行映射进来即可。
 */
@Service
public final class DataScopeService {

    private final DataScopeResolver resolver = new DataScopeResolver();

    /** 明细过滤：教师只留校内行；无 internalOnly 约束时原样返回（不复制、不改）。 */
    public List<ScopedRow> filterDetails(AuthContext auth, List<ScopedRow> rows) {
        DataScopeConstraint constraint = resolver.resolve(auth, QueryShape.DETAIL);
        if (!constraint.internalOnly()) {
            return rows;
        }
        return rows.stream().filter(ScopedRow::internal).toList();
    }

    /**
     * 聚合脱敏：按 hiddenFields 剔除企业级字段，防御性复制不改入参。
     * 无剔除约束时也返回副本，保证「返回值可安全再加工」这一行为一致。
     */
    public Map<String, Object> sanitizeAggregate(AuthContext auth, Map<String, Object> aggregate) {
        DataScopeConstraint constraint = resolver.resolve(auth, QueryShape.AGGREGATE);
        Map<String, Object> result = new LinkedHashMap<>(aggregate);
        for (String field : constraint.hiddenFields()) {
            result.remove(field);
        }
        return result;
    }

    /** 一行明细：internal 标记决定是否在教师的校内过滤中保留。 */
    public record ScopedRow(boolean internal, Map<String, Object> payload) {
        public ScopedRow {
            if (payload == null) {
                throw new IllegalArgumentException("行数据不能为 null");
            }
        }
    }
}
