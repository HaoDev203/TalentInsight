package com.njuit.ti.common.storage;

import java.time.Duration;

/**
 * 文件存储端口（tasks 5.4.2；Phase 3 为 3.6.6 下载鉴权提前落契约）。
 *
 * <p>只定义「签发短时下载凭据」：**磁盘路径不直接出服务**，调用方拿到的只有令牌与临时地址。
 * 具体实现（LocalFileStorage、路径穿越防护、大小/类型白名单）仍归 5.4.1~5.4.3。
 */
public interface FileStorage {

    /**
     * 落盘一份上传内容，返回**相对存储路径**（写进 {@code imp_task.storage_path} 等列）。
     *
     * <p><b>为什么必须在受理时落盘</b>：导入是异步的（plan 5.1「上传即返回 taskId」），
     * 请求返回后 Servlet 的上传流已被容器关闭；等解析阶段再去读，只能读到空或直接抛
     * {@code IllegalStateException}。故「先存字节、后建任务」是异步受理的前提，
     * 而不是实现细节。
     *
     * <p><b>返回相对路径，不返回绝对路径</b>：绝对路径一旦落库，换机器、换挂载点就全失效，
     * 且会把部署目录结构泄露给任何能读这条记录的人（4.5.4 判据「响应不含磁盘绝对路径」）。
     *
     * <p>具体实现（本地卷、路径穿越防护、大小与类型白名单）在 5.4.1~5.4.3 落地；
     * 本方法为 tasks 4.2.1 提前落下的契约。
     *
     * @param fileName 原始文件名，仅用于生成可读的存储键，**不**作为安全边界
     * @param content  文件字节
     * @return 相对存储路径，非空
     */
    String store(String fileName, byte[] content);

    /** @param ttl 必须为正；令牌过期后由 5.4.3 的下载端点返回 40301 */
    DownloadTicket issueDownloadTicket(String storagePath, Duration ttl);

    record DownloadTicket(String token, String location, long expiresAtEpochSecond) {
        public DownloadTicket {
            if (token == null || token.isBlank()) {
                throw new IllegalArgumentException("下载令牌不能为空");
            }
        }
    }
}
