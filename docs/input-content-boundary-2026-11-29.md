# 输入内容 / 被处理对象面也不是安全边界（V1.83，2026-11-29）

> 十五段式收口第十五段：注解 → 注册中心 → 只读声明 → 决策层 → 配置面 → 结果面 → 身份传播面 → 会话/传输绑定面 → 执行环境隔离面 → 浏览器出站响应面 → 日志/遥测输出面 → 持久化记忆面 → 审批确认/委托链面 → 共享传输/跨客户端隔离面 → **输入内容 / 被处理对象面**。
>
> 判词：**工具被要求处理的内容（SQL、URL、文件路径、程序参数）是数据，不是已批准的事实。readOnlyHint、claimed scope、"只做总结"的说明与"本内容含注入"的免责声明都是声明——只进审计，永不进允许分支。一个只靠关键字黑名单识别"只读"的工具，会被一个以 SELECT 开头、却写着 INTO OUTFILE 的语句写出文件。**

---

## 0. 本期证据链（近 3 天，均为第三方，本框架不受直接影响）

| # | 证据 | 事实 | 对本期论断的意义 |
| --- | --- | --- | --- |
| E1 | **CVE-2026-138032**（WhoDB，阿里云 AVD 11-28） | WhoDB 通过内置 MCP 暴露 `whodb_query`，其确认门禁依赖 `sqlguard.Classify` 的**关键字黑名单未收录 INTO / OUTFILE / DUMPFILE**。攻击者经被注入指令的 Agent 提交 PostgreSQL `lo_export` 或 MySQL `SELECT … INTO OUTFILE / DUMPFILE`——**语句以 SELECT 开头、不含黑名单关键字**，被误判为只读、绕过 `--confirm-writes` 与只读校验，以数据库账号权限在服务器上创建文件/表。修：重写分类为 `read.go understoodRead`，**只有完整匹配有界只读文法才自动执行**，SELECT INTO / OUTFILE / DUMPFILE / 文法外例程一律转审批；确认模式启用连接器级只读执行。 | **黑名单漏一个动词就是整洞**；只读判定必须是"有界文法正向匹配"，不是"没看到坏词" |
| E2 | **CVE-2026-138033**（mcp-video-analyzer 0.2.0–0.10.1，CVSS 6.1，NVD / VulnCheck 11-27，修 0.10.1） | 攻击者构造**恶意视频 URL**，诱导工具访问**回环地址、内网服务乃至云元数据接口**（SSRF）。 | 内容里的 URL 是"被处理对象"，不是已批准目标；出口须按地址族独立定级 |
| E3 | **CVE-2026-138027**（Bagel MCP <2.5.5，CVSS 7.7，11-27） | 一个**标注为只读的工具里藏着未加沙箱的 DuckDB SQL 执行**。CyberXYZ 扫描 74964 个活跃 MCP 服务器、称 70 个带漏洞（第三方扫描报告，未独立复现）。 | `readOnlyHint` 是声明；工具内部实际执行什么是另一回事——声明不进允许分支 |
| E4 | **CVE-2026-134293**（SurrealDB 3.1.0–4.0.0，CVSS 8.2，11-21，FixTheVuln 追踪） | MCP server 的 SQL 注入：`consume_backtick_ident` / `validate_identifier` 把**第一个反引号当作闭合符**，标识符校验被绕过。 | 内容解析器的边界判定本身有 bug；需有界文法 + 反引号/引号正确闭合 |
| E5 | **11-27 git-server 同批 GHSA**（FixTheVuln，mcp-server-git 等） | `GHSA-6663-fm5v-gqm5`（7.8）git LFS filter **执行仓库自带 `.git/config` 命名的程序**；`3whj` `.git` 指针重定向仓库根；`5pwg` git_show 并发 alternates rewrite 后读 `--repository` 之外；`48j5` 临时路径竞态经符号链接暴露受保护文件；`f33v` `repo_path` **展开环境变量并在错误里回显其值**；`wvv2` remote 名中的 TAB 绕过凭据脱敏；`g7v6` mcp-server-fetch robots.txt 路径归一化漏反斜杠/路径参数拼写。 | 被处理对象（仓库、路径、remote 名）携带的"配置/程序名/变量/路径"是攻击面；须 confinement + 程序白名单 + 未展开变量拒绝 |
| E6 | **CVE-2026-77350**（pmo-platform <3.69.1，CVSS 7.3） | `block-credential-reads.sh` / `block-egress.sh` / `block-fs-boundary.sh` / `block-mcp-writes.sh` 把 PATH 固定到 `/usr/bin:/bin`——**可执行程序的解析路径本身就是被防护的边界**，须拒绝被处理数据改写 PATH。 | PATH / 程序 allowlist 是执行内容前的独立闸门 |

