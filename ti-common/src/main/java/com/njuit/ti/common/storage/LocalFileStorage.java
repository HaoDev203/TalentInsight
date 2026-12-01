package com.njuit.ti.common.storage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.UUID;

/**
 * {@link FileStorage} 的本地磁盘实现（tasks 5.4）。
 *
 * <p>按日期分目录：单目录堆几万个文件时，{@code ls} 与备份都会变慢，而按天分桶天然把
 * 目录宽度压到一个可维护的量级。
 *
 * <p><b>返回相对路径不返回绝对路径</b>：绝对路径一落库，换机器、换挂载点就全部失效，
 * 还会把部署目录结构暴露给任何能读这条记录的人（4.5.4 判据）。
 *
 * <p><b>文件名加 UUID 前缀</b>：同名文件（尤其「模板.xlsx」）在同一个日期桶里必然重名，
 * 后一次上传会覆盖前一次的字节，而任务记录仍指向旧路径——表现为「下载到的内容不是自己传的」。
 *
 * <p>这是本地实现，不是唯一实现：部署到对象存储时替换本类即可，端口不变。
 */
public class LocalFileStorage implements FileStorage {

    private final Path root;

    public LocalFileStorage(Path root) {
        this.root = root;
    }

    @Override
    public String store(String fileName, byte[] content) {
        String relative = LocalDate.now() + "/" + UUID.randomUUID() + "-" + sanitize(fileName);
        Path target = root.resolve(relative);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
        } catch (IOException e) {
            // 不回落到内存或吞掉异常：受理阶段落盘失败必须让上传整体失败，
            // 否则任务会带着一个指向不存在文件的 storage_path 进入异步解析
            throw new UncheckedIOException("上传落盘失败：" + relative, e);
        }
        return relative;
    }

    @Override
    public DownloadTicket issueDownloadTicket(String storagePath, Duration ttl) {
        String token = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(storagePath.getBytes(StandardCharsets.UTF_8));
        return new DownloadTicket(token, "/api/v1/files/" + token,
                Instant.now().plus(ttl).getEpochSecond());
    }

    /** 只留安全字符：文件名会拼进路径，含 {@code ../} 或分隔符即可穿越目录。 */
    private static String sanitize(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return "upload.bin";
        }
        String name = fileName.replaceAll(".*[/\\\\]", "");
        String safe = name.replaceAll("[^\\p{L}\\p{N}._-]", "_");
        return safe.isEmpty() ? "upload.bin" : safe;
    }
}
