# -*- coding: utf-8 -*-
"""TalentInsight 演示数据生成（v1）。

来源：用户提供的 25 条智联招聘真实帖（2026-12-02 交付），企业 / 岗位 / 薪资 / 学历 /
经验 / 技能组合均取自原文；**职位描述为清洗压缩版**（去 HTML 标签、去「马克数据网」
等水印、保留技术关键词），不是原文全文。

生成策略（人类裁决 2026-12-02）：
  · 城市与省份按原文保留，**不映射到长三角**——同批裁决把数据范围由四地放宽到全国
    （spec v2.4 / D-36 / 迁移 V6）。
  · 时间按 2026-01 ~ 2026-12 每月铺开 21 条（环形轮转母本），共 252 条发布帖。
    2026-12 的帖全部落在运行时刻之前（脚本按当时时钟截断），**不产生未来日期的招聘帖**——
    「招聘发布日期」在业务上不可能晚于采集日，否则趋势图会凭空多出一段没发生过的需求。
  · 企业 = 19 家（按名称去重）；企业职位 = 25 个（企业 × 岗位）；发布帖 = 252 条。
  · 月度需求**不在本脚本生成**，由系统自身的
    `POST /api/v1/analysis/monthly-demands:rebuild` 物化，保证口径由代码而非脚本决定。

两条如实声明：
  1. `post_skill_tag` 由**关键词规则**产生，不是 LLM 抽取结果；`skill_extract_state`
     标为「已抽取」只为让数据自洽，若要验证 LLM 抽取链路，需配置模型后走真实抽取。
  2. `job_post.headcount` 全部为 NULL——原文「招聘人数」列本就为空，不编造数字。
     因此月度需求的人数会是「不可计算」，这是 DC-07 要求的正确表现，不是缺陷。

用法：
    python seed_demo.py            # 幂等重建演示数据
    python seed_demo.py --dry-run  # 只打印计数，不写库
"""
from __future__ import annotations

import hashlib
import random
import re
import sys
import unicodedata
from datetime import datetime, timedelta

DB = dict(host="192.168.74.200", port=3306, user="ti_migrator",
          password="TiDev#2026", database="talent_insight", charset="utf8mb4")

DEMO_MARK = "ZL-DEMO-"          # 演示帖的 external_no 前缀（**不带年份**：改年份时才不会漏清）
DEMO_LIKE = "ZL-%"              # 幂等清理的匹配式，兼容早期 ZL-2024- 前缀的存量数据
SOURCE_CHANNEL = "招聘平台公共信息"  # 占位，见下方 normalize 后的真值

# 字典约束里的真实枚举（逐字抄自 V1__init_schema.sql 的 CHECK）
SOURCE_CHANNEL = "招聘平台公开信息"
EDU_ALLOWED = {"不限", "大专", "本科", "硕士", "博士", "未标注"}
EXP_ALLOWED = {"不限", "1 年以下", "1–3 年", "3–5 年", "5 年以上", "未标注"}

CITY_PROV = {
    "郑州": "河南", "北京": "北京", "长沙": "湖南", "上海": "上海", "大连": "辽宁",
    "宝鸡": "陕西", "唐山": "河北", "沈阳": "辽宁", "惠州": "广东", "福州": "福建",
    "广州": "广东", "济南": "山东", "长春": "吉林", "合肥": "安徽",
    "哈尔滨": "黑龙江", "成都": "四川",
}

# ---------------------------------------------------------------------------
# 标准岗位（系统基线）。category 四值：软件研发 / 数据与 AI / 测试运维 / 其他
# （ck_std_07，V17 起四值；「其他」是归一兜底类，不进 MET-06 趋势、不计入 MET-10 分子）
# is_ai_related 三态：1 是 / 0 否 / None 未判定（D-35）
# ---------------------------------------------------------------------------
STD_POSITIONS = [
    ("Java 开发工程师", "软件研发", 0),
    ("前端开发工程师", "软件研发", 0),
    ("C/C++ 开发工程师", "软件研发", 0),
    ("Unity 开发工程师", "软件研发", None),
    ("解决方案工程师", "软件研发", None),
    ("数据分析师", "数据与 AI", 0),
    ("算法工程师", "数据与 AI", 1),
    ("测试工程师", "测试运维", 0),
    ("运维工程师", "测试运维", 0),
    ("网络安全工程师", "测试运维", 0),
    ("桌面运维工程师", "测试运维", 0),
    # 「其他」不是具体岗位，是归一兜底项本身：第四分组下只有这一项，
    # 选中即表示「该帖归不进任何标准岗位」（spec v3.20 / AS-06、V18）
    ("其他", "其他", 0),
]

