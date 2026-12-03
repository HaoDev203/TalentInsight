package com.njuit.ti.common.enums;

import java.util.List;
import java.util.Set;

/**
 * 所在省（spec 附录 B.1、db-design §6.2.1 {@code ck_ent_01}）。
 *
 * <p>值域为**中国大陆 31 个省级行政区**。v2.4（2026-12-02）之前只含长三角四地，
 * 放宽的理由与决策见 spec **D-36**：真实招聘样本中 23/25 条落在四地之外，
 * 按原约束连 {@code ent_enterprise} 行都建不出来，依赖企业维度的指标在演示环境恒为 0。
 * **放宽的是地域，不是行业口径**——「软件和信息技术服务业」的限定不变。
 *
 * <p>仍用枚举而非裸字符串：把「31 值之外的东西」挡在编译期与写入侧。省列出现
 * 「郑州市」或「江苏省」这类值，说明采集或归一出了错，应当拒绝而不是静默存下。
 *
 * <p>取值用**简称**（「北京」而非「北京市」），与原四地写法保持一致；
 * {@code AnalysisFilters} 拿它判「region 参数到底是省还是市」时，简称更贴近用户输入。
 *
 * <p>对应 tasks 2.2.1。
 */
public enum Province {

    BEIJING("北京"),
    TIANJIN("天津"),
    HEBEI("河北"),
    SHANXI("山西"),
    NEIMENGGU("内蒙古"),
    LIAONING("辽宁"),
    JILIN("吉林"),
    HEILONGJIANG("黑龙江"),
    SHANGHAI("上海"),
    JIANGSU("江苏"),
    ZHEJIANG("浙江"),
    ANHUI("安徽"),
    FUJIAN("福建"),
    JIANGXI("江西"),
    SHANDONG("山东"),
    HENAN("河南"),
    HUBEI("湖北"),
    HUNAN("湖南"),
    GUANGDONG("广东"),
    GUANGXI("广西"),
    HAINAN("海南"),
    CHONGQING("重庆"),
    SICHUAN("四川"),
    GUIZHOU("贵州"),
    YUNNAN("云南"),
    XIZANG("西藏"),
    SHAANXI("陕西"),
    GANSU("甘肃"),
    QINGHAI("青海"),
    NINGXIA("宁夏"),
    XINJIANG("新疆");

    /** 直辖市：省级与市级同名，区域下钻时只有单节点，不展开「省 → 市」两层。 */
    private static final Set<Province> MUNICIPALITIES =
            Set.of(BEIJING, TIANJIN, SHANGHAI, CHONGQING);

    private final String code;

    Province(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /**
     * 是否为直辖市。
     *
     * <p>扩到 31 值之前，原四地里只有上海是直辖市，于是调用方把「是否直辖市」
     * 写成了 {@code equals("上海")}；现在是四个，写死一个值会让北京/天津/重庆的
     * 下钻强行走「省市比对」分支，凭空产生「各市合计与省级值不一致」的假告警。
     */
    public boolean isMunicipality() {
        return MUNICIPALITIES.contains(this);
    }

    /** 全部省级行政区（按行政区划顺序），供下拉与校验复用。 */
    public static List<Province> all() {
        return List.of(values());
    }

    /**
     * 按中文值反查枚举；31 个省级行政区之外的值直接拒绝。
     *
     * @throws IllegalArgumentException 值为空或不在 31 值之内
     */
    public static Province of(String code) {
        for (Province province : values()) {
            if (province.code.equals(code)) {
                return province;
            }
        }
        throw new IllegalArgumentException("不是中国大陆省级行政区，拒绝写入：" + code);
    }
}
