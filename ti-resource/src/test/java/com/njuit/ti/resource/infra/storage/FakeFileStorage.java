package com.njuit.ti.resource.infra.storage;

import com.njuit.ti.common.storage.FileStorage;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** {@link FileStorage} 的测试替身：记录签发路径与 TTL，返回不含磁盘路径的临时地址。 */
public final class FakeFileStorage implements FileStorage {

    private final List<String> paths = new ArrayList<>();
    private final List<Duration> ttls = new ArrayList<>();
    private final List<String> stored = new ArrayList<>();

    /**
     * 记录上传的文件名并返回一个确定的相对路径。
     *
     * <p><b>替身不模拟白名单与大小上限</b>：那是 {@code LocalFileStorage} 的职责，替身再判一遍
     * 只会让「白名单生效」变成自测自重言。本方法只保证「调到了、路径进入了聚合」。
     */
    @Override
    public String store(String fileName, byte[] content) {
        stored.add(fileName);
        return "test-uploads/" + fileName;
    }

    @Override
    public DownloadTicket issueDownloadTicket(String storagePath, Duration ttl) {
        paths.add(storagePath);
        ttls.add(ttl);
        return new DownloadTicket("ticket-" + paths.size(), "/files/download?token=ticket-" + paths.size(),
                System.currentTimeMillis() / 1000 + ttl.toSeconds());
    }

    public List<String> paths() {
        return List.copyOf(paths);
    }

    public List<Duration> ttls() {
        return List.copyOf(ttls);
    }

    /** 被上传过的原始文件名，按调用顺序。 */
    public List<String> storedFiles() {
        return List.copyOf(stored);
    }
}
