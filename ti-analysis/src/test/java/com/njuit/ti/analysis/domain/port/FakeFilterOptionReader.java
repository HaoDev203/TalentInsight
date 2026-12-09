package com.njuit.ti.analysis.domain.port;

import java.util.ArrayList;
import java.util.List;

/**
 * 筛选选项取数的测试替身（tasks 4.4.20/4.4.21）。
 *
 * <p><b>为什么要数企业查询次数</b>：教师不应该「查完再丢」企业列表，而应该压根不查
 * （BI-08：按企业筛即定位到校外企业，属明细）。只看响应里 `enterprises` 为空，
 * 无法区分「没查」与「查了被过滤掉」——前者是权限设计，后者只是事后遮掩，
 * 换一个忘了过滤的出口就会漏。调用计数让这条判据可验证。
 *
 * <p>数据是固定的三条最小集合，只用于断言「接口把三组原样透传、id 变字符串」；
 * <b>不</b>用它证明「只含外部技能标签」——那条过滤在 SQL 里，替身返回什么就断言什么
 * 等于自证，真正的验证是 4.4.21 的真机 SQL 对拍。
 */
public class FakeFilterOptionReader implements FilterOptionReader {

    private List<Option> positions = List.of(
            new Option("1", "Java 开发工程师", "软件研发"),
            new Option("2", "数据分析师", "数据与 AI"));

    private List<Option> tags = List.of(
            new Option("301", "Spring Boot", "工具"),
            new Option("302", "容器化部署", "技能"));

    private List<Enterprise> enterprises = List.of(
            new Enterprise("11", "示例科技（南京）有限公司"),
            new Enterprise("12", "示例数据（上海）有限公司"));

    private int enterpriseCalls;

    @Override
    public List<Option> enabledPositions() {
        return positions;
    }

    @Override
    public List<Option> externalTags() {
        return tags;
    }

    @Override
    public List<Enterprise> enabledEnterprises() {
        enterpriseCalls++;
        return enterprises;
    }

    public int enterpriseCalls() {
        return enterpriseCalls;
    }

    public void setPositions(List<Option> positions) {
        this.positions = new ArrayList<>(positions);
    }

    public void setTags(List<Option> tags) {
        this.tags = new ArrayList<>(tags);
    }

    public void setEnterprises(List<Enterprise> enterprises) {
        this.enterprises = new ArrayList<>(enterprises);
    }

    public void reset() {
        enterpriseCalls = 0;
    }
}
