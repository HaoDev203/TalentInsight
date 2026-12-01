package com.njuit.ti.governance.interfaces.dto;

/**
 * 确认归一的结果（`POST /job-titles/{id}/normalize`；plan 6.2 的 `{normalizedAt}`；tasks 4.3.2）。
 *
 * <p>只回一个时间：目标岗位、留痕人、归一方式都已落库，页面确认后要做的是「刷新列表并显示
 * 何时归的」。把整条职位再回传一遍，前端会顺手把它塞进列表缓存，而那行数据的状态
 * （是否仍在待归一队列）已经变了——缓存与队列就开始对不上。
 *
 * @param normalizedAt 归一确认时间，ISO-8601（东八区），由服务端时钟给出而非前端回传
 */
public record NormalizeResponse(String normalizedAt) {
}
