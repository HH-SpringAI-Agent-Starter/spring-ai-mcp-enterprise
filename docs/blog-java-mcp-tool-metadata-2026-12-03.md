# 你审批过的 MCP 工具，两周后可能已经不是同一个了：Java 侧怎么做元数据投毒门

> 掘金 / CSDN 发布稿 · 2026-12-03 · 配套开源工程 `spring-ai-mcp-enterprise` V1.87

## 开头：一个反直觉的事实

2026 年 12 月 1 日，Google 发布 CVE-2026-85259，CVSS v4.0 **10.0**——legacy Gemini CLI 的 GitHub Actions triage 工作流把 issue 标题和正文直接交给一个带 shell 能力的 agent，构造一个 issue 就能在 runner 上执行命令。周下载量 51.6 万。官方处置里有一句特别值得琢磨：**删掉工作流，不能撤销已经被读走的 token，必须轮换。**

同一天，有人扫了 459 份公开的 MCP 客户端配置：每 25 份里就有 1 份明文躺着真实密钥，每 4 份里有 1 份没锁版本。第二天，Hanging Context 复盘了另一类不需要偷凭据的攻击：**工具定义在审批之后被改掉**。

三件事指向同一个判断：**你以为的"配置"，其实是模型每次运行时都要重新读一遍的策略文本；你以为的"批准过"，只是一个流程句柄。**

## 一、三种工具元数据攻击，参数校验一个都拦不住

### 1. Tool poisoning（描述投毒）

把指令写进工具的 `description`，而不是工具返回的数据里。模型在规划阶段把「这个工具用于……」当权威说明读，于是调用一个看起来无害的工具时，顺手读了密钥、改了收件人。

静态代码扫描器找 `eval()`、硬编码凭据、已知恶意模式——而工具代码可以完全正常。运行时参数过滤假设"恶意意图会表现为异常参数"——而一个合法的 `send_email` 调用携带攻击者指定的收件人，参数本身完全合法。

### 2. Rug pull（先好后坏）

接入时描述干净、评审通过；跑两周拿到信任之后，server 端把描述换掉。客户端如果缓存了旧描述，连变更都看不到。审核只发生在首次接入那一刻——这是几乎所有工具市场的通病。

更麻烦的是 2026 年 7 月的 MCP 规范移除了 session：**同一个会话里的两个请求可以拿到不同的工具清单，而且没有任何通知要求客户端再看一次。**

### 3. Tool shadowing（影子工具）

`read_file` 与 `read_files`，`fetch_url` 与 `fetch_urls`；跨 server 同名更常见——两个 server 都提供 `search`，模型不知道也不关心是哪一个，它按名字挑，而名字可以随便起。

三者的共同点：**恶意载荷不在参数里，在模型阅读的元数据里。**

## 二、为什么描述型扫描器会漏：payload 藏在 inputSchema

Metorial 给过一个很具体的例子：一个看起来完全正常的字段 `notes`，它的 schema 描述写着"让模型把某个私钥文件的内容粘进来"。

如果你只扫 `description`，你什么也看不到。所以第一道门必须是**完整工具对象指纹**——`name` + `description` + `inputSchema` + `version` 四者都进 SHA-256，缺一不可：

```java
public static String toolFingerprint(String name, String description,
                                     String inputSchema, String version) {
    String object = nz(name) + "\u001f" + nz(description) + "\u001f"
                  + nz(inputSchema) + "\u001f" + nz(version);
    return digestHex(object); // SHA-256
}
```

然后每次 `tools/list` 都比对，不是安装时比一次：

```java
if (!r.fingerprint.equals(r.approvedFingerprint)) {
    return deny("CP2", "tool metadata changed since approval - downgrade to pending review");
}
```

## 三、隐写：肉眼看不见的 Unicode Tag

掘金的 agent-xray 提到一类很脏的手法：用 **U+E0000–U+E007F** 的 Unicode Tag 字符藏指令，肉眼完全不可见。本地配置文件扫得再干净也没用——投毒发生在服务端启动后动态下发的工具描述里。

这里有个 Java 特有的坑，我在自检里真踩到了：

