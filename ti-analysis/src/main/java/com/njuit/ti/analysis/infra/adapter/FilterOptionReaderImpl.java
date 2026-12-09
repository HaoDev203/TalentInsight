package com.njuit.ti.analysis.infra.adapter;

import com.njuit.ti.analysis.domain.port.FilterOptionReader;
import com.njuit.ti.analysis.infra.mapper.AnalysisQueryMapper;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 筛选选项取数（tasks 4.4.21；plan v0.67 的 `GET /analysis/filter-options`）。
 *
 * <p>三条查询读的都是 `ti_analysis` 已有 SELECT 的对象：`std_position`、`skill_tag`、
 * `v_enterprise_for_analysis`（后者由 `V16` 建并授权）。<b>不新增任何 GRANT</b>——
 * 给这个只读下拉开表权限，等于顺手把「分析账号只能读视图」的边界挪开一格。
 *
 * <p>`id` 在这里就从 `Long` 转成字符串：前端筛选态是 `string | null`，而 JSON number
 * 会让 `'3' !== 3`，页面看起来选中了、请求却没带上。转换放在最外一层，
 * 领域与接口都只见到一种类型。
 */
@Profile("!test")
@Repository
public class FilterOptionReaderImpl implements FilterOptionReader {

    private final AnalysisQueryMapper mapper;

    public FilterOptionReaderImpl(AnalysisQueryMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public List<Option> enabledPositions() {
        return toOptions(mapper.enabledPositions());
    }

    @Override
    public List<Option> externalTags() {
        return toOptions(mapper.enabledExternalTags());
    }

    @Override
    public List<Enterprise> enabledEnterprises() {
        List<Map<String, Object>> rows = mapper.enabledEnterprises();
        List<Enterprise> list = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            list.add(new Enterprise(text(row.get("id")), text(row.get("name"))));
        }
        return list;
    }

    private static List<Option> toOptions(List<Map<String, Object>> rows) {
        List<Option> list = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            list.add(new Option(text(row.get("id")), text(row.get("name")), text(row.get("category"))));
        }
        return list;
    }

    /**
     * 列值为 null 时返回 null 而不是字符串 "null"：`String.valueOf(null)` 会得到四个字母，
     * 前端会把它们渲染成一个名为「null」的下拉项，而真正的问题（别名写错 / 列缺失）
     * 被这一行优雅地吞掉。
     */
    private static String text(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
