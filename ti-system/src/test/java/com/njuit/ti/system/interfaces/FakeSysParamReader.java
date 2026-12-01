package com.njuit.ti.system.interfaces;

import com.njuit.ti.system.domain.port.SysParamReader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@link SysParamReader} 的测试替身：按参数键查预置行，未预置的键不出现（与真实「查不到」一致）。 */
public final class FakeSysParamReader implements SysParamReader {

    private final Map<String, ParamEntry> rows = new LinkedHashMap<>();

    /** @param value 未确认时传 {@code null}（`sys_param.param_value` 的 NULL 语义） */
    public FakeSysParamReader put(String key, String value, boolean confirmed) {
        rows.put(key, new ParamEntry(key, value, confirmed));
        return this;
    }

    @Override
    public List<ParamEntry> findByKeys(List<String> keys) {
        List<ParamEntry> found = new ArrayList<>();
        for (String key : keys) {
            ParamEntry entry = rows.get(key);
            if (entry != null) {
                found.add(entry);
            }
        }
        return found;
    }

    public FakeSysParamReader clear() {
        rows.clear();
        return this;
    }
}
