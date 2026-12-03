package com.njuit.ti.common.storage;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * {@link FileStorage} 的本地磁盘实现（tasks 5.4.2；AC-30、plan 9.7）。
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
 * <p><b>四道边界（5.4.1 判据）</b>：
 * <ol>
 *   <li>类型白名单：只收导入/报告/案例实际会用的扩展名，挡住 {@code .jsp}、{@code .sh} 一类；</li>
 *   <li>大小上限：单次上传不得超过 {@link #MAX_SIZE_BYTES}，避免把卷写满；</li>
 *   <li>路径穿越：所有读/删都先经 {@link #resolve(String)} 归一化并检查仍在根内，
 *       {@code ../} 与绝对路径一律拒；</li>
 *   <li>逻辑删：删除只标记、不 {@code Files.delete}——文件保留可恢复，
 *       也符合运行账号无 DELETE 的整体口径。</li>
 * </ol>
 *
 * <p>这是本地实现，不是唯一实现：部署到对象存储时替换本类即可，端口不变。
 */
public class LocalFileStorage implements FileStorage {

    /** 单次上传上限 20 MiB：招聘模板与项目案例都远小于此，足以挡住误传的大文件。 */
    public static final long MAX_SIZE_BYTES = 20L * 1024 * 1024;

    /** 类型白名单（判据：白名单外被拒）。 */
    public static final Set<String> ALLOWED_EXTENSIONS = Set.of(
            "xlsx", "xls", "csv", "docx", "pdf", "zip", "png", "jpg", "jpeg", "txt");

    /** 逻辑删标记后缀：文件仍在磁盘上，去掉后缀即可恢复。 */
    public static final String DELETED_SUFFIX = ".deleted";

    private final Path root;
    private final DownloadTokenService tokens;

    public LocalFileStorage(Path root) {
        this(root, new DownloadTokenService());
    }

    public LocalFileStorage(Path root, DownloadTokenService tokens) {
        this.root = root.toAbsolutePath().normalize();
        this.tokens = tokens;
    }

    @Override
    public String store(String fileName, byte[] content) {
        if (content == null) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "上传内容不能为空");
        }
        if (content.length > MAX_SIZE_BYTES) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "上传文件超过大小上限 %d 字节", MAX_SIZE_BYTES);
        }
        if (fileName == null || fileName.isBlank()) {
            // 不兜底成 upload.bin：那个名字会被下面的类型白名单当场拒掉，
            // 等于「看起来有默认值、其实永远走不通」，不如显式失败
            throw new BusinessException(ErrorCode.PARAM_INVALID, "原始文件名不能为空");
        }
        String safe = sanitize(fileName);
        String ext = extensionOf(safe);
        if (!ALLOWED_EXTENSIONS.contains(ext)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID,
                    "不允许的文件类型：%s（允许 %s）", ext.isEmpty() ? "(无扩展名)" : ext,
                    ALLOWED_EXTENSIONS);
        }
        String relative = LocalDate.now() + "/" + UUID.randomUUID() + "-" + safe;
        Path target = resolve(relative);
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

    /** 读取相对路径下的字节（供 {@link FileDownloadController} 用）。 */
    @Override
    public byte[] read(String storagePath) {
        Path target = resolve(storagePath);
        if (!Files.isRegularFile(target)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "文件不存在或已被删除");
        }
        try {
            return Files.readAllBytes(target);
        } catch (IOException e) {
            throw new UncheckedIOException("读取文件失败：" + storagePath, e);
        }
    }

    /**
     * 逻辑删：改名为 {@code .deleted}，字节保留可恢复。
     * 未标记为已删的文件才算一次有效删除；重复删除返回 {@code false}。
     */
    public boolean deleteLogically(String storagePath) {
        Path target = resolve(storagePath);
        if (!Files.isRegularFile(target)) {
            return false;
        }
        Path deleted = target.resolveSibling(target.getFileName() + DELETED_SUFFIX);
        try {
            Files.move(target, deleted);
            return true;
        } catch (IOException e) {
            throw new UncheckedIOException("逻辑删除失败：" + storagePath, e);
        }
    }

    @Override
    public DownloadTicket issueDownloadTicket(String storagePath, Duration ttl) {
        // 先证明路径合法（不穿越、不指向根目录外），再签发，避免给一个越界路径发凭据
        resolve(storagePath);
        return tokens.issue(storagePath, ttl);
    }

    /**
     * 相对路径 → 根内绝对路径。<b>所有读写入口都必须过这里</b>：
     * 只靠文件名 sanitize 挡不住从数据库里读回来的 {@code storagePath} 被改成 {@code ../../etc/passwd}。
     */
    public Path resolve(String storagePath) {
        if (storagePath == null || storagePath.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "存储路径不能为空");
        }
        Path candidate = root.resolve(storagePath).normalize();
        if (!candidate.startsWith(root) || candidate.equals(root)) {
            throw new BusinessException(ErrorCode.PARAM_INVALID, "存储路径越界：%s", storagePath);
        }
        return candidate;
    }

    /** 只留安全字符：文件名会拼进路径，含 {@code ../} 或分隔符即可穿越目录。 */
    private static String sanitize(String fileName) {
        String name = fileName.replaceAll(".*[/\\\\]", "");
        String safe = name.replaceAll("[^\\p{L}\\p{N}._-]", "_");
        return safe.isEmpty() ? "upload.xlsx" : safe;
    }

    private static String extensionOf(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
