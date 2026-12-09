package com.njuit.ti.collection.infra.storage;

import com.njuit.ti.common.storage.FileStorage;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@link FileStorage} 的内存替身（tasks 4.2.1 的测试前置）。
 *
 * <p>只做两件事：**记下上传内容**（断言「文件在受理时已落盘，不是等解析时才读请求流」）
 * 与**签发可复算的令牌**（不含磁盘路径，与 5.4.2 的契约同形）。
 */
public final class InMemoryFileStorage implements FileStorage {

    private final Map<String, byte[]> stored = new LinkedHashMap<>();

    @Override
    public String store(String fileName, byte[] content) {
        String path = "import/" + stored.size() + "/" + fileName;
        stored.put(path, content == null ? new byte[0] : content.clone());
        return path;
    }

    @Override
    public DownloadTicket issueDownloadTicket(String storagePath, Duration ttl) {
        if (storagePath == null || storagePath.isBlank()) {
            throw new IllegalArgumentException("存储路径不能为空");
        }
        return new DownloadTicket("ticket-" + storagePath, "/files/" + storagePath,
                System.currentTimeMillis() / 1000 + ttl.toSeconds());
    }

    /**
     * 读回落盘内容（5.4.3 下载端点与 T-05 表头读取都要它）。
     *
     * <p>不实现会走接口的 {@code default}——那里<b>故意抛异常</b>而不是返回空数组。
     * 于是「字段映射建议」在测试里只能得到 40001，看不到真正的建议，
     * 端点等于没有被测过（假绿）。未知路径同样显式失败，不伪造空文件。
     */
    @Override
    public byte[] read(String storagePath) {
        byte[] content = stored.get(storagePath);
        if (content == null) {
            throw new IllegalArgumentException("存储路径不存在：" + storagePath);
        }
        return content.clone();
    }

    /** 断言用：已落盘的文件数。 */
    public int size() {
        return stored.size();
    }

    /** 清空（tasks 4.2.1 的用例隔离用，理由同 {@code InMemoryImportTaskRepository#clear}）。 */
    public void clear() {
        stored.clear();
    }

    public byte[] contentOf(String path) {
        return stored.get(path);
    }
}
