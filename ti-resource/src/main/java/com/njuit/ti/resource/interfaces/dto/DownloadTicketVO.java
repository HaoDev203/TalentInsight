package com.njuit.ti.resource.interfaces.dto;

import com.njuit.ti.common.storage.FileStorage;

/**
 * 下载凭据视图（`GET /project-cases/{id}/download`；tasks 4.5.4、plan 6.2、5.4.3）。
 *
 * <p><b>只给令牌与临时地址，不给 `storagePath`。</b>4.5.4 判据原文「下载经短时令牌，
 * 响应不含磁盘绝对路径」：令牌由 {@link FileStorage} 签发、有 TTL，过期后由下载端点返回 40301；
 * 而路径一旦外泄，绕开令牌就能直取文件。
 *
 * @param expiresAtEpochSecond 令牌到期时刻（epoch 秒），前端据此提示「链接已过期」
 */
public record DownloadTicketVO(String token, String location, long expiresAtEpochSecond) {

    public static DownloadTicketVO of(FileStorage.DownloadTicket ticket) {
        return new DownloadTicketVO(ticket.token(), ticket.location(), ticket.expiresAtEpochSecond());
    }
}
