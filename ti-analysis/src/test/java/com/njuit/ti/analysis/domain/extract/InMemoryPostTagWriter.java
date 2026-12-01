package com.njuit.ti.analysis.domain.extract;

import com.njuit.ti.analysis.domain.port.PostTagWriter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@link PostTagWriter} 的内存替身：按帖覆盖写，并返回总行数以验幂等。 */
public final class InMemoryPostTagWriter implements PostTagWriter {

    private final Map<Long, List<RawTag>> byPost = new LinkedHashMap<>();
    private final List<Long> writes = new ArrayList<>();

    @Override
    public void replaceTags(long postId, List<RawTag> tags) {
        writes.add(postId);
        byPost.put(postId, List.copyOf(tags));
    }

    public List<RawTag> tagsOf(long postId) {
        return byPost.getOrDefault(postId, List.of());
    }

    public int writeCount() {
        return writes.size();
    }

    public int totalRows() {
        return byPost.values().stream().mapToInt(List::size).sum();
    }
}
