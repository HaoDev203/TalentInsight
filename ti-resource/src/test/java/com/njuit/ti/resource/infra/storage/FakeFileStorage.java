package com.njuit.ti.resource.infra.storage;

import com.njuit.ti.common.storage.FileStorage;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** {@link FileStorage} 的测试替身：记录签发路径与 TTL，返回不含磁盘路径的临时地址。 */
public final class FakeFileStorage implements FileStorage {

    private final List<String> paths = new ArrayList<>();
    private final List<Duration> ttls = new ArrayList<>();

    /** 本模块的用例只测下载侧；上传侧由采集域 4.2.1 使用，这里给一个显式失败。 */
    @Override
    public String store(String fileName, byte[] content) {
        throw new UnsupportedOperationException("ti-resource 的用例不覆盖上传路径（tasks 4.5.x 仅下载）");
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
}
