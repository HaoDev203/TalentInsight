package com.njuit.ti.collection.application;

import com.njuit.ti.collection.domain.FieldMapping;
import com.njuit.ti.collection.domain.ImportTask;
import com.njuit.ti.collection.domain.repository.ImportTaskRepository;
import com.njuit.ti.common.enums.ImportTaskState;
import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * 模板列映射的编排服务（tasks 3.1.4；SCN-01、REQ-01、AC-01、plan 5.1 导入六步·第 1 步）。
 *
 * <p><b>别名表是构造入参。</b>同一系统列在不同客户模板里叫「职位名称 / 岗位名称 / 招聘职位」，
 * 把它写成类内常量，业务人员在向导里改映射就得改代码重发版。这里由装配层
 * （`application.yml` 或模板常量类）注入，本类只负责匹配。
 *
 * <p><b>映射不落库。</b>`imp_field_map` 已由 db-design DB-CUT-02 裁撤，原文写明
 * 「字段对应关系属实现细节，映射规则写在解析器的列定义常量里」。所以
 * {@link #confirm} 只把映射用于本次流程并推进状态，不新增存储。跨请求保留人工映射
 * 需要载体（缺口 P-40），在补载体前不能假装它持久化过。
 *
 * <p><b>人工映射不可绕过必填闸门。</b>必填校验以**服务端配置**（{@code requiredFields}）
 * 为准，不看入参 {@link FieldMapping} 自带的必填集合——否则调用方传一个空集合就绕过了
 * 「必填未映射不得进入校验」（plan 5.1 第 1 步的闸门）。
 *
 * <p><b>确认动作同时是「启动闸门」</b>（plan 6.2、缺口 P-93）：只有第一个把任务从「待校验」
 * 推进出去的请求会启动解析，后面的重复提交拿到 40901。判据是库里的状态而不是内存里的——
 * 见 {@code ImportTaskRepository#saveIfState}。
 *
 * <p>对应 tasks 3.1.4。
 */
@Service
public final class FieldMappingService {

    private final ImportTaskRepository taskRepository;
    private final Map<String, List<String>> headerAliases;
    private final Set<String> requiredFields;

    /**
     * @param headerAliases  系统列 → 该列在各类模板里的表头写法（建议把标准表头也放进去，
     *                       这样「标准表头」与「别名」走同一条匹配路径，不必写两套）
     * @param requiredFields 模板要求的必填系统列
     */
    public FieldMappingService(ImportTaskRepository taskRepository,
                               Map<String, List<String>> headerAliases,
                               Set<String> requiredFields) {
        this.taskRepository = requireArg(taskRepository, "导入任务仓储不能为空");
        this.requiredFields = Set.copyOf(requireArg(requiredFields, "必填列集合不能为空（无必填请传空集合）"));

        Map<String, List<String>> aliases = new LinkedHashMap<>();
        requireArg(headerAliases, "别名表不能为空").forEach((systemField, names) -> {
            if (systemField == null || systemField.isBlank() || names == null || names.isEmpty()) {
                throw new IllegalArgumentException("别名表条目不完整：" + systemField);
            }
            aliases.put(systemField.trim(), List.copyOf(names));
        });
        this.headerAliases = Map.copyOf(aliases);
    }

    /**
     * 按表头自动识别映射，返回已识别部分与无法识别的表头。
     *
     * <p>同一系统列的多个别名同时出现时**只取首个命中**：表头里同时有「职位名称」和「岗位名称」
     * 时若报冲突，用户只能删列重传；而多出来的那一列本来就是冗余展示列，取首个即符合直觉。
     *
     * <p>无法识别的表头**不抛异常**：模板常带「薪资范围」「福利」等本系统不采集的列，
     * 它们只是被忽略，不该阻断导入。
     */
    public MappingResult autoMap(Collection<String> templateHeaders) {
        if (templateHeaders == null || templateHeaders.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "模板表头不能为空");
        }
        List<String> headers = new ArrayList<>();
        for (String header : templateHeaders) {
            String trimmed = header == null ? "" : header.trim();
            if (!trimmed.isEmpty()) {
                headers.add(trimmed);
            }
        }
        if (headers.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "模板表头全是空白，无法识别");
        }

        Map<String, String> matched = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> aliasEntry : headerAliases.entrySet()) {
            String systemField = aliasEntry.getKey();
            for (String header : headers) {
                if (matches(systemField, aliasEntry.getValue(), header)) {
                    matched.put(systemField, header);
                    break;
                }
            }
        }

        Set<String> claimed = new LinkedHashSet<>(matched.values());
        List<String> unrecognized = headers.stream().filter(h -> !claimed.contains(h)).toList();

        FieldMapping mapping = new FieldMapping(requiredFields);
        for (Map.Entry<String, String> entry : matched.entrySet()) {
            mapping = mapping.withMapping(entry.getKey(), entry.getValue());
        }
        return new MappingResult(mapping, unrecognized);
    }

    /**
     * 确认映射并推进任务到「校验中」。
     *
     * <p>只收 {@code taskId} 与映射——文件已在任务上（{@code storage_path}），
     * 所以「改映射后重跑」不需要重新上传，也不会生成新任务。
     *
     * @throws BusinessException 40401 任务不存在；40001 映射含未知系统列、必填列缺失、或映射为空；
     *                           40901 任务已被别的请求推进过（重复提交）
     */
    public ImportTask confirm(long taskId, FieldMapping mapping) {
        if (mapping == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "请提交字段映射");
        }
        ImportTask task = taskRepository.findById(taskId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "导入任务不存在"));

        Set<String> unknown = new LinkedHashSet<>(mapping.asView().keySet());
        unknown.removeAll(headerAliases.keySet());
        if (!unknown.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "映射到未知系统列：%s", unknown);
        }

        Set<String> missing = new LinkedHashSet<>(requiredFields);
        missing.removeAll(mapping.asView().keySet());
        if (!missing.isEmpty()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "必填列未映射，不能进入校验：%s", missing);
        }

        // 推进成新实例、不改读到的那个：条件回写要判「库里仍是待校验」，
        // 先改自己就等于把判据改掉了（见 ImportTask#advancedTo）。
        ImportTask advanced = task.advancedTo(ImportTaskState.VALIDATING);
        // 条件回写即「启动闸门」：只有第一个请求能把任务从「待校验」推进出去，
        // 后续的重复提交拿到 40901 —— 它们原本会让同一条管道跑第二遍，
        // 而第二遍要么写重复的逐行结果（撞 uk_row），要么把正在入库的任务打成「失败」
        // （2026-12-06 真机复现，缺口 P-93）。
        if (!taskRepository.saveIfState(advanced, ImportTaskState.PENDING_VALIDATION)) {
            throw new BusinessException(ErrorCode.STATE_CONFLICT,
                    "该导入任务已开始解析，请勿重复提交映射；请返回列表查看导入进度");
        }
        return advanced;
    }

    private static boolean matches(String systemField, List<String> aliases, String header) {
        if (systemField.equals(header)) {
            return true;
        }
        for (String alias : aliases) {
            if (alias != null && alias.trim().equals(header)) {
                return true;
            }
        }
        return false;
    }

    private static <T> T requireArg(T value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    /**
     * 自动识别结果。
     *
     * @param unrecognized 模板里有、但本系统不采集的列；调用方可在向导里展示「这些列将被忽略」
     */
    public record MappingResult(FieldMapping mapping, List<String> unrecognized) {
    }
}