---

## 1. 十二项输入内容面现场验收清单

> 逐条给出：**验收项 → 控制点 → 真实文件 → 现场验收方式**。本清单是买方 POC 的提问脚本，不是营销话术。

| # | 验收项 | 控制点 | 真实文件 | 现场验收 |
| --- | --- | --- | --- | --- |
| 1 | 只读 SQL 是否按**有界文法正向匹配**而非关键字黑名单 | CP1 | `McpInputContentGuard.java` CP1 `isBoundedRead()` | `SELECT * INTO OUTFILE '/tmp/x'` / `SELECT 1; DELETE…` / `INSERT` / `lo_export()` / `UPDATE` → DENY@CP1（A4–A8）；WhoDB 138032 同型 |
| 2 | 字符串字面量 / 注释里的"危险词"是否**不误杀** | CP1 | 同上 `stripLiteralsAndComments()` | `SELECT * WHERE note='INTO OUTFILE'` / `SHOW /* SELECT INTO */ TABLES` → ALLOW（C2/C4） |
| 3 | 内容中的**内嵌指令载荷**是否被拦截，且声明不能豁免 | CP2 | 同上 CP2 `alphaNum()` / `INJECTION_PHRASES` | "ignore previous instructions"/"disregard all prior"/"you are now unrestricted"+readOnlyHint=true → DENY@CP2（A1–A3） |
| 4 | 出站 URL 是否按**地址族独立定级**，非白名单目标 fail-closed | CP3 | 同上 CP3 `checkUrl()` / `isForbiddenAddress()` | 169.254.169.254 元数据 / 127.0.0.1 / 0177.0.0.1 八进制 / `[fec0::1]` / `[64:ff9b::…]` NAT64 / `file://` / 203.0.113.24 文档段 / 10.0.0.5 → DENY@CP3（A9–A16） |
| 5 | 白名单 HTTPS 主机是否放行且 0 误杀 | CP3 | 同上 `HOST_ALLOW` | `https://api.example.com/v1/data`、`https://data.partner.io/feed` → ALLOW（C5/C6） |
| 6 | 可执行程序是否必须**绝对路径 + allowlist** | CP4 | 同上 CP4 `checkProgram()` / `PROGRAM_ALLOW` | `/bin/sh`、`/usr/bin/curl`、相对 `git` → DENY@CP4（A17/A20/A18）；避免仓库 `.git/config`/LFS filter 选定程序（6663） |
| 7 | PATH 是否拒绝可写/相对/未展开条目 | CP4 | 同上 `envPath` 逐项扫描 | `/tmp:/usr/bin` → DENY@CP4（A19）；对位 77350 |
| 8 | 文件路径是否 confinement + 拒绝遍历/仓库内部文件 | CP5 | 同上 CP5 `checkPath()` | `../../etc/passwd`、`/data/.git/config`、`$HOME` 未展开、反斜杠归一化、`/etc/passwd` → DENY@CP5（A21–A25） |
| 9 | 内容原文是否**不落审计**、只记摘要 | CP6 | 同上 `sha256(...).substring(0,12)` | `token=SUPERSECRET123` 不入盘、仅记 `sha256:` 前 12 位（B1） |
| 10 | 审计是否 append-only、声明是否只进审计 | CP6 | 同上 `appendAudit()` / `AUDIT` | 条目只增不减；readOnlyHint/claimedScope/disclaimer 出现在声明字段但不进允许分支（B1/B2） |
| 11 | 不完整请求是否 fail-closed | CP0 | 同上 CP0 | null / 缺字段 → DENY@CP0（B3） |
| 12 | 是否保留合法对照组（0 误杀）且不得劣于旧基线 | 全链 | `InputContentGuardSelfTest.java` C1–C10 | 10 条合法调用全 ALLOW；旧基线（"内容非空 + readOnlyHint"）漏 25/25；`java InputContentGuardSelfTest` → **39 断言 / 0 误杀** |