# ---------------------------------------------------------------------------
# 技能标签两层（D-18）：课程标签是映射目标，外部标签从 JD 抽取后映射过去；
# mapped_to_id 为 NULL 的外部标签即「需求有、课程无」的紧缺来源（BI-10）。
# ---------------------------------------------------------------------------
COURSE_TAGS = [
    ("Java 程序设计", ["java", "j2ee"]),
    ("Spring 框架", ["spring", "mybatis", "dubbo"]),
    ("MySQL 数据库", ["mysql", "oracle", "sql"]),
    ("Linux 操作系统", ["linux"]),
    ("计算机网络", ["网络协议", "tcp/ip", "网络故障"]),
    ("数据结构与算法", ["数据结构", "算法基础"]),
    ("软件测试基础", ["测试用例", "软件测试"]),
    ("Web 前端开发", ["html", "css", "javascript", "es6"]),
    ("Vue 框架", ["vue", "vuex"]),
    ("Python 编程", ["python"]),
    ("机器学习基础", ["机器学习", "深度学习", "数据挖掘", "nlp", "cv"]),
    ("C++ 程序设计", ["c++", "c/c++"]),
    ("Docker 容器技术", ["docker", "k8s", "kubernetes", "容器"]),
    ("Redis 缓存", ["redis"]),
    ("信息安全基础", ["网络安全", "等保", "安全设备"]),
    ("微服务架构", ["微服务", "分布式"]),
]

# (外部标签名, 命中关键词, 映射到的课程标签名 or None=未映射)
EXT_TAGS = [
    ("Java", ["java", "j2ee"], "Java 程序设计"),
    ("Spring Cloud", ["spring cloud", "spring"], "Spring 框架"),
    ("MyBatis", ["mybatis"], "Spring 框架"),
    ("Dubbo", ["dubbo"], "Spring 框架"),
    ("MySQL", ["mysql"], "MySQL 数据库"),
    ("Oracle", ["oracle"], "MySQL 数据库"),
    ("SQL", ["sql"], "MySQL 数据库"),
    ("Linux", ["linux"], "Linux 操作系统"),
    ("网络协议", ["网络协议", "tcp/ip"], "计算机网络"),
    ("数据结构", ["数据结构"], "数据结构与算法"),
    ("自动化测试", ["自动化测试", "metersphere"], "软件测试基础"),
    ("软件测试", ["软件测试", "测试用例"], "软件测试基础"),
    ("HTML/CSS", ["html", "css"], "Web 前端开发"),
    ("JavaScript", ["javascript", "es6"], "Web 前端开发"),
    ("Vue", ["vue", "vuex"], "Vue 框架"),
    ("Python", ["python"], "Python 编程"),
    ("机器学习", ["机器学习"], "机器学习基础"),
    ("深度学习", ["深度学习"], "机器学习基础"),
    ("数据挖掘", ["数据挖掘"], "机器学习基础"),
    ("NLP", ["nlp"], "机器学习基础"),
    ("C++", ["c++", "c/c++"], "C++ 程序设计"),
    ("多线程", ["多线程", "多进程"], "C++ 程序设计"),
    ("Docker", ["docker"], "Docker 容器技术"),
    ("Kubernetes", ["k8s", "kubernetes"], "Docker 容器技术"),
    ("Redis", ["redis"], "Redis 缓存"),
    ("网络安全", ["网络安全", "等保"], "信息安全基础"),
    ("分布式系统", ["分布式"], "微服务架构"),
    # 以下课程未覆盖 → mapped_to_id = NULL，计入紧缺
    ("Elasticsearch", ["elasticsearch", "es等中间件"], None),
    ("Nginx", ["nginx"], None),
    ("Prometheus", ["prometheus", "grafana"], None),
    ("Unity", ["unity"], None),
    ("C#", ["c#"], None),
    ("DPDK", ["dpdk"], None),
    ("高并发", ["高并发"], None),
    ("BIM", ["bim"], None),
    ("工业互联网", ["工业互联网", "智能制造"], None),
]

