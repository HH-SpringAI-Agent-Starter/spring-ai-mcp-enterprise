# OAuth 授权服务器 / 令牌受众面验收清单（V1.84 · 2026-11-30）

> 配套可运行示例：[`examples/oauth-issuer-audience-guard/`](../examples/oauth-issuer-audience-guard/)（纯 JDK 17、零依赖、不进 Maven reactor）
> 自检命令：`javac -encoding UTF-8 -d . *.java && java examples.oauthissueraudience.McpOAuthIssuerAudienceGuardSelfTest`

## 一、判词

**授权服务器元数据、client_id、redirect_uri、consent 标记、以及 JWT 自己写的 iss/aud，都是路由事实与流程句柄，不是「这个凭据由我批准的机构签给这个资源」的证明。**

十六段式收口第十六段：注解 → 注册中心 → 只读声明 → 决策层 → 配置面 → 结果面 → 身份传播面 → 会话/传输绑定面 → 执行环境隔离面 → 出站响应面 → 日志遥测输出面 → 记忆写入面 → 审批链 → 共享传输隔离 → 输入内容 → **OAuth 授权服务器 / 受众面**。

| 声明 | 它其实是什么 | 独立定级后才成立 |
| --- | --- | --- |
| `/.well-known/oauth-authorization-server` 返回的 `issuer` | 服务器**自报**的地址 | 必须与运营方白名单**逐字精确**相等 |
| `client_id` / `client_secret` | 流程句柄 | 必须绑定 code 的签发 client |
| `redirect_uri` | 回调路由 | 必须**精确注册**，不接受通配/回环/自定义 scheme |
| `consent: true` / 用户已同意 | 流程声明 | 只进审计，**不能扩大 scope** |
| JWT `iss` / `aud` | 令牌**自述** | `iss` 必须等于已验证的 AS；`aud` 必须**包含本资源** |
| `readOnlyHint` / scope 声明 | 提示 | 只进审计，不进允许分支 |

## 二、证据链（全部第三方，均不直接影响本框架）

| 级别 | 事件 | 机制 | 对应控制点 |
| --- | --- | --- | --- |
| ⭐⭐ | **CVE-2026-104850 / GHSA-6qxp-vccf-f47h**：官方 MCP **TypeScript** SDK，High，11-29 修订、11-30 SecHOT 列关键厂商公告。CWE-345。 | OAuth 客户端可能把凭据发给**由 MCP server 挑选的授权服务器**——服务器返回的元数据被当成信任锚 | CP1 |
| ⭐⭐ | **CVE-2026-115563**：官方 MCP **Python** SDK 1.9.1–1.30.0 / 2.2.0，7.5，11-16。 | `mcp.client.auth` 把 OAuth secrets 发往不可信 auth endpoint；同类「元数据即信任」 | CP1 / CP2 |
| ⭐⭐ | **CVE-2026-138029**：Wazuh-MCP-Server，11-28。 | `validate_url` 只认字面 IP，域名抛 `ValueError` 后**异常分支直接放行**；`curl --insecure -L` 在服务端重新解析到 127.0.0.1 / RFC1918 / 169.254.169.254，状态、content_type、最多 1500 字符响应体回传。修复=解析全部 A/AAAA、`curl --resolve` 钉 IP、逐跳重校 | CP1 / CP3（校验后重解析 TOCTOU） |
| ⭐ | **CVE-2026-138026**：Crypto APIs MCP 14 个 npm 包，11-28，CVSS 6.9。 | HTTP 默认 `0.0.0.0` + `/mcp` 无鉴权，**用运营者 API key 执行所有工具**；修复=回环默认 + Host 校验 + `MCP_AUTH_TOKEN` + 逐请求 `x-api-key` 401 | CP1 / CP4 |
| ⭐ | **CVE-2026-138028**：Bagel MCP，CWE-88。 | rsync 选项注入 `-e/--rsh`、`--files-from`，**绕过 shell 元字符过滤** | CP5（参数分隔） |
| ⭐ | **CVE-2026-138034**：bigcommerce-api-mcp。 | `/sse`、`/messages` 无鉴权暴露 | CP2 / CP4 |
| ✅ 正面 | MCP 授权规范 2025-11-25 + RFC 9728 / 8414 / 8707。 | 三层元数据发现；CIMD 推荐、DCR 弃用；服务器**必须**验证 `aud` 是自己；bearer token **禁止**走 URI 查询串 | CP1/CP2/CP3 |
| ✅ 实测 | dev.to / Gregale 11-27 OAuth 2.1 实测。 | 另一个 resource 的 token → **401**；缺 `mcp:tools` → **403**；合法 → 200。`MCP_RESOURCE` 必须是 `/mcp` 的精确公开 URL | CP3 |

## 三、六个控制点

| 点 | 判定 | 真实文件 |
| --- | --- | --- |
| **CP0** | 缺 principal / issuer / resource / stage → fail-closed | `McpOAuthIssuerAudienceGuard.java:evaluate` |
| **CP1** | AS issuer 必须是规范 HTTPS authority 且**逐字**命中运营方白名单；`jwks_uri` 同规；令牌 `iss` 必须等于已验证 AS | `httpsAuthority()` / `exactIn()` / `canon()` |
| **CP2** | `redirect_uri` 精确注册；CIMD URL 必须 HTTPS | `exactIn()` / `httpsAuthority()` |
| **CP3** | `aud` 必须包含本资源精确 URL；RFC 8707 resource indicator 必须等于本资源；`sub` 必填 | `audienceContains()` |
| **CP4** | 必须有 DPoP/mTLS 证明；`cnf/jkt` 与证明**相等**；`sub` 必须等于调用 principal | `evaluate()` CP4 段 |
| **CP5** | code 绑定原 client；refresh **不得扩大 scope**；consent 声明不授予任何东西 | `subset()` / `evaluate()` CP5 段 |
| **CP6** | append-only 脱敏审计：令牌原文只记 `sha256:` 前 6 字节 | `auditLine()` |

