package com.njuit.ti.collection.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

/**
 * tasks 2.3.3：系统列 ↔ 模板表头双向映射；同一系统列不可映射两次；未映射的必填列阻止进入校验阶段。
 *
 * <p>「双向」不是修辞：导入向导既要按模板表头找到系统列（解析），也要按系统列回填预览表头
 * （回显）。若允许两个系统列映射到同一表头，反向查找就有歧义，预览会静默取其中一个——
 * 所以两个方向都要求一对一。
 *
 * <p>别名不写死在类里：同一系统列在不同客户的模板里叫「岗位名称 / 职位名称 / 招聘职位」，
 * 映射以数据形式（{@link FieldMapping#withMapping}）传入，plan 5.1 才允许业务人员在向导里改。
 */
@DisplayName("2.3.3 字段映射（plan 5.1 导入六步 · 第 1 步）")
class FieldMappingTest {

    @Test
    @DisplayName("系统列 ↔ 表头双向可查")
    void bidirectionalLookup() {
        FieldMapping mapping = new FieldMapping(Set.of("title"))
                .withMapping("title", "岗位名称");

        assertThat(mapping.headerOf("title")).isEqualTo("岗位名称");
        assertThat(mapping.systemFieldOf("岗位名称")).isEqualTo("title");
    }

    @Test
    @DisplayName("同一系统列不可映射两次；同一表头不可指向两个系统列")
    void mappingIsOneToOne() {
        FieldMapping mapping = new FieldMapping(Set.of("title", "city"))
                .withMapping("title", "岗位名称");

        assertThatThrownBy(() -> mapping.withMapping("title", "职位名称"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapping.withMapping("city", "岗位名称"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("必填列未映射时 canProceed()=false，并列出缺哪些")
    void unmappedRequiredBlocksValidation() {
        FieldMapping empty = new FieldMapping(Set.of("title", "city"));
        assertThat(empty.canProceed()).isFalse();
        assertThat(empty.missingRequired()).containsExactlyInAnyOrder("title", "city");

        FieldMapping partial = empty.withMapping("title", "岗位名称");
        assertThat(partial.canProceed()).isFalse();
        assertThat(partial.missingRequired()).containsExactly("city");

        assertThat(partial.withMapping("city", "城市").canProceed()).isTrue();
    }

    @Test
    @DisplayName("表头是数据不是常量：任意别名均可接受")
    void headerIsDataNotConstant() {
        FieldMapping mapping = new FieldMapping(Set.of("title"))
                .withMapping("title", "客户自定义_招聘职位名称_v3");

        assertThat(mapping.headerOf("title")).isEqualTo("客户自定义_招聘职位名称_v3");
        assertThat(mapping.asView()).containsExactly(entry("title", "客户自定义_招聘职位名称_v3"));
    }

    @Test
    @DisplayName("空串与纯空白既不能作系统列也不能作表头")
    void blankRejected() {
        FieldMapping mapping = new FieldMapping(Set.of("title"));
        assertThatThrownBy(() -> mapping.withMapping(" ", "岗位名称"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapping.withMapping("title", "  "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> mapping.headerOf("city"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("原映射不被修改（值对象语义）")
    void originalUntouched() {
        FieldMapping base = new FieldMapping(Set.of("title"));
        Map<String, String> before = new LinkedHashMap<>(base.asView());

        FieldMapping derived = base.withMapping("title", "岗位名称");

        assertThat(base.asView()).isEqualTo(before);
        assertThat(base.canProceed()).isFalse();
        assertThat(derived.canProceed()).isTrue();
    }
}
