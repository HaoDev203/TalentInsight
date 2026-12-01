package com.njuit.ti.system.interfaces;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import org.springframework.test.context.ActiveProfiles;

/**
 * tasks 4.7.4 的参数只读接口（SCN-09、AC-46、OI-07/OI-11）。
 *
 * <p>判据「参数接口对未确认参数返回 `isConfirmed=false`」：未确认的行既不能报错、也不能把
 * NULL 折成 0——0 是合法取值，前端拿到它会当成「已确认且为 0」，而 AC-46 要求「未确认参数
 * 不得作为验收依据」，那样的响应让这条规则彻底失效（BI-12）。
 *
 * <p>另加 `keys` 必填：不给键就读全表，等于给了一个「一次拖走所有口径」的入口。
 */
@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration"
})
@AutoConfigureMockMvc
@Import(SystemTestFixtures.class)
@DisplayName("4.7.4 系统参数只读（AC-46）")
class ParamControllerTest {

    private static final String ADMIN_ID = "1";
    private static final String ADMIN_ROLES = "SYS_ADMIN";
    private static final String ADMIN_SCOPE = "ALL";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FakeSysParamReader reader;

    @BeforeEach
    void reset() {
        reader.clear();
    }

    @Test
    @DisplayName("已确认与未确认原样下发：未确认的 value 为 null 且 isConfirmed=false")
    void exposesConfirmationState() throws Exception {
        reader.put("met07.weight.freq", "0.5", true);
        reader.put("demand.validity_days", null, false);

        mockMvc.perform(get("/api/v1/system/params?keys=met07.weight.freq,demand.validity_days")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].key").value("met07.weight.freq"))
                .andExpect(jsonPath("$.data[0].value").value("0.5"))
                .andExpect(jsonPath("$.data[0].isConfirmed").value(true))
                .andExpect(jsonPath("$.data[1].key").value("demand.validity_days"))
                // 未确认不是 0、也不是空串：是「还没有拍板」
                .andExpect(jsonPath("$.data[1].value").value(nullValue()))
                .andExpect(jsonPath("$.data[1].isConfirmed").value(false));
    }

    @Test
    @DisplayName("keys 缺失 40001；非系统管理员 40301")
    void rejectsMissingKeysAndOtherRoles() throws Exception {
        mockMvc.perform(get("/api/v1/system/params")
                        .header("X-User-Id", ADMIN_ID)
                        .header("X-User-Roles", ADMIN_ROLES)
                        .header("X-User-Data-Scope", ADMIN_SCOPE))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));

        mockMvc.perform(get("/api/v1/system/params?keys=met07.weight.freq")
                        .header("X-User-Id", "3")
                        .header("X-User-Roles", "AUDITOR")
                        .header("X-User-Data-Scope", "LOG_READONLY"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }
}
