# 你的 MCP Server 验了 token，但验的是「谁发的、发给谁」吗？（Java 实战）

> 掘金 / CSDN 投稿稿 · 2026-11-30 · 配套仓库：`spring-ai-mcp-enterprise` V1.84

## 开头：一个 401 的问题

11 月 29 日，官方 MCP TypeScript SDK 的高危公告 **CVE-2026-104850 / GHSA-6qxp-vccf-f47h** 被更新：**OAuth 客户端可能把凭据发送给由 MCP server 挑选的授权服务器**。同一类问题在 Python SDK 上叫 **CVE-2026-115563**（7.5 分）。

很多团队的第一反应是「我们验了 JWT 签名，没问题」。但签名只能证明**这段话没被改**，不能证明：

- 签发方是**你批准的**那个授权服务器；
- 这个 token 是**签给你这个 MCP 资源**的，不是签给兄弟服务的；
- 拿着 token 的人，就是 token 里写的那个人；
- refresh 时申请的 scope，是**原来就批准过的**。

四个问题，一个都没被「验签名」回答。

## 一、声明不是信任锚（Java 骨架 · CP1）

最常见的错：**把 MCP server 返回的授权服务器元数据当成配置**。

```java
// ❌ 错：服务器返回的 issuer 直接成为信任锚
String issuer = asMetadata.getString("issuer");   // CVE-2026-104850 的形态

// ✅ 对：运营方白名单逐字精确匹配，声明只进审计
if (!httpsAuthority(issuer) || !exactIn(issuer, operatorAllowedIssuers)
        || !canon(issuer).equals(canon(operatorExpectedIssuer))) {
    return deny("CP1", "AS issuer is not the operator-approved authorization server");
}
if (!canon(tokenIssuer).equals(canon(issuer))) {
    return deny("CP1", "token iss does not match the validated AS issuer");
}
audit("declared-issuer=" + issuer);   // 声明只进审计，不进允许分支
```

注意 `canon()` 只做 trim + 小写，**不去尾斜杠、不去 userinfo、不去 `..`**。否则 `https://auth.example.com/` 和 `https://auth.example.com@evil.example.com` 会被归一化成同一个东西——那是把攻击面归一化掉了。

## 二、aud 必须包含本资源（Java 骨架 · CP3 / CP4）

MCP 授权规范要求服务器验证 token **专门为自己签发**。RFC 8707 的 `resource` 参数就是干这个的。

```java
// CP3：多 aud 里含本资源即可，但必须精确
if (!audienceContains(token.getAudience(), expectedResource)) {
    return deny("CP3", "token aud does not contain this resource");
}
if (resourceIndicator != null
        && !canon(resourceIndicator).equals(canon(expectedResource))) {
    return deny("CP3", "RFC 8707 resource indicator points elsewhere");
}

// CP4：Bearer 是可重放的。证明必须存在且/bindings 相等
if (proof == Proof.NONE || tokenBinding == null
        || !canon(tokenBinding).equals(canon(proofBinding))) {
    return deny("CP4", "no matching DPoP/mTLS proof");
}
if (!canon(tokenSubject).equals(canon(callerPrincipal))) {
    return deny("CP4", "token subject does not match the calling principal");
}
```

Gregale 11-27 的实测给出了验收标准：别的 resource 的 token → **401**；缺 `mcp:tools` → **403**；合法 → 200。别自己造话术，照这个测。

## 三、consent=true 不是授权（Java 骨架 · CP5）

```java
// ❌ 用户点了同意，就可以扩 scope —— 声明进了允许分支
if (consentDeclared) grant(requestedScopes);

// ✅ refresh 只能是已授予 scope 的子集
if (!subset(requestedScopes, grantedScopes)) {
    return deny("CP5", "refresh widens scope; consent declaration grants nothing");
}
// 授权码必须绑定原 client
if (!canon(codeClientId).equals(canon(clientId))) {
    return deny("CP5", "authorization code is bound to a different client");
}
```

一句话：**同意标记是流程事实，不是权限来源**。

## 四、对照组方法论：只写顺风测试会选错方案

本期守卫写了 **22 个攻击 + 10 个合法对照 + 4 个边界断言**，并用旧基线（principal + state + consent 声明）跑同一组攻击：

| 组 | 结果 |
| --- | --- |
| 攻击 22 条 | **22/22 命中预期控制点**（CP1×7 / CP2×4 / CP3×4 / CP4×4 / CP5×3） |
| 合法对照 10 条 | **10/10 ALLOW，0 误杀**（含多 aud、降权 refresh、mTLS、无 CIMD、consent=false） |
| 边界 4 条 | 审计脱敏 / 空请求 fail-closed / 子集顺序无关 / 缺信任锚 → 全过 |
| 旧基线 | **漏 22/22** |

开发中断言抓到过两类经典坑（本期在写码阶段规避）：

1. **常量与比对不同归一化**：常量用原始拼写、比对走 `canon()`，合法工具被误判提权——常量也必须存归一化形式。
2. **前置门抢走攻击**：把 CP1 放太前，CP2 的回调攻击会被 CP1 拦成「不可达分支」，测试假绿。本期每个攻击都断言**命中预期 CP**，而不是只看 DENY。

## 五、9 条落地清单

1. ✅ 授权服务器地址来自运营方配置，不来自 MCP server 元数据。
2. ✅ issuer / jwks_uri / CIMD URL 必须是规范 HTTPS，逐字匹配白名单。
3. ✅ 尾斜杠、后缀混淆、userinfo、`..`、http 降级全部拒绝。
4. ✅ redirect_uri 精确注册，禁通配、禁回环任意端口、禁自定义 scheme。
5. ✅ 验 `aud` 含本资源精确 URL；多 aud 也必须含。
6. ✅ RFC 8707 resource indicator 与 `aud` 一致。
7. ✅ DPoP/mTLS 证明与 `cnf/jkt` 绑定，`sub` 对调用方。
8. ✅ refresh 严格子集；code 绑定原 client；consent 只进审计。
9. ✅ 令牌原文不落日志/审计，只记 `sha256:` 前缀。

## 结尾

十六段式收口走到第十六段，判词始终没变：**声明、元数据、提示、句柄都不是安全边界**。官方 SDK 也会错投，所以这件事不能靠「我们用了官方库」结案。

完整守卫和自检在 `examples/oauth-issuer-audience-guard/`，纯 JDK 17、零依赖，欢迎拿去跑对照。

---

_⚠️ 本示例未接入 21 个主模块；allowlist 硬编码、绑定为字符串标志、审计为进程内 List，均为演示约束。104850/115563 影响官方 TS/Python SDK，本框架依赖 Java SDK，不可混称直接影响。_