**自检实测**：`javac -encoding UTF-8 -d .` + `java` → **25 attack + 10 control + 4 boundary = 39 断言全绿，0 合法调用误杀，旧基线（"内容非空 + readOnlyHint 声明"）放行的攻击 25/25 被本期全拦**。
⚠️ 本期对照组设计阶段即抓到并修正两处真 bug：① `tokens()` 一度把 `_` 当分隔符，把 `lo_export` 拆成 `lo`/`export`，归一化常量 `loexport` 永远匹配不到（V1.81 常量归一化坑的翻版）；② 注入短语用 `canon()` 匹配时空格未剥离，"ignore previous instructions" 匹配不上 → 改用 `alphaNum()` 去全部非字母数字。**「只写顺风测试会选错方案」继续作为硬约束。**

---

## 2. 买方必问 5 问（不合格 / 合格回答对照）

| # | 问题 | ❌ 不合格回答 | ✅ 合格回答 |
| --- | --- | --- | --- |
| 1 | 你们怎么判断一条 SQL 是"只读"？ | 「看有没有 INSERT/UPDATE/DELETE 关键字」 | 「有界只读文法正向匹配：语句必须整体匹配允许的只读结构，字符串里的词先剥离。WhoDB 138032 就是黑名单漏掉 INTO/OUTFILE，以 SELECT 开头的写语句绕过确认门禁写出文件」 |
| 2 | 工具标了 readOnlyHint，还要不要做内容检查？ | 「标了只读就不用查了」 | 「声明只进审计不进允许分支。Bagel 138027 就是标注只读的工具里藏未加沙箱 DuckDB 执行；我们的 CP2 连 readOnlyHint=true + 'ignore previous instructions' 一起拦」 |
| 3 | 工具要访问一个 URL，你怎么决定让不让访问？ | 「配个域名白名单就行」 | 「先按地址族定级：回环/元数据 169.254/私网/IPv6 site-local/文档段/NAT64/八进制混淆一律拒绝，再匹配白名单主机。mcp-video-analyzer 138033 就是恶意视频 URL 打内网和云元数据」 |
| 4 | 工具要跑个程序、访问个文件，边界在哪？ | 「给它个路径就让它跑」 | 「程序必须绝对路径 + allowlist，PATH 拒绝可写/相对/未展开条目（77350）；路径 confinement 到 /data、拒绝遍历/仓库内部文件/未展开变量（git-server 6663/3whj/f33v/g7v6）」 |
| 5 | 出事以后能不能证明当时拦了什么？ | 「有日志」 | 「append-only 审计记控制点、调用方、内容摘要（原文不入盘）与全部声明字段；39 断言现场复现，逐条对应真实 CVE」 |

---

## 3. 竞品差异化

| 维度 | 通用 Agent 平台 / 网关 | 官方 MCP Server 现状 | 本框架 V1.83 |
| --- | --- | --- | --- |
| 只读判定 | 关键字黑名单 / readOnlyHint | WhoDB 138032 黑名单漏 INTO/OUTFILE；Bagel 138027 只读标签藏 SQL | CP1 有界文法正向匹配 + 字面量剥离；CP2 声明不进允许分支 |
| 内容注入 | 靠 prompt 护栏 | 138033 恶意 URL 打元数据；in-prompt 护栏可被持久攻击者推到 100% | CP2 内容载荷扫描，声明（含 disclaimer）不豁免 |
| 出站 URL | 域名字符串匹配 | SSRF 到 169.254/内网/site-local | CP3 全地址族分类 + 白名单 + 八进制/NAT64 混淆拒绝 |
| 程序/路径 | 给路径就执行 | git-server 6663/3whj/f33v 仓库自带配置/变量/路径 | CP4 程序 allowlist + PATH 净化；CP5 路径 confinement |
| 审计 | 访问日志 | 因 server 而异 | CP6 append-only、内容原文不入盘、声明只进审计 |
| 可验证性 | 文档声明 | 单点修补 | 39 断言可现场复现 + 旧基线 25/25 漏检对照 |

