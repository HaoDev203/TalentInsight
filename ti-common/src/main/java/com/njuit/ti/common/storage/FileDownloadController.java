package com.njuit.ti.common.storage;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.springframework.beans.factory.ObjectProvider;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 短时令牌下载端点（tasks 5.4.3；AC-30）。
 *
 * <p>磁盘路径不出服务：请求只带令牌，服务端校验签名与 TTL 后由 {@link LocalFileStorage}
 * 在根目录内读字节。<b>无令牌、过期、篡改一律 {@code 40301}</b>，不是 404——
 * 404 会让探测者区分「令牌格式对但文件不存在」与「令牌无效」，等于给了枚举面。
 *
 * <p>由 {@code TiCommonAutoConfiguration} 的 Servlet 段注册，六个业务服务共用一份实现。
 */
@RestController
public class FileDownloadController {

    private final DownloadTokenService tokens;
    private final ObjectProvider<FileStorage> storages;

    /** 生产构造：由自动配置传入惰性 provider（无文件存储的服务也能安全装配端点）。 */
    public FileDownloadController(DownloadTokenService tokens, ObjectProvider<FileStorage> storages) {
        this.tokens = tokens;
        this.storages = storages;
    }

    /** 单存储构造（测试与独立部署用），等价于 provider 恒定返回该实例。 */
    public FileDownloadController(DownloadTokenService tokens, FileStorage storage) {
        this.tokens = tokens;
        this.storages = new SingleFileStorageProvider(storage);
    }

    private FileStorage storage() {
        FileStorage storage = storages.getIfAvailable();
        if (storage == null) {
            // 未装配文件存储的服务：显式 40301，而不是 NPE 变成 50000
            throw new BusinessException(ErrorCode.NO_PERMISSION, "当前服务未启用文件下载");
        }
        return storage;
    }

    /** 只实现需要的方法，其余沿用 ObjectProvider 的默认行为。 */
    private record SingleFileStorageProvider(FileStorage storage)
            implements ObjectProvider<FileStorage> {
        @Override
        public FileStorage getObject(Object... args) {
            return storage;
        }

        @Override
        public FileStorage getIfAvailable() {
            return storage;
        }

        @Override
        public FileStorage getIfUnique() {
            return storage;
        }

        @Override
        public FileStorage getObject() {
            return storage;
        }
    }

    /** 无令牌访问：显式 40301，而不是让 Spring MVC 回 404。 */
    @GetMapping({"/api/v1/files", "/api/v1/files/"})
    public ResponseEntity<Void> missingToken() {
        throw new BusinessException(ErrorCode.NO_PERMISSION, "缺少下载令牌");
    }

    @GetMapping("/api/v1/files/{token}")
    public ResponseEntity<ByteArrayResource> download(@PathVariable String token,
                                                      HttpServletRequest request) {
        String storagePath = tokens.verify(token);
        byte[] content = storage().read(storagePath);
        String name = storagePath.substring(storagePath.lastIndexOf('/') + 1);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(content.length)
                .body(new ByteArrayResource(content));
    }
}