# ---------------------------------------------------------------------------
# 25 条母本（jd 为清洗压缩版）
# ---------------------------------------------------------------------------
MOTHERS = [
    dict(ent="国机工业互联网研究院(河南)有限公司", title="解决方案经理", city="郑州",
         smin=10000, smax=20000, edu="本科", exp="3–5 年", std="解决方案工程师",
         jd="参与工程建设和智能制造领域的产品与项目规划设计、解决方案定制与研发；"
            "售前阶段负责技术交流与投标文件制作，输出项目建议书、可行性研究报告、初步设计方案；"
            "交付阶段组织项目实施，负责质量与过程风险管控。要求熟悉信息化项目全过程流程，"
            "具备独立撰写整体技术解决方案的能力，有 BIM 或工业互联网从业经验者优先。"),
    dict(ent="北京久其软件股份有限公司", title="JAVA软件工程师", city="北京",
         smin=13000, smax=20000, edu="本科", exp="1–3 年", std="Java 开发工程师",
         jd="了解产品需求与业务方案，完成系统功能定义与程序设计；根据业务需要完成产品代码编写；"
            "分析并解决软件开发过程中的问题。要求计算机相关专业，熟练掌握 J2EE 主流开发技术，"
            "熟悉后台业务逻辑研发，具备面向对象编程思想；使用过 Oracle、MySQL 其中一种数据库，"
            "熟练编写 SQL 语句。"),
    dict(ent="国机工业互联网研究院(河南)有限公司", title="JAVA开发工程师", city="郑州",
         smin=10000, smax=20000, edu="本科", exp="1–3 年", std="Java 开发工程师",
         jd="负责项目 Java 服务器端开发与维护；参与产品策划、技术路线制定与项目可行性评估；"
            "实现既定系统功能与业务逻辑的开发及代码优化。要求 2 年以上 Java 服务端开发经验，"
            "熟悉 Spring、MyBatis、Dubbo、Spring Cloud 等主流框架并了解其设计机制；"
            "熟悉 RPC 框架、缓存、消息系统等中间件与分布式技术；有分布式、高并发系统设计经验。"),
    dict(ent="湖南湖大华龙电气与信息技术有限公司", title="电力市场营销", city="长沙",
         smin=8000, smax=15000, edu="不限", exp="不限", std=None,
         jd="对电网公司及电厂客户进行产品推广；负责重要客户关系的建立与维护。"
            "要求具有软件产品销售经验或相关专业背景优先，能出差，具备必要的客户公关能力。"),
    dict(ent="上海森活文化传播有限公司", title="新媒体运营专员", city="上海",
         smin=8000, smax=15000, edu="大专", exp="1–3 年", std=None,
         jd="负责公司新媒体账户的运营与维护；负责新媒体素材的策划、编辑、采集与制作；"
            "对抖音、快手、视频号有一定运营经验者优先。要求有文案撰写与编辑功底，"
            "会使用摄像器材采集短视频素材并能完成短视频制作。"),
    dict(ent="大连拓思科技", title="执行总经理", city="大连",
         smin=20000, smax=25000, edu="本科", exp="5 年以上", std=None,
         jd="统招本科以上学历，企业管理、市场营销、计算机、日语、英语等相关专业；精通日语，"
            "可与日方无障碍沟通；拥有五年以上中小型企业团队管理经验，有 BPO 行业移管、"
            "生产管理经验者条件可放宽；具备优秀的领导力与现代化企业管理知识。"),
    dict(ent="陆融通达", title="网络安全工程师", city="北京",
         smin=10000, smax=15000, edu="大专", exp="3–5 年", std="网络安全工程师",
         jd="基于网络安全的集成方案撰写；负责公司网络安全项目的售前售后服务；"
            "负责网络安全项目涉及的设备调试与用户侧项目维护。要求大学本科以上学历、"
            "计算机相关专业，2 年以上网络安全相关工作经验；了解等保相关规定，"
            "对安全事件有处理经验，能熟练进行安全设备调试与故障处理。"),
    dict(ent="陕西海云通智能系统工程技术有限公司", title="销售助理", city="宝鸡",
         smin=4000, smax=6000, edu="本科", exp="1–3 年", std=None,
         jd="有相关销售经验者优先考虑；熟悉办公软件；配合销售经理完成相关事务。"),
    dict(ent="陆融通达", title="Linux c/c++软件工程师", city="北京",
         smin=15000, smax=25000, edu="本科", exp="3–5 年", std="C/C++ 开发工程师",
         jd="基于 Linux/网卡驱动/DPDK，负责网络报文的解析、分析和统计相关开发与调试；"
            "负责跨模块间数据交互接口设计、开发和测试；负责核心模块性能优化。"
            "要求本科及以上，计算机、通信工程、电子工程等相关专业；2 年以上 Linux 系统下 "
            "C/C++ 编程经验；能熟练使用数组、HASH、链表、二叉树等数据结构；"
            "有多线程、多进程编程经验；有 Linux 性能优化、通信协议、DPI/IPS/DDOS 或 DPDK 开发经验优先。"),
    dict(ent="河北辉驰信息技术有限公司", title="网络销售", city="唐山",
         smin=8000, smax=16000, edu="大专", exp="5 年以上", std=None,
         jd="通过电话沟通的方式和客户预约见面谈判；应用技术的方式帮助经营基础好的企业化解资金危机，"
            "降低资金成本、化解企业融资痛点。底薪 3300-11000 之间，提成 4-24% 之间，"
            "业绩季度叠加考核。"),
    dict(ent="北京久其软件股份有限公司", title="总账会计", city="北京",
         smin=10000, smax=15000, edu="本科", exp="3–5 年", std=None,
         jd="负责总账核算工作，包括日常总账类凭证与特殊事项类凭证的填制；负责凭证审核，"
            "检查入账凭证及相关明细账的合理性；负责月末结账与报表编制；负责税务申报及对外统计报表申报；"
            "对接年度审计、专项审计及税审事项。要求财会、经济、管理等相关专业本科以上学历，"
            "有中级会计师、CPA 资格者优先；3 年以上会计、财务管理工作经验。"),
    dict(ent="辽宁中海世纪科技开发有限公司", title="财政预算绩效评价顾问助理", city="沈阳",
         smin=2000, smax=4000, edu="大专", exp="1–3 年", std=None,
         jd="根据工作要求，参与项目组完成财政预算绩效评价等相关工作。要求新闻学、财政学、"
            "财务管理、经济学、会计学、统计学等相关专业本科以上学历；具有咨询、财务、审计、"
            "统计、内审相关工作经验者优先；逻辑思维缜密，语言与文字表达能力强；"
            "熟练使用 Word、Excel、PPT 等办公软件。"),
    dict(ent="联想云领(成都)科技有限公司", title="桌面运维工程师", city="惠州",
         smin=4000, smax=5000, edu="大专", exp="1–3 年", std="桌面运维工程师",
         jd="驻点提供 IT 维护服务，向用户提供计算机桌面客户端维护技术支持及网络技术支持；"
            "处理日常办公系统、办公软件、设备软硬件技术支持服务，网络故障与网络异常排查；"
            "受理 IT 服务台分配的请求工单。要求大专及以上、计算机类相关专业；"
            "熟悉台式机、笔记本、打印机等办公硬件设备，以及 Windows、Mac、Linux 操作系统维护；"
            "能独立完成计算机网络故障恢复与调试。"),
    dict(ent="福建中皓通信息技术有限公司", title="运维工程师", city="福州",
         smin=8000, smax=10000, edu="本科", exp="5 年以上", std="运维工程师",
         jd="负责业务平台部署与维护；负责应用发布、及时响应线上问题并配合完成问题定位分析；"
            "负责系统运行日志收集与操作系统性能调优；负责 Docker、MinIO、K8s、Kafka、MySQL、"
            "Redis、Elasticsearch 等中间件的部署与调优。要求熟练使用 Python 或 Shell 至少一种语言；"
            "熟悉 Prometheus、Grafana 监控工具；熟悉 Nginx、Keepalived、Redis、Elasticsearch 等中间件维护。"),
    dict(ent="北京同迈科技有限公司", title="会计", city="北京",
         smin=8000, smax=12000, edu="大专", exp="5 年以上", std=None,
         jd="负责日常财务核算、会计凭证、出纳、税务工作的审核；合理安排资金使用，保证资金安全；"
            "编制财务预算报告与月、季、年度财务报告；建立健全财务部门岗位责任制度。"
            "要求会计、审计、税务等相关专业大专及以上学历；专职 5 年以上财务工作经验，"
            "有一般纳税人企业及高新技术企业工作经验者优先；持会计从业资格或财务初级及以上职称。"),
    dict(ent="沈阳北欣科技有限公司", title="安防监控运维工程师", city="沈阳",
         smin=4000, smax=6000, edu="本科", exp="1–3 年", std="运维工程师",
         jd="参与运维 CCTV 和 ACS 的相关规范和实施；负责 CCTV 和 ACS 系统运行维护工作，"
            "包括应急处置、系统变更与系统运行保障；解决应用系统异常、故障、性能相关问题；"
            "通过引入业内先进运维手段和自动化工具提高运维效率。要求有一定安防监控基础知识，"
            "从业经验 2-3 年。"),
    dict(ent="广州市欣南信息科技有限公司", title="弱电项目经理", city="广州",
         smin=9000, smax=14000, edu="大专", exp="3–5 年", std=None,
         jd="负责工程项目成本预算，协助确定工程实施、交付等施工资源；负责项目安全生产、质量、"
            "进度、成本控制等环节的有效管理；负责客户沟通与关系维系。要求大专及以上学历，"
            "系统集成、智能化、电子技术、自动化、计算机网络相关专业；5 年及以上系统集成、"
            "智能化项目经理工作经验；熟悉弱电工程质量标准与 CAD 制图软件；"
            "具备二级建造师（机电专业）优先考虑。"),
    dict(ent="大连惠风教育技术有限责任公司", title="Unity开发工程师", city="大连",
         smin=None, smax=None, edu="不限", exp="1 年以下", std="Unity 开发工程师",
         jd="熟练掌握 Unity3D 开发工具，能够应用 Unity3D 独立完成虚拟画面交互编程；"
            "有 C# 编程基础，可熟练运用 C# 语言完成 Unity3D 交互编程；开发虚拟仿真教学软件；"
            "配合产品经理完成其他 VR/AR 产品的开发。要求有严密的逻辑思维编程能力与良好的软件规划能力。"),
    dict(ent="山东致群信息技术股份有限公司", title="风险数据分析师", city="济南",
         smin=9000, smax=18000, edu="本科", exp="3–5 年", std="数据分析师",
         jd="针对账户体系、资金渠道、支付场景和欺诈案件进行风险计量，通过数据挖掘和其他手段，"
            "建立欺诈风险管理策略、风险模型与侦测机制；监测分析风险策略执行情况与效果；"
            "建立实时业务风险监控体系，跟踪核心业务指标变化。要求本科以上学历，2 年以上数据分析经验；"
            "熟练使用 SQL，至少可以使用 Python、R、SAS 其中一款软件进行建模分析，"
            "有建立风险计量模型的实际经验。"),
    dict(ent="京北方", title="测试工程师", city="长春",
         smin=10000, smax=13000, edu="本科", exp="3–5 年", std="测试工程师",
         jd="具有 3 年及以上测试经验，且至少 2 年银行业或金融行业核心功能测试相关经验；"
            "有自动化测试实施能力，熟悉 MeterSphere 平台者优先；熟悉银行核心系统、柜面系统、"
            "统一用户中心系统；熟悉企业及个人联网核查系统；具备强烈的责任心和良好的团队合作精神。"),
    dict(ent="京北方", title="前端工程师", city="合肥",
         smin=9000, smax=16000, edu="本科", exp="5 年以上", std="前端开发工程师",
         jd="从事银行软件项目的研发工作，包括需求分析、系统设计、编码开发、文档整理与撰写；"
            "根据产品需求和原型设计产品前端方案，开发符合 W3C 标准、兼容性良好的前端页面；"
            "持续优化前端体验，保证兼容性和执行效率。要求熟悉 HTML、CSS、JS 语言与 ES6 语法；"
            "熟悉 Vue 语法，包括 Vuex、组件、组件通信；有 Vue 开发经验，对 ECharts 有了解、使用过更佳。"),
    dict(ent="黑龙江迪麦科技发展有限公司", title="无人机销售经理", city="哈尔滨",
         smin=6000, smax=8000, edu="大专", exp="3–5 年", std=None,
         jd="负责销售策划、分解任务目标，协调组织销售人员完成销售任务和行业拓展目标；"
            "负责组织协调销售人员完成客户售前、售中、售后服务；负责销售业务管理与新市场开拓。"
            "要求大专及以上学历，3 年以上销售经验；具有无人机、导航仪等电子类产品工作经验，"
            "熟悉销售工作流程，具有独立操盘经验者优先。"),
    dict(ent="河北辉驰信息技术有限公司", title="销售员", city="唐山",
         smin=3000, smax=6000, edu="大专", exp="3–5 年", std=None,
         jd="通过电话沟通的方式和客户预约见面谈判；应用技术的方式帮助经营基础好的企业化解资金危机，"
            "降低资金成本、化解企业融资痛点。底薪 3300-11000 之间，提成 4-24% 之间。"),
    dict(ent="成都天奥集团有限公司", title="算法工程师", city="成都",
         smin=8000, smax=16000, edu="硕士", exp="不限", std="算法工程师",
         jd="负责 NLP、CV、机器学习等算法模块的分析、设计、开发工作；负责算法相关数据集的"
            "收集整理与标注；跟踪深度学习领域相关算法技术发展情况并开展创新工作。"
            "要求硕士及以上学历，计算机、数学、通信相关专业；熟悉主流机器学习框架，"
            "具备丰富的机器学习与深度学习算法知识；具备图形图像、数据挖掘、自然语言相关算法开发经验；"
            "熟悉 Python、C++ 等编程语言。"),
    dict(ent="京北方", title="数据分析岗", city="北京",
         smin=12000, smax=13000, edu="本科", exp="3–5 年", std="数据分析师",
         jd="具有数据分析、数据建模、数据挖掘相关工作经验 3 年以上；熟悉并掌握数据分析相关工具、模型；"
            "具有良好的数据分析思维，能够主导数据分析工作；具有度量体系建设经验优先。"),
]

