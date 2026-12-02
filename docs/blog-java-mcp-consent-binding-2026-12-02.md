# 你批过的 MCP 配置，都可能不是你批的那份：同意指纹不是安全边界（附 Java 判定骨架）

> 发布日期：2026-12-02｜适用：掘金 / CSDN / 公众号｜标签：MCP、Java、Spring AI、Agent 安全、企业私有化

## 引子：一次发五个 CVE，全是「批过的配置」惹的祸

2026 年 12 月 1 日，AWS 发了一份公告（2026-206-AWS），一次性给 Language Servers for AWS（就是 Amazon Q Developer 几个 IDE 插件底下的运行时，npm 包 `@aws/lsp-codewhisperer`）报了五个 CVE，统一在 1.81.0 修复，**官方明确说没有 workaround**。

五个洞长这样：

- **137931**：同意指纹（consent fingerprint）漏算了合并进启动配置的部分环境变量和 header。改个 env，就能在开发者机器上跑任意代码，还不会重新弹同意。
- **137932**：同意检查接受「配置指纹匹配 **或** workspace 匹配」——注意是「或」。于是改同一工作区的配置、或者把一份批准过的带相对命令的配置拷到另一个工作区，就能复用旧批准。
- **137933**：code review 工具把 agent 给的文件路径直接拼进 shell 命令，没中和特殊字符。工作区里放点构造内容，用户甚至不用请求 review，命令就以他的权限执行了。
- **137934**：工作区边界检查不解析符号链接，一条软链就能让只读命令读到工作区外面。
- **137935**：工作区内的软链指向一个还不存在外部目标，边界检查把它当成区内路径；agent 通过它建文件，就写到外面去了。

它们有一个共同的根：**把「我批过」这个记号，当成了「眼前这份就是我批过的那份」的证明**。这就是本文要讲的东西——同意指纹不是安全边界。

## 一、先明确：声明和事实的区别

| 你以为的 | 实际是 |
| --- | --- |
| 指纹对上了 = 配置没变 | 指纹可能只 hash 了 command，env/header 改了它不知道 |
| 指纹对上或者 workspace 对上就放行 | OR 判据意味着改配置也能复用旧批准 |
| 这个批准号有效 = 这次启动合法 | 批准号是一次性流程句柄，能被重放 |
| 路径在 workspace 里 | 那条路径是软链，真实目标在 `/etc` |
| 目标文件还不存在，写不出去 | 悬空软链的写入正好落在工作的边界之外 |

一句话：**批准记号是流程句柄，不是批准内容本身。**

## 二、六道门：把「批准」重新验证一遍

我们的参考实现是一个纯 JDK 17、零依赖的守卫（`McpConsentBindingGuard`），六道控制点：

### CP1 — 指纹必须覆盖全部影响执行的字段

```java
// 指纹覆盖的字段集：少一个都不行
private static final Set<String> REQUIRED_SCOPE = Set.of(
        "command", "args", "env", "headers");

Set<String> covered = new HashSet<>();
for (String f : request.scopeFields) covered.add(canon(f));
for (String f : REQUIRED_SCOPE) {
    if (!covered.contains(canon(f))) {
        return deny("CP1", "consent fingerprint omits executable field: " + f);
    }
}
```

对应 137931。只 hash command 的「同意指纹」，等于给 env 注入留了后门。

### CP2 — AND，不是 OR

```java
boolean fpMatch  = request.fingerprint.equals(request.approvedFingerprint);
boolean wsMatch  = canonicalPath(request.workspace)
                       .equals(canonicalPath(request.approvedWorkspace));
if (!fpMatch || !wsMatch) {
    return deny("CP2", "consent requires BOTH fingerprint and workspace match");
}
```

对应 137932。`||` 改成 `&&`，一个字符的差别，堵住「拷配置复用批准」。

### CP3 — 批准号单次消费 + 绑定配置