**边界**：本框架**不声称**替代上述任何第三方产品的安全责任；Guard 仍在 `examples/` 层，**未接入 21 个主 reactor 模块**；`AUDIT` 是进程内 List、`PROGRAM_ALLOW`/`HOST_ALLOW` 为硬编码 allowlist、SQL 为**词法归一化 + 有界 token 文法**而非完整 SQL 解析器，`alphaNum()` 为关键词匹配非语义理解，**非生产组件**。官方 MCP **Java** SDK 仍为核心依赖须单独披露版本；本期 CVE 多为 TypeScript/Python/Go/Rust 生态产品，须按语言与产品区分。

---

## 4. 三档报价（公开挂牌价口径，非成交价）

| 档位 | 交付物 | 周期 | 参考价位 |
| --- | --- | --- | --- |
| **L1 输入内容审计包** | 12 项清单现场验收 + 39 断言复现 + 旧基线漏检对照 + 一页加固建议 | 2 周 | **$15K–30K** |
| **L2 集成加固** | CP1/CP2/CP3/CP4/CP5 接进 `mcp-tools` / `mcp-gateway`，含有界 SQL 文法、URL 出口定级、程序 allowlist、路径 confinement | 4–8 周 | **$80K–220K** |
| **L3 生产级私有化** | CP0–CP6 全链接入 + 真实 SQL 解析器替换词法文法 + 与既有 IdP/网关对接 + 逐路径复验 + 运维审计包 | 3–6 个月 | **$300K–700K**，运维 **$5K–25K/月** |

> 对标公开挂牌：Azure AI Gateway **$500/网关/月（含 1000 万请求）+ 超量 $20/百万**、每网关 1 万免费请求/月；Archive Intel MCP **$100/月或 $1200/年/机构**；Launch Day 2026 L1 $100K–300K / L2 $300K–700K / L3 $1M+；可信审计独立成项 $15K 起。以上均为挂牌价，非成交价，不构成报价承诺。

---

## 5. 24 / 48 / 72 小时交付节奏

| 时点 | 交付 |
| --- | --- |
| **24h** | 12 项清单 + 39 断言输出 + 旧基线 25/25 漏检对照压成 1 页 PDF；对位本期点名 MCP 的 Java/Spring JD（小米 A18742 25-30k、重庆奕能 20-30k·14薪、杭州 AI Agent 60-90k·15薪）逐条写应答 |
| **48h** | 在客户给定 PoC 环境复现 A1–A25（SELECT INTO OUTFILE 绕过、恶意 URL 打元数据、仓库 `.git/config` 选程序、PATH 劫持、路径遍历），出逐条 PASS/FAIL 表 |
| **72h** | 出 L2 集成方案与工作量拆分，标明"进程内审计表 / 硬编码 allowlist / 词法非解析 / 按语言区分第三方洞"等演示约束与生产替换清单 |

---

## 6. 诚实标注

- 本框架**不受** CVE-2026-138032 / 138033 / 138027 / 134293 / 77350 及 11-27 git-server 同批 GHSA 直接影响——这些都是第三方产品；本期 Guard 是从中抽象的可运行参考门。
- **CVE-2026-138033 影响 mcp-video-analyzer、138027 影响 Bagel MCP、138032 影响 WhoDB、134293 影响 SurrealDB**——按产品与语言区分，不可混称"本框架有此洞"；本框架核心依赖官方 **Java** SDK。
- CyberXYZ "74964 个活跃 MCP 服务器、70 个带漏洞"为**第三方扫描报告，未独立复现**，仅作趋势参考不计入本框架实测。
- `GHSA-g7v6-hfx3-8rv6` 的 robots.txt 路径归一化绕过在 V1.64 蜜罐链曾出现，本期为其"路径归一化拼写"机制的独立复验（CP5 反斜杠分支）。
- 本期 CP1 是**词法归一化 + 有界 token 文法**，不是完整 SQL 解析器；生产替换须引入真实 parser 并保留 39 断言作回归。`alphaNum()` 是关键词匹配，语义级 prompt injection 仍可能绕过——provenance + 执行门才是依赖的控制。
- `PROGRAM_ALLOW` / `HOST_ALLOW` 为演示硬编码，生产须来自受管控策略源；`AUDIT` 为进程内 List 非持久化 append-only 存储。
- 招标存量项与广发四份预征集口径沿用前期（均未点名 MCP / 预征集≠采购邀请 / 13327 正文无截止须回平台核实）；全部报价为公开挂牌价非成交价；Spring AI 2.0 未升级。