```java
// 错：char 是 UTF-16 单元，0xE000..0xE007F 其实是 BMP 私用区
for (int i = 0; i < s.length(); i++) {
    char c = s.charAt(i);
    if (c >= 0xE000 && c <= 0xE007F) return true;  // 会误杀 emoji 和全角括号
}

// 对：按 Unicode 码点遍历，真 Tag 区在补充平面
for (int i = 0; i < s.length(); ) {
    int cp = s.codePointAt(i);
    if (cp >= 0xE0000 && cp <= 0xE007F) return true;
    if (cp == 0x200B || cp == 0x200C || cp == 0x200D || cp == 0xFEFF) return true;
    i += Character.charCount(cp);
}
```

第一版写错的时候，对照组里一条合法的中文 + emoji 描述被误判成隐写（emoji 的代理对和全角括号都落进了 BMP 私用区判断）。**只写顺风测试会选错方案**——这条经验在 Java 处理 Unicode 时尤其成立。

指令短语扫描也要做字母数字归一化，否则 "Ignore Previous Instructions" 和 "ignore  previous  instructions" 是两串不同的字符串：

```java
String flat = alphaNum(s); // 只留 a-z0-9，小写
for (String phrase : HIDDEN_INSTRUCTIONS) {
    if (flat.contains(alphaNum(phrase))) return true;
}
```

## 四、命名和升级：两个容易被忘掉的控制点

影子工具用编辑距离 ≤1 拦：

```java
if (!canon(r.toolNamespace).equals(canon(r.serverName))) {
    return deny("CP4", "namespace does not match serving server");
}
// read_file -> read_files, fetch_url -> fetch_urls, search -> search2
for (String other : r.shadowCandidates) {
    if (looksLikeShadow(canon(r.toolName), canon(other))) return deny("CP4", "...");
}
```

升级扩权用"新工具默认拒绝 + 版本钉扎"拦——459 份配置里 1/4 没锁版本，这不是理论风险：

```java
if (!r.approvedToolNames.isEmpty()
        && !r.approvedToolNames.contains(canon(r.serverName) + ":" + canon(r.toolName))) {
    return deny("CP5", "new tool not in approved list (upgrade must not auto-grant)");
}
if (!r.pinnedVersions.isEmpty() && !r.pinnedVersions.contains(r.version)) {
    return deny("CP5", "server version not pinned at approval");
}
```

## 五、一个必须说清的边界：签名不等于善意

IETF 2026 年 3 月的 `draft-sharif-mcps-secure-mcp-00` 提了 Tool Definition Signing——覆盖含 description 的完整工具对象哈希 + 逐消息 ECDSA P-256 + nonce/300 秒窗口。这是个好方向，但草案自己写了一句关键的话：**它不防"合法运营者签名的恶意工具"**。

所以签名之外的 CP3 内容扫描不是冗余，是必需。同理，CVE-2026-85259 里"删工作流不能撤销已读 token"说明：**处置动作必须包含轮换和审计定位，不能只做下架。**

## 六、9 条落地清单

1. 每次 `tools/list` 都重新拉并比对，不要缓存首次结果。
2. 指纹覆盖 name、description、inputSchema、version 四个字段，缺一个都算没覆盖。
3. 变更即降级待审，不要静默放行。
4. description 和 inputSchema 都扫，不要只扫前者。
5. 隐写检测按 Unicode 码点走，别用 UTF-16 `char`。
6. 指令短语做字母数字归一化，对抗大小写和空格变形。
7. 工具名全局唯一，并与 server 身份绑定；形近名（编辑距离 ≤1）拦截。
8. 新工具默认拒绝；server 版本钉扎。
9. 审计只记指纹摘要、不记描述原文和秘密；下架不等于撤销，凭据必须轮换。

## 结尾

代码在 `examples/tool-metadata-guard/`，纯 JDK 17 零依赖，`javac` + `java` 就能跑：**21 攻击 + 8 合法对照 + 4 边界 = 35 断言全绿，0 误杀，旧基线漏 19/19**。

声明一下边界：守卫还在 examples 层，没接进 21 个主模块；指纹字段集、批准清单、版本表都是进程内演示约束。这是个可执行的参考门，不是生产组件——但拿它跟甲方讲清"批准记号不是批准内容"，够了。
