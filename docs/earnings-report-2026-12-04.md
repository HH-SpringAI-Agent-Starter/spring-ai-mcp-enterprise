# 挣钱日报 · 2026-12-04（MCP 赛道近 3 天信号）

> 检索窗口：12-01 ~ 12-04。上期：`earnings-report-2026-12-03.md`（蕉下 25-35k）。

## 六个信号

| # | 信号 | 金额/价码 | 与本项目的对位 | 动作 |
| --- | --- | --- | --- | --- |
| 1 | **工信部电子五所《智能体开发管理平台建设》中标公告**（中国政府采购网 12-03，项目编号 TC26940B5） | **158.96 万**，广东织云 98.10 分中标，2 个月交付 | 部级研究所"智能体开发**管理**平台"= 治理面是主标的一部分；`mcp-registry`+`mcp-governance`+`mcp-monitor` 直接对标 | 下一个同类部级/央企"智能体管理平台"预采公告出现时 48h 内出联合体技术分包方案 |
| 2 | **深圳市人民医院《一站式智能体开发平台》**（12-01 定标） | 预算 150 万 / 最高限价 148 万，**腾讯云 ADP 130.675 万中标** | 卫健赛道"一站式智能体平台"被云厂整包；但 11-23 呼和浩特卫健委 900 万（联合体可入）窗口仍在 | 卫健类标继续盯联合体入场位，不与云厂抢整包 |
| 3 | **Kyriba（ treasury/支付平台，年处理 $51T 支付）招 Product Owner, API, MCP and Headless Experience**（华沙，12-02 发布，PLN 186k–235.35k/年 ≈ **34–43 万元人民币/年**） | 明确"own the official Kyriba MCP Standard end to end: **naming, schemas, validation, permissions, error handling, versioning and deprecation**, reviewed before every publication" | 这是**全球首个把"MCP 标准"写成独立岗位职责**的 JD：命名/schema/校验/权限/版本管理 = 本框架 mcp-core+governance 的逐条映射 | 把 12 项验收清单改写成英文 MCP Standard 治理案例，投欧洲远程岗与同型岗位 |
| 4 | **平安集团《算法工程师(AI Agent)》深圳**（OpenNash 在招） | 未披露（深圳 Agent 岗市场价 25–45k·14 薪） | 职责逐字含 "LLM / ReAct Agent、Tool Calling、RAG、**MCP 能力的设计与落地**、构建可复用 Agent 框架与工具生态" | 金融大厂 MCP 岗继续累积：把会话漂移守卫写成"工具生态治理"故事点 |
| 5 | **monday.com 123 个在招岗位中 27 个要求 Model Context Protocol**（Alion 12-02 统计，AI Agents 53 个） | 伦敦/新加坡/特拉维夫， median 41 天招满 | **MCP 从加分项变成 1/5 岗位的硬要求**，国际 SaaS 全面铺开 | SEO 稿继续按"CVE 复盘 + 落地清单"节奏抢流量，这类搜索现在有岗位承接 |
| 6 | **阿里巴巴闲鱼《AI应用研发-Agent评测仿真与自动优化方向》杭州**（12-03 发布） | 1 年+ 经验即可，杭州 | JD 原文："**掌握模型友好型工具契约(Tool/MCP)与异常恢复循环设计，能清晰划分'模型语义决策'与'确定性代码护栏'的工程边界**" —— 这句正是本项目二十段收口的论文级表述 | 用"确定性代码护栏"系列（38 断言守卫）作为面试作品集；该 JD 还要求 Agent 评测基准 → guards 自测就是现成评测集 |

## 今日新增 CVE/安全叙事（可直接写进售前）

- **CVE-2026-142216**（gemini-mcp-tool ≤1.1.8，无修复版本）：`model` 参数拼 CLI → `--yolo` 自动批准主机命令执行。卖点句式：*"参数注入面在我们框架里是 RFP 攻击面 60 类中的独立一类，逐类有对照用例"*。
- **Alt MCP(T)/Peter 五连**（12-03，PoC 公开）：mcp-server-git **只读工具**也能触发 OS 命令执行；AWS API MCP **OAuth 受众不校验**。卖点句式：*"只读 ≠ 安全，授权面校验（audience）是 mcp-auth 独立模块"*。

## 用户赛道卖点（Java + Spring + AI 组合，本期 8 条）

1. **唯一在做的"会话级 tools/list 漂移"Java 守卫**：7 月 MCP 规范允许同会话换清单，全网讨论止于"要注意"，可运行的逐次比对守卫只有这份 38 断言 JDK17 零依赖实现。
2. **二十段式收口 = 现成的 MCP Standard 治理文档**：Kyriba 把 "MCP Standard" 写成岗位职责的那天，市场上没有第二份逐段对照攻击面的治理文档。
3. **"确定性代码护栏 vs 模型语义决策"正是阿里闲鱼 JD 原文**：守卫自测（26 攻击+8 对照+4 边界）就是 JD 要求的"评测基准与回归门禁"的现成作品。
4. **央企/部级智能体管理平台中标价锚点已更新**：158.96 万（五所）/ 130.675 万（深圳人民）/ 115.8 万（湖北工程）—— 联合体技术分包按 20–35% 治理面占比报价有真实锚。
5. **纯 JDK17 零依赖**：金融/政企内网可直接嵌入现有 Spring Boot 网关过滤器，不需要引入 Node/Python 运行时 —— 这是 Java 赛道对 Python 系 MCP 工具链的硬优势。
6. **工控级诚实标注习惯**：每期文档"不影响本框架/未接入主模块/报价非成交价"三条公开写 —— 对标 Kyriba "reviewed before every publication" 的治理语气。
7. **只读 ≠ 安全叙事有五连 CVE 背书**（12-03），mcp-auth 受众校验、mcp-governance 只读边界是现成回答。
8. **国际岗溢价**：Kyriba PLN 186–235k ≈ 34–43 万元人民币/年且职责与本项目逐条对位；monday.com 27/123 岗位要求 MCP —— 英文化 12 项验收清单即可投。

## 源清单（18）

VulnCheck advisory (theinjection.dev/i10x.ai 转载) · GitHub Advisory Database · eyeon.ai f/4261 f/4315 · intel.threadlinqs.com TL-2026-7454 · GBHackers · CyberPress · 中国政府采购网 t20261203_27810142 / t20261202_27796747 · 深圳市人民医院官网 SZCG2026001559 · 网易/云头条 · 眉山市彭山区中医医院 · thebench.jobs (Kyriba) · OpenNash (平安) · Alion (monday.com / 友邦资讯科技) · 面试马 (阿里闲鱼) · Metorial notes-field 研究 (12-02，上期承接) · agent-xray (上期承接) · CCGP 检索页 · IETF draft-sharif-mcps-secure-mcp-00（承接）

---

*诚实标注：招标/招募均为公开公告信息；标价/薪资为公告或统计口径，非我方成交价；岗位对位分析为"逐字映射"，不代表获得面试或录用；三期窗口（五所已定标）只作价格锚不作为跟进对象。*
