package com.njuit.ti.arch.probe;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * 验证用 Mapper（tasks 1.2.9）。
 *
 * <p>只有 {@link BaseMapper} 的默认方法，一条自定义 SQL 都不写：1.2.9 要证明的是
 * 「框架按全局配置生成了正确的语句」，自己写 SQL 就把要验的东西替换掉了。
 */
public interface StdPositionProbeMapper extends BaseMapper<StdPositionProbe> {
}
