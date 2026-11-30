# 挣钱情报日报 · 2026-11-30（V1.84）

> 检索窗口：11-27 ~ 11-30 · 全部为公开可核信息；**报价均为挂牌价/参考区间，非成交价**。

## 一、六个信号

| # | 信号 | 判读 |
| --- | --- | --- |
| 1 | ⭐⭐ **CVE-2026-104850 / GHSA-6qxp-vccf-f47h**：官方 MCP **TypeScript** SDK High，11-29 修订、11-30 列关键厂商公告 | 「OAuth 客户端把凭据发给服务器挑的 AS」= **官方 SDK 也会错投**，治理层可独立售卖 |
| 2 | ⭐⭐ **兴业消费金融 AI 应用开发工具供应商征集 ZHCG20261127080**（11-27 存证）逐字写「支持**企业级 MCP**、Skills、Rules、Spec 和智能体」「支持接入沙箱环境」「兼容国产服务器/操作系统/中间件」 | **修正 11-29 判断**：该标**逐字点名 MCP**，且含沙箱+国产化，与本项目能力高度重合 |
| 3 | ⭐⭐ 授权规范落地：RFC 9728 PRM → RFC 8414/OIDC → **CIMD 推荐、DCR 弃用**；服务器必须验 `aud` 是自己；RFC 8707 resource | 「注册+路由官方给、治理留白」再次坐实 → 本项目定位=**治理增强层** |
| 4 | ⭐ Gregale 11-27 OAuth 2.1 实测：别的 resource token → **401**；缺 scope → **403**；合法 → 200，112MB 内存/368ms 首字节 | 现场验收有可复现标杆，不必自造话术 |
| 5 | ⭐ Upwork 11-29 数据：MCP 榜 Top10 月入 **$16k/$15k/$14k**，时薪 $15–100；GenAI 榜头部 **$175/$150/$120 per hour** | 费率分层明确：**Java+Spring+企业治理属于 $85–175 高价带** |
| 6 | ⭐ 交付定价：生产级 agent **$20K–60K**；企业多智能体（严格 RBAC + 审计 + 合规护栏）**$20K–75K+**；1 页规格可降报价 30–50% | 售前先交 1 页规格清单，再谈价 |

## 二、招标 / 采购存量

| 项目 | 时间 | 与 MCP 的关系 | 动作 |
| --- | --- | --- | --- |
| 🆕 **兴业消费金融 AI 应用开发工具 ZHCG20261127080** | 11-27 存证，上海实施 | **逐字「企业级 MCP、Skills、Rules、Spec、智能体」+ 沙箱 + 国产化 + 7×24/12 个月保修** | ⭐ 最高优先：按「企业级 MCP 注册中心 + 授权/受众治理 + 沙箱」准备应答，核实报名/截标 |
| 恒丰银行 AI 数字员工 | 11-27 | 存量，未逐字点名 MCP | 仅作预算锚 |
| 北京农商银行 AI 银行（含内容安全管控） | 存量 | 存量，未逐字点名 MCP | 仅作预算锚 |
| 中原银行 AI 网关 + MCP 代理 | 存量 | 点名 MCP | 备标 |
| 广发四份预征集（13327 等） | 存量 | 需求侧信号 | ⛔ 预征集≠采购邀请；7 项资质不满足，只能联合体技术分包 |

## 三、点名 MCP 的岗位（11-27 ~ 11-30）

| 岗位 | 薪资 | 逐字命中点 |
| --- | --- | --- |
| 🆕 **岚图汽车 · 大模型应用开发**（猎聘，HR 2h 前在线） | **25-40k·15薪** | 「Multi-Agent、Agentic Workflow、**MCP**」+「Java/Python/CPP」+「**SpringAI**」+ Agent Tracing |
| 🆕 **上海 · Agent 研发工程师**（猎聘 A82139963） | **30-50k·16薪** | 「Sandbox」「**MCP + Skills**」「Memory」+「沙箱隔离、代码安全扫描、企业数据安全治理」 |
| **杭州 · AI Agent 应用开发工程师** | **60-90k·15薪** | 「MCP / Function Calling 协议桥接」「审批与交互闭环」「可观测/可审计/可重放」 |
| **小米 · 高级 AI 系统开发 A18742**（11-28 刷新） | 25-30k | 「Agent 工作流编排…工具调用（MCP 协议）」+ Java/Spring/SpringBoot |
| 🆕 **海盐 · AI 应用工程师**（11-30 11:44 刷新） | 8-15k | 「SpringBoot + Docker + **MCP** + RAG」 |

