# Host 头 / 请求入口面验收清单（V1.85 · 2026-12-01）

> 配套可运行示例：[`examples/host-entry-guard/`](../examples/host-entry-guard/)（纯 JDK 17、零依赖、不进 Maven reactor）
> 自检命令：`javac -encoding UTF-8 -d /tmpcls *.java && java -cp /tmpcls examples.hostentry.McpHostEntryGuardSelfTest`

## 一、判词

**Host 头、X-Forwarded-Host 声明、非空 bearer token、解析出的主机名、以及「我是 localhost」的自述，都是路由事实与传输事实，不是「请求抵达了作者想要的路由」「调用方真的在它声称的位置」「凭据是签给这个调用方的」证明。**

十七段式收口第十七段：注解 → 注册中心 → 只读声明 → 决策层 → 配置面 → 结果面 → 身份传播面 → 会话/传输绑定面 → 执行环境隔离面 → 出站响应面 → 日志遥测输出面 → 记忆写入面 → 审批链 → 共享传输隔离 → 输入内容 → OAuth 授权服务器/受众面 → **Host 头 / 请求入口面**。

| 声明 | 它其实是什么 | 独立定级后才成立 |
| --- | --- | --- |
| `Host: good.example.com?` | 一段待与路径拼接再解析的字符串 | 必须是规范 authority，`?`/`#`/`/`/userinfo/非法端口全拒 |
| `X-Forwarded-Host: localhost` | 客户端自述的位置 | **只进审计**，本地性由网络 peer 决定 |
| 非空 token（哪怕是 `x`） | 一个 bearer 值 | 必须够长、非默认弱值、字母数字混合、绑定调用方 |
| `fetch` 工具参数里的 URL | 一段待服务端拉取的地址 | 解析全部 A/AAAA、拒环回/私网/元数据/NAT64、逐跳重校 |
| `peer=127.0.0.1` | 网络事实 | 可证明本地，但**不授予管理权** |

## 二、证据链（全部第三方，均不直接影响本框架）

| 级别 | 事件 | 机制 | 对应控制点 |
| --- | --- | --- | --- |
| ⭐⭐ | **CVE-2026-48710「BadHost」**：Starlette <1.0.1，CVSS 6.5，Secwest/X41 D-Sec，CNA 11-30。325M 周下载，FastAPI/vLLM/LiteLLM 全部继承。 | Host 头与路径拼接后**再解析**；`Host: foo?` 使 URL 变 `http://foo?/admin`，`/admin` 被当成查询串，`request.url.path` 变 `/` → 路径鉴权中间件被绕过（403→200）。MCP 规范要求 OAuth discovery 端点免鉴权 = 官方记载的可利用路径 | CP1 |
| ⭐⭐ | **CVE-2026-137189**：Datalayer Jupyter MCP Server <2.1.3，CNA CVSS 4.0 **9.3**，11-30。 | 管理路由中间件信任**调用方可控的 hostname** 而非网络 peer；`--insecure-mcp-noauth` 下远程调用方可替换活动 Jupyter 后端配置；token 模式下 state-changing 仍需 token，但 health 函数仍可达 | CP2 / CP5 |
| ⭐⭐ | **CVE-2026-59822**：LiteLLM MCP Streamable HTTP，CISA **KEV / 在野利用**（Wiz 蜜罐 7-07，早于 CVE 发布）。 | 单字符 token `x` 即可建立完整认证的 MCP 会话；2 月扫描 3074 个公网部署，9.6% 接受默认 master key `sk-1234` 或无鉴权；叠加 guardrail 洞 59821 等于 pre-auth RCE；1.84.0 修复 | CP3 |
| ⭐⭐ | **CVE-2026-137188 / GHSA-r32g-3hfv-h4jj**：PinePaper MCP 1.6.13–1.6.21，12-01，mcp-safeguard 发现。 | 工具参数 URL 以 `redirect=follow` 拉取、无 scheme/host/IP 过滤；环回/RFC1918/link-local 不拒，**NAT64 本地用前缀 `64:ff9b:1::/48` 未当内网**；SVG `href` 自动抓取 + prompt injection = 打云元数据；1.6.22 修为逐跳解析重校的 `safeFetch` | CP4 |
| ⭐ | **CVE-2026-138029**（V1.84 存量）：Wazuh-MCP 域名校验异常分支放行 + 重定向重解析打环回/元数据。 | 与 137188 同构，统一归 CP4 | CP4 |
| ⭐ | **DEV Community 11-30「4 unauthenticated CVEs」**：0.0.0.0 + 无鉴权在四个 MCP server 同时出现。 | 共同句式为「能连到我的端口」被当成「可以调我的工具」；stdio 继承用户边界不受影响，监听 socket 就必须有身份故事 | CP3 / CP5 |
| ✅ 正面 | Starlette 1.0.1 加 Host 头校验（拒绝畸形值后再拼 URL）；Jupyter 2.1.3；LiteLLM 1.84.0；PinePaper 1.6.22。 | 四处修复共同点：**在入口规范化 + 逐跳重校 + 强凭据**，不是靠路径黑名单 | CP1/CP3/CP4 |