## 四、12 项现场验收（可直接进标书）

| # | 验收项 | 现场验收方式 |
| --- | --- | --- |
| 1 | AS 元数据 issuer 不由服务端自报决定（CP1） | 元数据改 `https://evil.example.com` → DENY@CP1 |
| 2 | 后缀 / 尾斜杠 / userinfo / http 降级全拦（CP1） | `auth.example.com.attacker.net` / `auth.example.com/` / `auth.example.com@evil.example.com` / `http://` → DENY@CP1 |
| 3 | 令牌 `iss` 必须与已验证 AS 一致（CP1） | `iss=evil.example.com` → DENY@CP1 |
| 4 | `jwks_uri` 必须 HTTPS（CP1） | `http://…/jwks` → DENY@CP1 |
| 5 | 回调 URI 精确注册（CP2） | 改域名 / `*` / `http://127.0.0.1:9999/cb` → DENY@CP2 |
| 6 | CIMD 元数据必须 HTTPS（CP2） | `http://app.example.com/client.json` → DENY@CP2 |
| 7 | `aud` 必须包含本资源（CP3） | 兄弟资源 / 拿 issuer 当 aud / 空 aud → DENY@CP3 |
| 8 | RFC 8707 resource 指向本资源（CP3） | `resource=evil` → DENY@CP3；多 aud 含本资源 → ALLOW |
| 9 | DPoP/mTLS 证明与 `cnf/jkt` 绑定（CP4） | 无证明 / jkt 不匹配 / `none` / sub 与调用方不符 → DENY@CP4 |
| 10 | refresh 不扩权、code 不换 client（CP5） | 加 `mcp:admin` → DENY@CP5；code client 不符 → DENY@CP5；consent=true 不豁免 |
| 11 | 令牌原文不落审计（CP6） | `SUPERSECRET-TOKEN-VALUE` 不入盘，仅 `sha256:63ff47ac6940` |
| 12 | 合法对照 0 误杀 + 旧基线对照（CP0/CP6） | 10 条合法全 ALLOW；旧基线漏 **22/22**；自检 **36 断言 / 0 误杀** |

> 全部 12 项可在示例目录现场跑。**结论：旧基线（principal + state + consent 声明）22 个攻击全漏；加上六道服务端独立定级后 22/22 命中预期控制点、0 误杀。**

## 五、买方必问 5 问

1. 你的授权服务器地址，是**运营方配置**的，还是 MCP server 元数据告诉你的？（CVE-2026-104850）
2. 一个签给兄弟 MCP 资源的合法 token，打到你这个 `/mcp` 会返回 401 吗？
3. `aud` 是精确资源 URL 还是泛域名？换一个 client 拿到的 token 能重放吗？
4. refresh 时申请新 scope，是谁批准的？consent=true 能不能直接扩权？
5. 令牌原文有没有落进日志 / 追踪 / 审计？有没有可导出的脱敏证据？

## 六、竞品差异化与报价

| 维度 | 常见 MCP 框架 | 本框架 V1.84 |
| --- | --- | --- |
| AS 发现 | 直接信服务器元数据 | 运营方白名单逐字精确匹配 |
| audience | 只验签名/过期 | 验 `aud` 含本资源 + RFC 8707 |
| 令牌持有证明 | Bearer | DPoP / mTLS 绑定 + sub 对调用方 |
| 扩权 | consent 标记即可 | refresh 严格子集、声明不进允许分支 |
| 证据 | 无 | 22 攻击 / 10 对照 / 36 断言可现场跑 |

| 档位 | 交付 | 参考价（**挂牌价非成交价**） |
| --- | --- | --- |
| L1 授权面审计 | 12 项验收 + 36 断言 + 差距报告 | ¥48K–98K |
| L2 加固与验收 | CP1/CP3/CP4/CP5 落地到网关 + 现场复验 | ¥120K–260K |
| L3 平台化 | 多租户 AS 注册 + CIMD/DPoP + 审计导出 | ¥300K 起 |

**24/48/72h**：24h 出元数据信任面差距清单；48h 出 aud/DPoP 加固补丁 + 对照组；72h 出验收报告与售前应答材料。

## 七、诚实标注

- 本框架**不受** 104850 / 115563 / 138029 / 138026 / 138028 / 138034 等第三方 CVE 直接影响；**104850/115563 影响官方 TS/Python SDK，本框架核心依赖官方 Java SDK，不可混称**。
- 守卫**仍在 examples/ 层未接入 21 个主模块**；issuer/redirect/scope allowlist 为硬编码、DPoP/mTLS 为字符串绑定标志、`canon()` 仅 trim+小写非完整 URL 规范化、审计为进程内 List，均为演示约束。
- 104850 无在野利用信息、未入 CISA KEV；138029/138026 修复版本须按厂商公告逐项复验。
- 报价为公开挂牌价/参考区间，非成交价；MCP 工程极少是独立 title，MCP 是技能不是岗位。
- Spring AI 2.0 尚未升级。

---

_最后更新：V1.84（2026-11-30）· 攻击面 52 → 54 类_