> **本期最精准对位**：岚图（Java + SpringAI + MCP + 可观测）与上海 30-50k·16薪（沙箱 + MCP/Skills + 安全治理）——本期交付的 OAuth 受众面清单可直接写进这两岗的应答。

## 四、价格锚（挂牌价，非成交价）

| 通道 | 数据 |
| --- | --- |
| Upwork MCP Top10（11-29 更新） | 月入 $16k/$15k/$14k/$12k/$10k；时薪 $15–100；Top Rated Plus 为主 |
| Upwork GenAI 头部 | $175/hr（$27k/月）、$150/hr（$24k/月）、$120/hr（$15k/月） |
| AI consultant 市场 | $35–60/hr 中位；专家 $75–100+；ML 专家 $50–200/hr |
| 工作室 / 项目 | 单工作流 $10K–30K；生产 agent $20K–60K；企业多智能体 $20K–75K+ |
| Clutch | 多数 AI 开发公司 $25–49/hr；美加 $50–99/hr；常见项目 $10K–49,999 |

## 五、Java + Spring + AI 的八条卖点

1. **官方 SDK 也会错投**：104850/115563 说明「用了官方 SDK」不是安全论证，治理层是独立采购项。
2. **语言对齐**：本框架核心依赖官方 **Java** SDK，与岚图/小米/中邮消费金融的 Java/SpringAI 栈逐字一致。
3. **受众独立定级**：`aud` 含本资源 + RFC 8707，兄弟资源 token 直接 401，有 Gregale 实测标杆。
4. **持有证明**：DPoP/mTLS 绑定 + sub 对调用方，比 Bearer 多一道可验收控制。
5. **声明不进允许分支**：consent/readOnlyHint/scope 声明只进审计——与十六段式收口一脉相承。
6. **可现场跑的证据**：22 攻击 + 10 合法对照 + 36 断言，买方工程师可自己复现。
7. **信创对齐**：兴业消费金融逐字要国产服务器/OS/中间件，Spring Boot 栈可落地。
8. **治理增强层定位**：官方给注册/路由/发现，本项目补授权/受众/审计，不重复造轮子。

## 六、来源（20 条）

1. https://www.sechot.net/brief （11-30 关键公告）
2. https://github.com/modelcontextprotocol/typescript-sdk/security/advisories/GHSA-6qxp-vccf-f47h
3. https://theworldofai.org/ai-news/cwes/CWE-345/
4. https://avd.aliyun.com/detail?id=AVD-2026-138026
5. https://avd.aliyun.com/detail?id=AVD-2026-138029
6. https://www.enigma-global.com/preview/cve/21101103
7. https://threataft.com/articles/mcp-server-cve-cluster-ai-toolchain
8. http://zsdodo.com/computingCenter/14645.html （兴业消费金融）
9. https://dev.to/hpoyrazk/host-a-typescript-mcp-server-with-oauth-21-... （Gregale 11-27 实测）
10. http://www.mtrt.cn/news/1613 （MCP 授权框架调研）
11. https://pristren.com/blog/mcp-security-authentication-guide
12. https://m.liepin.com/job/1986684061.shtml （岚图）
13. https://www.liepin.com/a/82139963.shtml （上海 Agent 30-50k·16薪）
14. https://m.liepin.com/a/82228209.shtml （杭州 60-90k）
15. https://www.jrzp.com/jianzhi3926174.shtml （小米 A18742）
16. https://www.hyzpw.net/position/88817.html （海盐）
17. https://www.upworkmrr.com/skills/Model%20Context%20Protocol%20(MCP)
18. https://www.upworkmrr.com/skills/Generative%20AI
19. https://www.kumohq.co/blog/how-much-does-an-ai-consultant-cost-2026
20. https://dev.to/so_mo_912916eaad5389ead0a/hire-ai-agent-developers-in-2026-real-rates-budgets-vetting-51ob

## 七、诚实标注

- 兴业消费金融为**供应商征集调研公告**，非中标、非已签合同；截标/报名截止须回平台核实。
- 恒丰/北京农商等未逐字点名 MCP，仅作预算锚，**不计入可投清单**。
- 广发预征集≠采购邀请；7 项资质不满足，只能联合体技术分包。
- Upwork/Clutch/工作室价格为挂牌价或平台统计，非本项目成交价。
- 104850 影响 TS SDK、115563 影响 Python SDK；**本框架依赖 Java SDK，不可混称直接影响**。
