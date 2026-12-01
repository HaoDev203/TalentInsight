package com.njuit.ti.analysis.domain.port;

import com.njuit.ti.analysis.application.ExtractWriteBackService;
import com.njuit.ti.analysis.domain.extract.ExtractStateChange;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@link SkillExtractStateWriter} 的测试替身：记录每批报文，可按批次序号注入 5xx。 */
public final class FakeSkillExtractStateWriter implements SkillExtractStateWriter {

    private final List<List<ExtractStateChange>> batches = new ArrayList<>();
    private final Map<Integer, Integer> failuresPerBatch = new LinkedHashMap<>();

    /** @param batchIndex 从 1 起；count = 该批前 count 次调用抛 5xx */
    public FakeSkillExtractStateWriter failBatch(int batchIndex, int count) {
        failuresPerBatch.put(batchIndex, count);
        return this;
    }

    @Override
    public void writeBatch(List<ExtractStateChange> changes) {
        // 按报文首条的 postId 段识别「逻辑批」，而不是按调用序号——重试会让调用序号与批号错位。
        int index = (int) ((changes.get(0).postId() - 1) / ExtractWriteBackService.BATCH_SIZE) + 1;
        batches.add(List.copyOf(changes));
        int remaining = failuresPerBatch.getOrDefault(index, 0);
        if (remaining > 0) {
            failuresPerBatch.put(index, remaining - 1);
            throw new IllegalStateException("模拟 5xx，批 " + index);
        }
    }

    public List<List<ExtractStateChange>> batches() {
        return List.copyOf(batches);
    }

    public int callCount() {
        return batches.size();
    }

    public List<ExtractStateChange> batch(int oneBasedIndex) {
        return batches.get(oneBasedIndex - 1);
    }
}
