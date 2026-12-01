# 挣钱情报日报 · 2026-12-01（V1.85）

> 检索窗口：11-29 ~ 12-01 · 全部为公开可核信息；**报价均为挂牌价/参考区间，非成交价**；未点名 MCP 的招标仅作预算锚、不计入可投清单。

## 一、六个信号

| # | 信号 | 判读 |
| --- | --- | --- |
| 1 | ⭐⭐ **CVE-2026-48710「BadHost」**（Starlette <1.0.1，CVSS 6.5，11-30）：Host 头含 `?`/`#` 拼进 URL 再解析 → 路径鉴权被绕过；FastAPI/vLLM/LiteLLM 继承，MCP OAuth discovery 免鉴权端点被官方列为利用路径 | 「入口规范化」成为可独立售卖的审计项：网关怎么解析 Host，直接决定鉴权是否被绕过 |
| 2 | ⭐⭐ **CVE-2026-137189**（Jupyter MCP Server <2.1.3，CVSS 9.3，11-30）：管理路由信 caller 的 hostname 而非网络 peer → 远程改后端配置 | 「本地性由谁证明」是本期最强售前问句，对位所有把服务绑 loopback 就交付的集成商 |
| 3 | ⭐⭐ **CVE-2026-59822**（LiteLLM MCP，CISA **KEV / 在野**）：单字符 token `x` 建立完整认证会话；9.6% 公网部署用默认 key 或无鉴权 | 「非空 token ≠ 认证」坐实；治理层的 token 强度 + 主体绑定是可验收溢价点 |
| 4 | ⭐⭐ **CVE-2026-137188**（PinePaper MCP，12-01）：工具参数 URL 无过滤 + 重定向不重校 + NAT64 `64:ff9b:1::/48` 未当内网；修复=逐跳 `safeFetch` | 「逐跳重校」从建议变修复标配，可直接写进出站拉取类工具的验收条款 |
| 5 | ⭐⭐ **中国联通东莞分公司 JJRK 采购项目**（11-30，最高限价 **910 万元**，60 天交付，不划分标包）：面向液冷制造，AI 与工业数据中台部署智能排产/视觉质检/智能报工/参数推荐/数字人五类智能体，**经 MCP/RESTful 双向对接、决策回写 MOM** | ⭐ 本期最硬标：**逐字点名 MCP + 910 万 + 智能体编排底座**；命中 `mcp-registry`+`mcp-gateway`+`mcp-governance`，但要求法人资质/本地交付，宜联合体技术分包 |
| 6 | ⭐ **商飞智能技术 · AI 应用工程师**（上海浦东张江，3–5 万/月）：逐字「理解 MCP 的 Client/Server 模型与工具发现-调用-结果回传链路」「SSE/WebSocket 流式响应边界」「token 计费口径」+ 精通 Spring Cloud（Nacos/Sentinel/Seata）+ 5 年 Java | ⭐ 本期最精准 JD：**Java+Spring+MCP+SSE 边界** 全栈重合；其「判断 AI 生成代码在安全边界上的风险」正是本期守售卖点 |

## 二、招标 / 采购存量

| 项目 | 时间 | 与 MCP 的关系 | 动作 |
| --- | --- | --- | --- |
| 🆕 **中国联通东莞 JJRK 采购项目**（最高限价 910 万元） | 11-30 | **逐字「经 MCP/RESTful 双向对接、决策回写 MOM」+ 五类智能体 + 智能体编排底座** | ⭐ 最高优先：核资质（法人/本地交付/60 天工期），按「MCP 注册+网关治理+安全边界」准备联合体技术分包方案 |
| **兴业消费金融 AI 应用开发工具 ZHCG20261127080** | 11-27 存证 | 逐字「企业级 MCP、Skills、Rules、Spec、智能体」+ 沙箱 + 国产化 | 核实报名/截标；供应商征集调研非中标 |
| 中原银行企业级 AI 网关（DC-2026-05-29-249） | 存量活标 | 点名 AI 网关 + MCP 代理，14 个月服务期 | 备标，联合体 |
| 恒丰银行 AI 数字员工 / 北京农商 AI 银行 | 存量 | 未逐字点名 MCP | 仅作预算锚 |
| 广发四份预征集（13327 等） | 存量 | 需求侧信号 | ⛔ 预征集≠采购邀请；7 项资质不满足，只能联合体技术分包 |