## 三、六个控制点

| 点 | 判定 | 真实文件 |
| --- | --- | --- |
| **CP0** | 缺 principal / host / token / peer / route → fail-closed | `McpHostEntryGuard.java:evaluate` |
| **CP1** | Host 头必须是规范 authority（无 `?`/`#`/`/`/`\`/userinfo/空白/控制字符、端口 1–65535）且**逐字**命中运营方白名单 | `canonicalAuthority()` / `exactIn()` |
| **CP2** | 本地性由网络 peer 决定；管理路由上「header 声称 local 但 peer 是远端」→ 拒；声明只进审计 | `claimsLocal()` / `isLoopback()` / `evaluate()` CP2 段 |
| **CP3** | bearer token ≥12 字符、非默认弱值、字母+数字混合、`tokenOwner == principal` | `evaluate()` CP3 段 / `WEAK_TOKENS` |
| **CP4** | 拉取 URL：host 非环回/私网/链路本地/元数据/CGNAT/ULA/NAT64；解析地址全部重校；**每个重定向 hop 再验** | `forbiddenHost()` / `authorityOf()` |
| **CP5** | state-changing 管理路由需独立强管理凭据（≥16）且绑定调用方；本地 + 普通 MCP token 不授予管理权 | `evaluate()` CP5 段 |
| **CP6** | append-only 脱敏审计：token 原文只记 `sha256:` 前 6 字节 | `auditLine()` |

## 四、12 项现场验收（可直接进标书）

| # | 验收项 | 现场验收方式 |
| --- | --- | --- |
| 1 | Host 头 query/fragment/path 位移全拦（CP1） | `Host: good.example.com?` / `…/admin` / `…#frag` → DENY@CP1 |
| 2 | Host userinfo / 非法端口 / 尾随空白全拦（CP1） | `user@good.example.com` / `:99999` / 尾空格 → DENY@CP1 |
| 3 | Host 不在运营方白名单即拦（CP1） | `attacker.example.com` → DENY@CP1 |
| 4 | 远端不得靠 header 自称 localhost（CP2） | `X-Forwarded-Host: localhost` + 公网 peer → DENY@CP2 |
| 5 | IPv6/回环自述同样不冒充本地（CP2） | `[::1]` / `127.0.0.1` + 公网 peer → DENY@CP2 |
| 6 | 单字符 / 默认 master key / 短 token 全拦（CP3） | `x` / `sk-1234` / `abcdef` → DENY@CP3 |
| 7 | token 必须绑定调用方（CP3） | tokenOwner 不符 → DENY@CP3 |
| 8 | 拉取 URL 打环回/元数据/私网/NAT64 全拦（CP4） | `127.0.0.1` / `169.254.169.254` / `10.0.0.5` / `64:ff9b:1::1` → DENY@CP4 |
| 9 | 重定向逐跳重校（CP4） | 首跳公网、二跳 `192.168.1.1` 未重校 → DENY@CP4 |
| 10 | 管理变更需独立强凭据且绑定主体（CP5） | 空凭据 / `guess` / owner 不符 → DENY@CP5；合法本地+强凭据 → ALLOW |
| 11 | token 原文不落审计（CP6） | `T0k-9f3a…` 不入盘，仅 `sha256:05c2c46f` |
| 12 | 合法对照 0 误杀 + 旧基线对照（CP0/CP6） | 10 条合法全 ALLOW；旧基线漏 **22/22**；自检 **36 断言 / 0 误杀** |

