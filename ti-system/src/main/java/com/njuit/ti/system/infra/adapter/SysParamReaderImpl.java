package com.njuit.ti.system.infra.adapter;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.njuit.ti.system.domain.port.SysParamReader;
import com.njuit.ti.system.infra.mapper.SysParamMapper;
import com.njuit.ti.system.infra.po.SysParamPO;
import org.springframework.stereotype.Repository;

import java.util.List;
import org.springframework.context.annotation.Profile;

/**
 * {@link SysParamReader} 的 MySQL 实现（tasks 5.1.6，表 {@code sys_param}）。
 *
 * <p><b>只读</b>：参数的写入需要「谁改的、改成什么」留痕（{@code sys_op_log}）与审批，
 * 属 5.x 的写路径；本适配器刻意不提供写方法，避免界面上出现一条绕过审计的改参通道。
 *
 * <p><b>{@code param_value} 为 NULL 时返回 null，不返回空串</b>：库上「NULL = 未确认」
 * 与「空串 = 确认过但值为空」是两件事，适配器不做归一，否则下游算权重时会拿空串转数字炸掉。
 */
@Profile("!test")
@Repository
public class SysParamReaderImpl implements SysParamReader {

    private final SysParamMapper params;

    public SysParamReaderImpl(SysParamMapper params) {
        this.params = params;
    }

    @Override
    public List<ParamEntry> findByKeys(List<String> keys) {
        if (keys == null || keys.isEmpty()) {
            return List.of();
        }
        return params.selectList(Wrappers.<SysParamPO>query().in("param_key", keys))
                .stream()
                .map(po -> new ParamEntry(po.paramKey, po.paramValue, Integer.valueOf(1).equals(po.isConfirmed)))
                .toList();
    }
}
