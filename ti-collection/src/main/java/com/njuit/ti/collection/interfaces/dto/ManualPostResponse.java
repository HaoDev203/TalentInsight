package com.njuit.ti.collection.interfaces.dto;

/**
 * 手工补录的响应（`POST /posts`；plan 6.2 的 `{postId, snapshotVersion}`；tasks 4.2.4）。
 *
 * @param postId          入库后的发布帖 id
 * @param snapshotVersion 快照版本，新建恒为 1；重复采集才递增（BI-02）
 */
public record ManualPostResponse(long postId, int snapshotVersion) {
}