```java
if (request.approvalConsumed) {
    return deny("CP3", "approval handle already consumed");
}
if (!request.approvalId.equals(request.approvedApprovalId)) {
    return deny("CP3", "approval handle replayed against a different config");
}
```

批准句柄用一次就作废，且必须和当初批准时的配置绑定。

### CP4 — 命令 allowlist + agent 路径中和

```java
if (!request.allowedCommands.contains(canon(request.command))) {
    return deny("CP4", "command not on operator allowlist");
}
if (hasShellMeta(request.filePathArg)) { // ; ` $() | & > < \ ...
    return deny("CP4", "agent-supplied path contains shell metacharacters");
}
```

对应 137933。agent 给的路径是**数据**，不是可以拼进 shell 的片段。

### CP5 — 按解析后的真实目标判定

```java
String effective = blank(request.symlinkResolvedTarget)
        ? request.targetPath : request.symlinkResolvedTarget;
String target = canonicalPath(effective);
if (!isInside(canonicalPath(request.approvedWorkspace), target)) {
    return deny("CP5", "resolved target outside approved workspace "
                       + "(existence is not authorization)");
}
```

对应 137934/137935。注意那句 `existence is not authorization`——目标文件存不存在，跟有没有权限写它，是两回事。悬空软链按解析目标定级。

### CP6 — append-only 脱敏审计

完整指纹只记 `sha256:` 前缀，秘密值记 `***`。审计是回放判定的唯一证据，不是配置项。

## 三、对照组：只写顺风测试会选错方案

我们写了 19 条攻击 + 6 条合法对照 + 4 条边界断言，自检结果：

```
PASS=31 FAIL=0 | attacks=19 controls=6 boundary=4 legacyMiss=17/17
SELFTEST OK
```

关键点有两个：

1. **每条攻击断言命中的控制点**。如果只看「DENY 了就算过」，就可能是一条攻击被前面的门误打误撞拦下，真正的洞其实没堵。我们的测试要求 attack 必须命中预期 CP。
2. **6 条合法对照必须 0 误杀**。包括：合法点号文件名、规范化后的 workspace、区内悬空软链（目标存在与否都要对）、换一个 allowlist 内命令。守卫只拦该拦的。

旧基线（「server 名 + 任意指纹 + 任意批准号」）会漏掉 17/17 条攻击——这就是大多数团队今天的同意检查水平。

## 四、落地清单（9 条）

1. 盘点所有 MCP server 的同意指纹，确认覆盖了 command/args/env/headers 全字段。
2. 把同意匹配的 OR 改成 AND：指纹与工作区必须同时匹配。
3. 批准号改成单次消费 + 配置绑定，禁止跨配置重放。
4. 所有 agent 提供的路径，进 shell 前中和元字符 + 命令 allowlist。
5. 工作区边界检查改用解析后的真实路径（`Path.toRealPath()`），别用词法前缀。
6. 悬空软链按目标定级：目标在工作区外，即便不存在也拒。
7. 每次同意/拒绝都写 append-only 审计，指纹与秘密脱敏。
8. 升级 Language Servers for AWS 到 1.81.0 / npm 0.0.130，并**重启 IDE**核对运行时版本（插件版本号看不出来）。
9. 把上面 12 项验收做成 CI 用例，每次改同意逻辑都跑一遍。

## 结语

注解、注册中心、只读声明、决策层、配置面、结果面、身份传播、会话绑定、执行环境、出站响应、日志出口、记忆写入、审批链、共享传输、输入内容、OAuth 受众、Host 入口——这是前十七段。第十八段是**批准绑定面**：连「我批过」这件事，都要重新验证它到底批了什么。

护栏能劝，门能挡。发信不改门，补丁不清毒，批准号不是批准内容。

> 参考实现：`examples/consent-binding-guard/`（纯 JDK 17，零依赖，不进 Maven reactor，非生产组件）。本框架核心依赖官方 MCP **Java** SDK，本文 CVE 均发生在第三方运行时，不受直接影响，不可混称。