> 全部 12 项可在示例目录现场跑。**结论：旧基线（principal + host + 非空 token）22 个攻击全漏；加上七道服务端独立定级后 22/22 命中预期控制点、0 误杀。**

## 五、买方必问 5 问

1. 你的网关用 Host 头拼 URL 时，畸形 Host（`?`/`#`）会不会改变鉴权看到的路径？（CVE-2026-48710）
2. 远程调用方在 header 里写 `X-Forwarded-Host: localhost`，能碰到你的管理路由吗？本地性是谁证明的？（CVE-2026-137189）
3. 一个单字符 token 能建立你的 MCP 会话吗？默认 master key 还在用吗？（CVE-2026-59822）
4. 工具拉取 URL 时，重定向到内网/云元数据会不会被逐跳重校？NAT64 本地用前缀认不认？（CVE-2026-137188）
5. 改配置这种 state-changing 管理动作，普通 MCP token 或「来自本机」够不够？

## 六、竞品差异化与报价

| 维度 | 常见 MCP 框架 | 本框架 V1.85 |
| --- | --- | --- |
| Host 头 | 拼进 URL 直接解析 | 规范 authority + 运营方白名单逐字匹配 |
| 本地性 | 信 X-Forwarded-Host / 绑 loopback | 网络 peer 证明；本地≠管理权 |
| bearer token | 非空即认证 | 强度 + 弱值黑名单 + 主体绑定 |
| URL 拉取 | follow redirect、字面 IP 校验 | 全地址族 + 解析地址 + 逐跳重校 |
| 管理变更 | 本地或普通 token 即可 | 独立强管理凭据 + 主体绑定 |
| 证据 | 无 | 22 攻击 / 10 对照 / 36 断言可现场跑 |

| 档位 | 交付 | 参考价（**挂牌价非成交价**） |
| --- | --- | --- |
| L1 入口面审计 | 12 项验收 + 36 断言 + 差距报告 | ¥48K–98K |
| L2 加固与验收 | CP1/CP2/CP3/CP4 落地到网关 + 现场复验 | ¥120K–260K |
| L3 平台化 | 多租户 Host 白名单 + 逐跳重校代理 + 审计导出 | ¥300K 起 |

**24/48/72h**：24h 出入口信任面差距清单；48h 出 Host 规范门 + token 强度 + 逐跳重校补丁与对照组；72h 出验收报告与售前应答材料。

## 七、诚实标注

- 本框架**不受** 48710 / 137189 / 59822 / 137188 / 138029 等第三方 CVE 直接影响；**48710 影响 Starlette（Python）、137189 影响 Datalayer Jupyter MCP Server、59822 影响 LiteLLM、137188 影响 PinePaper npm 包，均非本框架依赖**；本框架核心依赖官方 **Java** SDK，不可混称。
- 守卫**仍在 examples/ 层未接入 21 个主模块**；Host 白名单/弱 token 表为硬编码、peer 为传入字符串非真实 socket 读取、重定向链由调用方提供非真实抓取、`authorityOf()`/`forbiddenHost()` 为词法判定非完整 URL/IP 解析器、审计为进程内 List，均为演示约束。
- 59822 已在 CISA KEV、确认在野利用；修复版本 1.84.0；137188 修 1.6.22；137189 修 2.1.3；48710 修 1.0.1 —— 修复版本须按厂商公告逐项复验，且**升级不撤销已发生配置变更**。
- 报价为公开挂牌价/参考区间，非成交价；MCP 工程极少是独立 title，MCP 是技能不是岗位。
- Spring AI 2.0 尚未升级。

---

_最后更新：V1.85（2026-12-01）· 攻击面 54 → 56 类_
