package com.njuit.ti.governance.interfaces.dto;

/**
 * 标准岗位下拉项（`GET /governance/std-positions`；tasks 4.3.7）。
 *
 * <p><b>只下发三个字段，且都是展示用的。</b>归一是「把职位挂到某个岗位 id 上」，
 * 前端需要的是「id + 给人看的名字 + 分组」，其余字段（`is_ai_related`、`created_source`）
 * 与这个动作无关；多下发一个字段就等于给前端多一个可以传回服务端的东西，
 * 而确认端点的入参只接受 `stdPositionId`。
 *
 * <p><b>`category` 用中文码值而非枚举名</b>：它与 `std_position.category` 的存储值同源
 * （软件研发 / 数据与 AI / 测试运维），前端直接拿来做 `optgroup` 的 label，
 * 不必再维护一份「SOFTWARE → 软件研发」的映射——那份映射一旦漂移，
 * 下拉分组就会显示成英文或空白。
 *
 * @param id       标准岗位 id（确认归一时回传的就是它）
 * @param name     岗位名称（跨企业归一后的规范名，如「Java 开发工程师」）
 * @param category 产业分类中文码值，用作下拉分组标题
 */
public record StandardPositionVO(Long id, String name, String category) {
}