# 企业赛道（T-04 判定结果；NULL = 未判定，与「其他」严格区分）
TRACK = {
    "国机工业互联网研究院(河南)有限公司": "软件",
    "北京久其软件股份有限公司": "软件",
    "湖南湖大华龙电气与信息技术有限公司": "软件",
    "上海森活文化传播有限公司": "其他",
    "大连拓思科技": "软件",
    "陆融通达": None,
    "陕西海云通智能系统工程技术有限公司": "智能",
    "河北辉驰信息技术有限公司": "软件",
    "辽宁中海世纪科技开发有限公司": None,
    "联想云领(成都)科技有限公司": "云计算",
    "福建中皓通信息技术有限公司": "软件",
    "北京同迈科技有限公司": None,
    "沈阳北欣科技有限公司": "软件",
    "广州市欣南信息科技有限公司": "软件",
    "大连惠风教育技术有限责任公司": "其他",
    "山东致群信息技术股份有限公司": "软件",
    "京北方": "软件",
    "黑龙江迪麦科技发展有限公司": "软件",
    "成都天奥集团有限公司": "智能",
}

MONTHS = [f"2026-{m:02d}" for m in range(1, 13)]
PER_MONTH = 21
ADMIN_USER_ID = 1


def norm_name(raw: str) -> str:
    """与企业侧 Enterprise.normalizeName 同规则：NFKC → trim → 压缩空白 → 小写。"""
    return re.sub(r"\s+", " ", unicodedata.normalize("NFKC", raw).strip()).lower()


