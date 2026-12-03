package com.njuit.ti.common.storage;

import com.njuit.ti.common.exception.BusinessException;
import com.njuit.ti.common.web.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 5.4.1 / 5.4.2 / 5.4.3 精简验证：写入读取逻辑删、路径穿越、大小与类型白名单、令牌 TTL。
 * 用 {@link TempDir}，不碰项目真实数据目录。
 */
@DisplayName("5.4 文件存储与短时下载令牌（AC-30）")
class LocalFileStorageTest {

    @TempDir
    Path root;

    @Test
    @DisplayName("写入 → 读取 → 逻辑删：相对路径、字节一致、文件保留可恢复")
    void storeReadDeleteLogically() throws Exception {
        LocalFileStorage storage = new LocalFileStorage(root);
        byte[] content = "hello,ti".getBytes();
        String relative = storage.store("招聘模板.xlsx", content);

        assertThat(relative).doesNotContain(root.toString()); // 不返回绝对路径
        assertThat(storage.read(relative)).isEqualTo(content);
        assertThat(storage.deleteLogically(relative)).isTrue();

        // 逻辑删后不可读，但字节仍在磁盘上（改后缀保留）
        assertThatThrownBy(() -> storage.read(relative))
                .isInstanceOf(BusinessException.class);
        Path kept = root.resolve(relative + LocalFileStorage.DELETED_SUFFIX);
        assertThat(Files.exists(kept)).isTrue();
        assertThat(Files.readAllBytes(kept)).isEqualTo(content);
        assertThat(storage.deleteLogically(relative)).isFalse(); // 幂等
    }

    @Test
    @DisplayName("路径穿越被拒：../ 与绝对路径都进不了根目录之外")
    void pathTraversalRejected() {
        LocalFileStorage storage = new LocalFileStorage(root);
        assertThatThrownBy(() -> storage.read("../secret.txt"))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.PARAM_INVALID));
        assertThatThrownBy(() -> storage.issueDownloadTicket("../../etc/passwd", Duration.ofMinutes(5)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("大小超限与类型白名单外被拒；合法类型通过")
    void sizeAndTypeWhitelist() {
        LocalFileStorage storage = new LocalFileStorage(root);
        assertThatThrownBy(() -> storage.store("payload.jsp", "x".getBytes()))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不允许的文件类型");
        assertThatThrownBy(() -> storage.store("big.xlsx",
                new byte[(int) LocalFileStorage.MAX_SIZE_BYTES + 1]))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("大小上限");
        assertThat(storage.store("ok.xlsx", "x".getBytes())).isNotBlank();
        assertThat(LocalFileStorage.ALLOWED_EXTENSIONS).contains("xlsx", "pdf", "zip");
    }

    @Test
    @DisplayName("下载令牌：有效可取回路径；过期/无令牌/篡改均 40301")
    void downloadTicketTtlAndRejections() {
        DownloadTokenService tokens = new DownloadTokenService();
        String path = "2026-12-01/u-模板.xlsx";

        assertThat(tokens.verify(tokens.issue(path, Duration.ofMinutes(5)).token()))
                .isEqualTo(path);
        assertThatThrownBy(() -> tokens.issue(path, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class); // TTL 必须为正

        // 固定时钟前移：真正覆盖「过期」分支，不 sleep
        Instant epoch = Instant.parse("2026-12-01T00:00:00Z");
        DownloadTokenService issuing = new DownloadTokenService("k",
                Clock.fixed(epoch, ZoneOffset.UTC));
        String token = issuing.issue(path, Duration.ofSeconds(30)).token();
        DownloadTokenService later = new DownloadTokenService("k",
                Clock.fixed(epoch.plusSeconds(31), ZoneOffset.UTC));
        assertThatThrownBy(() -> later.verify(token))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("过期");
        assertThatThrownBy(() -> tokens.verify(null))
                .isInstanceOf(BusinessException.class)
                .satisfies(e -> assertThat(((BusinessException) e).getErrorCode())
                        .isEqualTo(ErrorCode.NO_PERMISSION));
        assertThatThrownBy(() -> tokens.verify("not-a-token"))
                .isInstanceOf(BusinessException.class);
        String tampered = tokens.issue(path, Duration.ofMinutes(5)).token();
        assertThatThrownBy(() -> tokens.verify(tampered.substring(0, tampered.length() - 2) + "xx"))
                .isInstanceOf(BusinessException.class);
    }
}
