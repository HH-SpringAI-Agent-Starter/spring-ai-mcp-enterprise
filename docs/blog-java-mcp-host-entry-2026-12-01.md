# 一个问号就能绕过鉴权：MCP 网关的 Host 头入口面，为什么「非空 token」根本不够

> 掘金 / CSDN 投稿稿 · 2026-12-01 · 配套可运行示例 `examples/host-entry-guard/`（纯 JDK 17，零依赖）

## 开头：三件事，同一个句式

11 月底到 12 月初，四个漏洞几乎同时落地：

- **CVE-2026-48710「BadHost」**（Starlette <1.0.1，CVSS 6.5）：`Host: foo?` 让 `http://foo/admin` 被重新解析成 `http://foo?/admin`，`/admin` 变成查询串，`request.url.path` 返回 `/` —— **路径鉴权中间件直接放行**。
- **CVE-2026-137189**（Jupyter MCP Server，CVSS 9.3）：管理路由用调用方传来的 hostname 判断「你是不是本机」，远程请求写个 `localhost` 就能换掉后端配置。
- **CVE-2026-59822**（LiteLLM MCP，已进 CISA KEV、在野利用）：**单字符 token `x` 就能建立一个完整认证的 MCP 会话**。
- **CVE-2026-137188**（PinePaper MCP，12-01）：工具拉取参数里的 URL，不校验 scheme/host/IP，重定向不逐跳重校，连 NAT64 的 `64:ff9b:1::/48` 本地用前缀都没当内网 —— 一次 prompt injection 就能读云元数据。

把它们放在一起看，是同一个句式：**把「能连到我的端口」当成了「可以调用我的工具」，把「请求里写了什么」当成了「请求是什么」。**

对做 MCP Server 的 Java 工程师来说，这不是 Python 生态的笑话 —— 只要你的网关把 Host 头拼进 URL、把 X-Forwarded-Host 当本地证明、把非空 token 当认证、把工具参数 URL 直接 `fetch`，这些句式就是你的生产事故。

## 一、Host 头不是身份，是一段待解析的字符串

BadHost 的根因特别朴素：URL 是由 `Host` 头 + 路径**拼接后再解析**的。拼的时候 host 是一段字符串，解析的时候 `?` `#` `/` 突然有了语法含义。于是：

```
Host: foo?        →  http://foo?/admin   →  path 变 "/"      →  鉴权绕过
Host: foo/admin   →  http://foo/admin/x  →  path 被改写      →  鉴权绕过
```

防御不是「过滤问号」，而是**把 Host 头当 authority 做正向文法校验**：它只能是一个规范 host[:port]，不含 `?` `#` `/` `\` `@`、空白或控制字符，端口在 1–65535，并且逐字命中运营方白名单。

```java
// CP1: Host 头规范 authority + 运营方白名单（BadHost 防御骨架）
static boolean canonicalAuthority(String h) {
    if (h == null || h.trim().isEmpty()) return false;
    for (int i = 0; i < h.length(); i++) {
        char c = h.charAt(i);
        if (c == '?' || c == '#' || c == '/' || c == '\\' || c == '@'
                || c == ' ' || c == '\t' || c < 0x20 || c == 0x7f) return false;
    }
    int colon = h.lastIndexOf(':');
    if (colon >= 0) {                       // host:port 端口必须合法
        String port = h.substring(colon + 1);
        for (int i = 0; i < port.length(); i++)
            if (!Character.isDigit(port.charAt(i))) return false;
        int p = Integer.parseInt(port);
        if (p < 1 || p > 65535) return false;
    }
    return true;
}