def url_hash_of(key: str) -> bytes:
    return hashlib.sha256(key.encode("utf-8")).digest()


def clean_jd(text: str) -> str:
    text = re.sub(r"<[^>]+>", "", text)
    text = re.sub(r"(马克数据网|马\s*克\s*数\s*据\s*网|关注微信公众号)", "", text)
    text = re.sub(r"\s+", " ", text).strip()
    if not text:
        raise ValueError("jd_text 清洗后为空，违反 ck_post_17")
    return text


def main(dry_run: bool) -> int:
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except Exception:
        pass

    # ---- 1. 技能标签：外部标签 → 课程标签的映射关系先建成字典 ----
    course = {name: i + 1 for i, (name, _) in enumerate(COURSE_TAGS)}      # 1..16
    ext_offset = len(COURSE_TAGS)
    ext = {name: ext_offset + i + 1 for i, (name, _, _) in enumerate(EXT_TAGS)}

    # ---- 2. 企业 ----
    ents = {}
    for m in MOTHERS:
        if m["ent"] not in ents:
            ents[m["ent"]] = len(ents) + 1                                  # 1..19

    # ---- 3. 企业职位（企业 × 岗位原文）----
    titles = {}
    for m in MOTHERS:
        key = (m["ent"], m["title"])
        if key not in titles:
            titles[key] = len(titles) + 1                                   # 1..25
    std_id = {name: i + 1 for i, (name, _, _) in enumerate(STD_POSITIONS)}

    # ---- 4. 发布帖：12 个月 × 21 条，环形轮转母本 ----
    posts = []
    seq = 0
    now = datetime.now().replace(microsecond=0)
    rnd = random.Random(20261202)
    for mi, month in enumerate(MONTHS):
        start = (mi * 5) % len(MOTHERS)
        for j in range(PER_MONTH):
            m = MOTHERS[(start + j) % len(MOTHERS)]
            day = 1 + (j * 3) % 27
            hour = 9 + (j % 9)
            published = datetime.strptime(f"{month}-{day:02d} {hour}:{(j * 7) % 60:02d}:00",
                                          "%Y-%m-%d %H:%M:%S")
            collected = published + timedelta(days=1 + j % 3, hours=2)
            # 截止时刻截断：本月的帖只能落在「已经过去」的时间里。
            # 2026-12 才过两天，按原网格会生成 12-25 的帖——能算，但不成立。
            if published > now:
                published = now - timedelta(hours=(j % 20) + 1)
            if collected > now:
                collected = now
            seq += 1
            posts.append(dict(
                seq=seq, mother=m, month=month, published=published, collected=collected,
                external_no=f"{DEMO_MARK}{seq:05d}",
                title_id=titles[(m["ent"], m["title"])],
            ))

    # ---- 5. 技能关联：按关键词命中，evidence 取原文片段 ----
    tag_hits = []
    for p in posts:
        jd_low = p["mother"]["jd"].lower()
        for name, keys, _target in EXT_TAGS:
            hit = next((k for k in keys if k in jd_low), None)
            if not hit:
                continue
            pos = jd_low.find(hit)
            snippet = p["mother"]["jd"][max(0, pos - 12):pos + len(hit) + 12]
            tag_hits.append((p["seq"], ext[name], max(1, jd_low.count(hit)), snippet[:500]))

    # ---- 4.5 落库前的值域自检：在内存里先撞一遍约束，比让 MySQL 报 3819 好读 ----
    for m in MOTHERS:
        if m["edu"] not in EDU_ALLOWED:
            raise SystemExit(f"education 越界：{m['edu']}（{m['ent']}/{m['title']}）")
        if m["exp"] not in EXP_ALLOWED:
            raise SystemExit(f"experience 越界：{m['exp']!r}（{m['ent']}/{m['title']}）")
        if m["smin"] is not None and m["smin"] > m["smax"]:
            raise SystemExit(f"薪资下限大于上限：{m['ent']}/{m['title']}")
    all_norms = [norm_name(n) for n in list(course) + list(ext)]
    dup = {n for n in all_norms if all_norms.count(n) > 1}
    if dup:
        raise SystemExit(f"skill_tag.name_norm 重复，会撞 uk_tag_name_norm：{dup}")

    print(f"企业 {len(ents)} / 标准岗位 {len(STD_POSITIONS)} / 课程标签 {len(COURSE_TAGS)} "
          f"/ 外部标签 {len(EXT_TAGS)} / 企业职位 {len(titles)} / 发布帖 {len(posts)} "
          f"/ 技能关联 {len(tag_hits)}")
    unmapped = [n for n, _, t in EXT_TAGS if t is None]
    print(f"未映射外部标签 {len(unmapped)} 个：{'、'.join(unmapped)}")
    if dry_run:
        return 0

    import pymysql
    conn = pymysql.connect(**DB, autocommit=False)
    try:
        with conn.cursor() as cur:
            # 幂等：清掉上一轮演示数据（只认 external_no 前缀，不碰其他来源）
            cur.execute("SELECT id FROM job_post WHERE external_no LIKE %s", (DEMO_LIKE,))
            old = [r[0] for r in cur.fetchall()]
            if old:
                fmt = ",".join(["%s"] * len(old))
                cur.execute(f"DELETE FROM post_skill_tag WHERE post_id IN ({fmt})", old)
                cur.execute(f"DELETE FROM job_post WHERE id IN ({fmt})", old)
            cur.execute("DELETE FROM job_title WHERE enterprise_id IN "
                        "(SELECT id FROM ent_enterprise WHERE source_channel=%s)", (SOURCE_CHANNEL,))
            cur.execute("DELETE FROM ent_enterprise WHERE source_channel=%s", (SOURCE_CHANNEL,))
            cur.execute("DELETE FROM std_position WHERE created_source='系统基线'")
            # skill_tag 有自引用外键（外部标签 mapped_to_id → 课程标签），整表删会报 1451。
            # 先删「有映射目标的」外部标签，再删课程标签，最后兜底清空。
            cur.execute("DELETE FROM skill_tag WHERE mapped_to_id IS NOT NULL")
            cur.execute("DELETE FROM skill_tag")
            cur.execute("DELETE FROM mth_demand")
            print(f"清理旧演示数据：帖 {len(old)} 条")

            # --- 企业 ---
            ent_ids = {}
            first_seen = {}
            for p in posts:
                name = p["mother"]["ent"]
                if name not in first_seen or p["collected"] < first_seen[name]:
                    first_seen[name] = p["collected"]
            for name, eid in ents.items():
                city = next(m["city"] for m in MOTHERS if m["ent"] == name)
                cur.execute(
                    "INSERT INTO ent_enterprise (id,name,name_norm,credit_code,province,city,track,"
                    "is_internal,first_seen_at,source_channel) VALUES (%s,%s,%s,NULL,%s,%s,%s,NULL,%s,%s)",
                    (eid, name, norm_name(name), CITY_PROV[city], city, TRACK.get(name),
                     first_seen[name], SOURCE_CHANNEL))
                ent_ids[name] = eid

            # --- 标准岗位 ---
            for name, cat, ai in STD_POSITIONS:
                cur.execute(
                    "INSERT INTO std_position (id,name,name_norm,category,is_ai_related,status,"
                    "created_source) VALUES (%s,%s,%s,%s,%s,'启用','系统基线')",
                    (std_id[name], name, norm_name(name), cat, ai))

            # --- 技能标签：课程在前、外部在后，外部指向课程 ---
            base = datetime(2026, 1, 1, 9, 0, 0)
            for i, (name, _) in enumerate(COURSE_TAGS):
                cur.execute(
                    "INSERT INTO skill_tag (id,name,name_norm,tag_type,category,mapped_to_id,"
                    "create_source,created_at) VALUES (%s,%s,%s,'课程技能标签',%s,NULL,'课程维护',%s)",
                    (course[name], name, norm_name(name),
                     "工程能力" if name == "微服务架构" else ("工具" if name in
                        ("Docker 容器技术", "Redis 缓存", "MySQL 数据库", "Linux 操作系统") else "技能"),
                     base + timedelta(days=i * 5)))
            for i, (name, _keys, target) in enumerate(EXT_TAGS):
                cur.execute(
                    "INSERT INTO skill_tag (id,name,name_norm,tag_type,category,mapped_to_id,"
                    "map_confirmed_by,map_confirmed_at,create_source,created_at) "
                    "VALUES (%s,%s,%s,'外部技能标签',%s,%s,%s,%s,'抽取产生',%s)",
                    (ext[name], name, norm_name(name),
                     "工具" if name in ("Docker", "Kubernetes", "Redis", "Nginx",
                                        "Prometheus", "Elasticsearch", "Unity", "BIM") else "技能",
                     course.get(target) if target else None,
                     ADMIN_USER_ID if target else None,
                     base + timedelta(days=3 + i * 2) if target else None,
                     base + timedelta(days=2 + i * 3)))

            # --- 企业职位（技术岗归一，非技术岗留 NULL = 未归一区）---
            for (ename, raw), tid in titles.items():
                m = next(x for x in MOTHERS if x["ent"] == ename and x["title"] == raw)
                spid = std_id[m["std"]] if m["std"] else None
                if spid:
                    cur.execute(
                        "INSERT INTO job_title (id,raw_name,enterprise_id,std_position_id,"
                        "normalize_mode,normalized_by,normalized_at,suggestion_position_id,"
                        "suggestion_reason) VALUES (%s,%s,%s,%s,'系统建议采纳',%s,%s,%s,%s)",
                        (tid, raw, ent_ids[ename], spid, ADMIN_USER_ID,
                         datetime(2026, 1, 2, 10, 0, 0), spid, "名称与标准岗位表述一致"))
                else:
                    cur.execute(
                        "INSERT INTO job_title (id,raw_name,enterprise_id,std_position_id) "
                        "VALUES (%s,%s,%s,NULL)", (tid, raw, ent_ids[ename]))

            # --- 发布帖 ---
            post_ids = {}
            for p in posts:
                m = p["mother"]
                cur.execute(
                    "INSERT INTO job_post (job_title_id,source_channel,source_url,url_hash,external_no,"
                    "original_publish_time,collect_time,enterprise_name_raw,title_name_raw,work_city,"
                    "headcount,salary_min,salary_max,education,experience,jd_text,skill_extract_state,"
                    "extract_at,snapshot_version) VALUES (%s,%s,NULL,%s,%s,%s,%s,%s,%s,%s,NULL,%s,%s,%s,%s,%s,"
                    "'已抽取',%s,1)",
                    (p["title_id"], SOURCE_CHANNEL, None, p["external_no"],
                     p["published"], p["collected"], m["ent"], m["title"], m["city"],
                     m["smin"], m["smax"], m["edu"], m["exp"], clean_jd(m["jd"]), p["collected"]))
                post_ids[p["seq"]] = cur.lastrowid

            # --- 技能关联 ---
            rows = [(post_ids[s], tid, cnt, ev) for s, tid, cnt, ev in tag_hits]
            cur.executemany(
                "INSERT INTO post_skill_tag (post_id,skill_tag_id,mention_count,evidence_text,"
                "extract_source) VALUES (%s,%s,%s,%s,'系统抽取')", rows)

        conn.commit()
        print(f"写入完成：企业 {len(ents)} / 岗位 {len(STD_POSITIONS)} / 标签 {len(COURSE_TAGS)+len(EXT_TAGS)} "
              f"/ 职位 {len(titles)} / 帖 {len(posts)} / 技能关联 {len(tag_hits)}")
    except Exception:
        conn.rollback()
        raise
    finally:
        conn.close()
    return 0


if __name__ == "__main__":
    sys.exit(main("--dry-run" in sys.argv))
