package com.njuit.ti.collection.domain;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 模板列映射（plan 5.1 导入六步·第 1 步：字段映射；REQ-01）。
 *
 * <p><b>双向一对一</b>：解析要按模板表头找到系统列，预览要按系统列回显表头。两个系统列映射到同一
 * 表头时，反向查找有歧义、预览会静默取其中一个——所以两个方向都拒重复，而不是只拒一个。
 *
 * <p><b>别名是数据，不是常量。</b>同一系统列在不同客户模板里叫「岗位名称 / 职位名称 / 招聘职位」，
 * 表头由 {@link #withMapping} 传入；若把别名写成类里的 {@code switch}，业务人员在向导里改映射
 * （plan 5.1 明确允许人工校正）就得改代码重发版。
 *
 * <p><b>不可变</b>：{@code withMapping} 返回新实例。映射表在向导里被反复试探（试完这个别名试那个），
 * 若原地改，回退一步就没有旧值可比，「上一步」会丢掉已配好的列。
 *
 * <p>对应 tasks 2.3.4。
 */
public final class FieldMapping {

    private final Map<String, String> bySystem;
    private final Map<String, String> byHeader;
    private final Set<String> requiredSystemFields;

    /**
     * @param requiredSystemFields 模板要求的必填系统列；为空表示无必填项，随时可进入校验
     */
    public FieldMapping(Set<String> requiredSystemFields) {
        this(Map.of(), requiredSystemFields);
    }

    private FieldMapping(Map<String, String> bySystem, Set<String> requiredSystemFields) {
        Objects.requireNonNull(requiredSystemFields, "必填列集合不能为 null（无必填请传空集合）");
        Set<String> required = new LinkedHashSet<>();
        for (String field : requiredSystemFields) {
            required.add(requireText(field, "必填列名不能为空白"));
        }

        Map<String, String> forward = new LinkedHashMap<>(bySystem);
        Map<String, String> backward = new LinkedHashMap<>();
        forward.forEach((system, header) -> backward.put(header, system));

        this.bySystem = Collections.unmodifiableMap(forward);
        this.byHeader = Collections.unmodifiableMap(backward);
        this.requiredSystemFields = Collections.unmodifiableSet(required);
    }

    /**
     * 追加一条「系统列 ← 模板表头」映射，返回新实例。
     *
     * @throws IllegalArgumentException 系统列或表头为空白；该列已映射过；该表头已指向别的列
     */
    public FieldMapping withMapping(String systemField, String templateHeader) {
        String system = requireText(systemField, "系统列名不能为空白");
        String header = requireText(templateHeader, "模板表头不能为空白");

        if (bySystem.containsKey(system)) {
            throw new IllegalArgumentException(
                    "系统列已映射到「" + bySystem.get(system) + "」，不可重复映射（" + system + "）");
        }
        if (byHeader.containsKey(header)) {
            throw new IllegalArgumentException(
                    "表头「" + header + "」已指向系统列 " + byHeader.get(header) + "，不可一表头对两列");
        }

        Map<String, String> next = new LinkedHashMap<>(bySystem);
        next.put(system, header);
        return new FieldMapping(next, requiredSystemFields);
    }

    /** 按系统列取模板表头；未映射抛异常（返回 null 会让调用方把「没配」当成「配了空表头」）。 */
    public String headerOf(String systemField) {
        String header = bySystem.get(requireText(systemField, "系统列名不能为空白"));
        if (header == null) {
            throw new IllegalArgumentException("系统列未映射表头：" + systemField);
        }
        return header;
    }

    /** 按模板表头反查系统列；未映射抛异常。 */
    public String systemFieldOf(String templateHeader) {
        String system = byHeader.get(requireText(templateHeader, "模板表头不能为空白"));
        if (system == null) {
            throw new IllegalArgumentException("表头未映射系统列：" + templateHeader);
        }
        return system;
    }

    /** 必填列是否全部已映射；false 时不得进入校验阶段（plan 5.1 第 1 步的闸门）。 */
    public boolean canProceed() {
        return bySystem.keySet().containsAll(requiredSystemFields);
    }

    /** 尚未映射的必填列，按声明顺序给出，供向导逐条提示。 */
    public Set<String> missingRequired() {
        Set<String> missing = new LinkedHashSet<>(requiredSystemFields);
        missing.removeAll(bySystem.keySet());
        return Collections.unmodifiableSet(missing);
    }

    /** 只读视图（系统列 → 表头），用于持久化或回传前端。 */
    public Map<String, String> asView() {
        return bySystem;
    }

    @Override
    public String toString() {
        return "FieldMapping" + bySystem;
    }

    private static String requireText(String value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException(message);
        }
        return trimmed;
    }
}