Verdict check(String host, Set<String> allowlist) {
    if (!canonicalAuthority(host)) return deny("CP1", "BadHost grammar");
    if (!allowlist.contains(host.toLowerCase())) return deny("CP1", "off allowlist");
    return allow("CP1");
}
```

关键词是**正向匹配**：先定义「什么是合法的 authority」，其余全拒。黑名单式「过滤几个危险字符」永远追不上新的分隔符。

## 二、本地性由网络 peer 证明，不由 header 自述

CVE-2026-137189 最值得抄进售前问答的一点是：管理界面用 `Host` / `X-Forwarded-Host` 判断「调用方是不是本机」。但 header 是调用方写的，网络对端 IP 是内核给的 —— 后者才是事实。

```java
// CP2: 本地性是网络事实；header 声明只进审计，不进允许分支
boolean claimLocal = claimsLocal(claimedHostname) || claimsLocal(hostHeader);
boolean peerLocal  = isLoopback(peerAddress);   // 来自 socket，非 header
if (isAdminRoute(route) && claimLocal && !peerLocal) {
    return deny("CP2", "spoofed locality: header says local, peer is remote");
}
// 注意：peerLocal 为真也只说明「本机」，不授予管理权 —— 见第四节
```

这里有个反直觉但对的地方：**「来自本机」不等于「有管理权」**。很多集成商把管理端点绑到 127.0.0.1 就交付了，但本机上任何一个被 prompt injection 驱动的进程都能打它。所以本地性只解决「远程冒充本机」，管理权要另发凭据。

## 三、非空 token 不是认证

LiteLLM 那个洞之所以进 KEV，是因为它太常见了：只要 token 字段非空就建会话，于是 `Authorization: Bearer x` 就够。Wiz 扫到 9.6% 的公网部署还在用默认 key `sk-1234` 或干脆无鉴权。

最小可用的 token 判定应该是四条合取：

```java
// CP3: 强度 + 弱值黑名单 + 主体绑定
if (token.length() < 12 || WEAK_TOKENS.contains(token.toLowerCase())) return deny("CP3", "weak token");
if (!hasLetter(token) || !hasDigit(token))                            return deny("CP3", "low entropy");
if (!tokenOwner.equalsIgnoreCase(principal))                          return deny("CP3", "wrong subject");
```

注意这依然是**判定骨架不是完整方案**：生产里 token 要由你信任的 AS 签发、验签名/`iss`/`aud`/过期（见 V1.84 的 OAuth 受众面守卫），这里只做「进入你的网关之后的第一道独立定级」。

## 四、拉取 URL：逐跳重校已成为官方修复标配

PinePaper 的官方修复是 `safeFetch`：每一跳重定向都重新解析并校验目标 IP。这背后的教训是 **check-then-use 的 TOCTOU**：你在入口校验了 URL，DNS 可以在下一跳把域名解析到 `169.254.169.254`；你过滤了 IPv4 私网，`64:ff9b:1::/48` 这个 NAT64 本地用前缀可以把内网 IPv4 映射成看起来「公网」的 IPv6。

```java
// CP4: 全地址族 + 解析地址 + 逐跳重校
if (forbiddenHost(authorityOf(fetchUrl)))              return deny("CP4", "forbidden host");
for (String ip : resolvedAddresses)                    // 解析出的所有 A/AAAA
    if (forbiddenHost(ip)) return deny("CP4", "internal address");
for (String hop : redirectChain)                       // 每个重定向 hop 再验
    if (forbiddenHost(hop)) return deny("CP4", "unrevalidated redirect");
```

`forbiddenHost()` 要覆盖：环回 127/8、`::1`、RFC1918、链路本地 169.254/16（含云元数据）、CGNAT 100.64/10、ULA fc00::/7、链路本地 fe80::/10、站点本地 fec0::/10，以及 NAT64 的 `64:ff9b:1::/48` 与 well-known `64:ff9b::/96`。

## 五、对照组：只写顺风测试会让你选错方案

这套守卫配套的自检里有 22 个攻击 + 10 个合法对照 + 4 个边界断言，跑法是：

```
javac -encoding UTF-8 -d /tmpcls *.java
java -cp /tmpcls examples.hostentry.McpHostEntryGuardSelfTest
# ATTACK 22/22 / CONTROL 10/10 0 误杀 / BOUNDARY 4/4 / LEGACY missed 22/22 / TOTAL 36 passed
```

其中 `LEGACY missed 22/22` 是关键：旧基线（principal + host + 非空 token 就算通过）会漏掉全部 22 个攻击。**没有对照组，你根本不知道自己加的这道门是不是只是把顺风用例放得更宽。**

合法对照里故意放了带 `?` 查询串的公网 URL、大小写混合的 Host、带符号的长 token、真正的本机 + 强管理凭据 —— 这些必须全 ALLOW。一个会把合法请求也拦掉的守卫，和没有守卫一样糟。

## 六、九条落地清单（可直接贴进验收单）

1. Host 头按规范 authority 正向校验，非法字符与非法端口全拒。
2. Host / 白名单逐字比对，不做后缀、通配、userinfo 模糊匹配。
3. 本地性由 socket peer 判定，X-Forwarded-Host 只进审计。
4. 本地 ≠ 管理权；state-changing 管理动作另发强凭据并绑定主体。
5. bearer token ≥12 字符、非默认弱值、字母数字混合、绑定调用方。
6. token 由可信 AS 签发，验 `iss`/`aud`/过期（见 OAuth 受众面守卫）。
7. 拉取 URL 覆盖全地址族，含 NAT64 本地用 `64:ff9b:1::/48`。
8. 解析出的所有 A/AAAA 与每个重定向 hop 都逐跳重校。
9. 审计只记 token 哈希前 6 字节，声明类字段单独标记「仅审计」。

## 结尾：规范定义「怎么连」，不定义「谁能动」

这一组漏洞里最扎心的一条评论来自 OX Security 的 MCP STDIO 研究：**当三家协议守护者把零点击 RCE 归类为「符合规范的行为」，等于宣布配置完整性是别人的问题。**

MCP 规范告诉你消息怎么传、工具怎么发现，但它不会替你决定：这个 Host 头可不可信、这个 token 够不够强、这个重定向该不该跟。这些是网关自己的责任，也是能独立验收、独立报价的那一层。

框架地址：`https://github.com/HH-SpringAI-Agent-Starter/spring-ai-mcp-enterprise`（Apache 2.0，Java + Spring + AI 企业级 MCP Server 框架）。