## 三、点名 MCP 的岗位（11-29 ~ 12-01）

| 岗位 | 薪资 | 逐字命中点 |
| --- | --- | --- |
| 🆕 **商飞智能技术 · AI 应用工程师**（上海浦东张江） | **3–5 万/月** | 「MCP Client/Server 模型与工具发现-调用-结果回传链路」「SSE/WebSocket 边界」「token 计费口径」+ Spring Cloud 微服务治理 + 5 年 Java |
| 🆕 **成都新大瀚 · Agent 研发工程师**（上海，猎聘 A82139963，11-19 更新） | **30-50k·16薪** | 「**MCP + Skills** 企业级 MCP/Skill 建设」「沙箱隔离、代码安全扫描、企业数据安全治理」+ Java/Python/TS/Go |
| 🆕 **上海深度星能 · AI 应用全栈（智能体方向）**（猎聘 1986878091） | **20-30k·13薪** | 工具调用 Function Calling + 多智能体协作 + RAG；Python/Java/Go + NextJS/React |
| 🆕 **通芯人工智能 · AI 驱动开发（校招）**（猎聘 1986499315，北京海淀） | **20-27k·15薪** | 「MCP 协议、RunTime 驱动」「有 RAG/Multi-Agent/**MCP Server 相关项目经验（个人/开源/实习均可）**」「GitHub Star>50 尤佳」→ **开源仓库即作品集** |
| **杭州 · AI Agent 应用开发工程师** | **60-90k·15薪** | 「MCP / Function Calling 协议桥接」「审批与交互闭环」「可观测/可审计/可重放」 |

> **本期最精准对位**：商飞智能（Java+Spring Cloud+MCP+SSE 边界，逐字命中本期 CP1/CP3/CP4）与通芯校招（明确「开源 MCP Server 项目经验 + GitHub Star>50 尤佳」→ 本仓库可直接当作品集）。

## 四、价格锚（挂牌价，非成交价）

| 通道 | 数据 |
| --- | --- |
| 联通东莞 JJRK 最高限价 | **910 万元**（含税总价限价，60 天交付，不划分标包） |
| 商飞智能 AI 应用工程师 | 3–5 万/月（上海浦东，5 年 Java + Spring Cloud + MCP） |
| 猎聘 Agent 研发（上海） | 30-50k·16薪；AI 全栈 20-30k·13薪；杭州 AI Agent 60-90k·15薪 |
| Upwork GenAI 头部（11-29 存量） | $120–175/hr（$15k–27k/月）；AI consultant 中位 $35–60/hr |
| 交付定价（存量锚） | 生产级 agent $20K–60K；企业多智能体（RBAC+审计+合规护栏）$20K–75K+ |

## 五、Java + Spring + AI 的八条卖点

1. **入口规范化是独立采购项**：48710 证明「用了主流框架」不是安全论证，Host 头拼 URL 的方式直接决定鉴权是否被绕过。
2. **本地性不由声明决定**：137189 对位「绑 loopback 就交付」的集成商——本框架用网络 peer 证明本地，且本地≠管理权。
3. **语言对齐 + 栈对齐**：本框架核心依赖官方 Java SDK，与商飞智能「5 年 Java + Spring Cloud + Nacos/Sentinel/Seata」逐字一致。
4. **非空 token ≠ 认证**：59822（已在 KEV）坐实单字符 token 可建会话；本框架 token 强度 + 弱值黑名单 + 主体绑定是可验收增量。
5. **逐跳重校成修复标配**：137188 官方修复即 `safeFetch` 逐跳重校；本框架出站门覆盖环回/私网/元数据/CGNAT/ULA/NAT64 全地址族。
6. **声明不进允许分支**：X-Forwarded-Host/localhost 自述只进审计——与十七段式收口一脉相承。
7. **可现场跑的证据**：22 攻击 + 10 合法对照 + 36 断言，买方工程师可自己复现；旧基线漏 22/22。
8. **开源仓库即作品集**：通芯校招明确要「MCP Server 开源项目经验 + GitHub Star>50」，本仓库是可直接投的背书材料。

## 六、来源（16 条）

1. https://theagenttimes.com/agents/article/badhost-vulnerability-bypasses-authentication-across-our-mcp-879a13b7 （CVE-2026-48710 BadHost，11-30）
2. https://brandefense.io/knowledge-hub/vulnerabilities/cve-2026-137189 （Jupyter MCP CVE-2026-137189，CNA 11-30）
3. https://theagenttimes.com/agents/article/zero-click-rce-in-ai-coding-agents-threatens-our-entire-mcp--13831b18 （MCP STDIO 12+ CVE 类）
4. https://theagentictimes.org/vulnerabilities/pinepaper-mcp-server-fetched-internal-urls-without-checks （CVE-2026-137188，12-01）
5. https://community.benhalpern.com/kielltampubolon/mcp-servers-had-a-rough-48-hours-4-unauthenticated-cves-4oco （LiteLLM 59822 KEV / 4 unauth CVEs）
6. https://m.yfbzb.com/inviteBid/detail/20261130_652572032.html （中国联通东莞 JJRK，11-30，910 万）
7. https://www.quanzhi.com/job/6b0bb0823b4fa414dad44b81 （商飞智能 AI 应用工程师 3-5 万）
8. https://www.liepin.com/a/82139963.shtml （成都新大瀚 Agent 30-50k·16薪）
9. https://m.liepin.com/job/1986878091.shtml （上海深度星能 20-30k·13薪）
10. https://m.liepin.com/job/1986499315.shtml （通芯 AI 驱动校招 20-27k·15薪）
11. https://aibuildermarketplace.com/ai/model-context-protocol （104 家伙伴 MCP 现状，12-01 盘点）
12. https://mehulfanawala.com/blog/hotel-mcp-server （Dida/Archipelago 酒店 MCP，11-24~12-01）
13. https://developer.cloud.tencent.cn/mcp/server/11471 （腾讯位置服务 MCP Server，12-01）
14. https://www.upworkmrr.com/skills/Generative%20AI （Upwork GenAI 费率存量）
15. https://www.hqwc.cn/a/1200207.html （200+ 份 2026 JD 拆解，Agent 应用开发 20-40k·15薪）
16. https://m.liepin.com/job/1986684061.shtml 及存量 tagging （岚图等前序 JD）

## 七、诚实标注

- 中国联通东莞 JJRK 为**询比采购公告·最高限价 910 万**，非中标、非已签合同；资质/本地交付/60 天工期门槛须回采购平台核实，宜联合体技术分包；「经 MCP/RESTful 双向对接」为采购内容描述，非独立 MCP 子包。
- 商飞智能/成都新大瀚/深度星能/通芯 JD 均为公开挂牌薪资，非 offered；求职 JD 与「企业付费采购本项目」是两回事。
- 48710 影响 Starlette、137189 影响 Datalayer Jupyter MCP、59822 影响 LiteLLM、137188 影响 PinePaper npm 包——**均非本框架依赖，本框架核心是官方 Java SDK，不可混称直接影响**。
- 59822 已在 CISA KEV 且确认在野；其余 CVE 无在野确认信息、未入 KEV；修复版本须按厂商公告逐项复验，**升级不撤销已发生配置变更**。
- 酒店 MCP（Dida/Archipelago）100 万 arrivals 为 2027 愿景、非 AI 预订预测；价格多为「not stated」。
- 全部报价为公开挂牌价/参考区间，非成交价；MCP 工程极少是独立 title，MCP 是技能不是岗位。
