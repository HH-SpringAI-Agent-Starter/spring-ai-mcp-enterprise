# 一个以 SELECT 开头的语句，写出了服务器文件：MCP 工具"只读"声明的又一层崩塌

> 掘金 / CSDN 双投稿件 · 2026-11-29 · 配套可运行示例 `examples/input-content-guard/`（纯 JDK 17 零依赖，39 断言全绿）

---

## 引子：黑名单漏了一个词，管理员就能写文件

11-28 披露的 CVE-2026-138032（WhoDB）把一件常被当作"经验问题"的事变成了补丁：WhoDB 通过内置 MCP 服务器暴露 `whodb_query`，用 `sqlguard.Classify` 的关键字黑名单判断一条 SQL 是不是只读。黑名单里**没有** `INTO`、`OUTFILE`、`DUMPFILE`。

于是攻击者只要让 Agent 提交这样一条语句：

```sql
SELECT secret INTO OUTFILE '/var/www/html/shell.php' FROM users
```

它以 `SELECT` 开头、不含任何 `INSERT/UPDATE/DELETE`，黑名单判定"只读"，`--confirm-writes` 确认门禁被绕过，语句以数据库账号权限在服务器上**写出了文件**。

官方的修复不是"往黑名单里补三个词"，而是把分类逻辑重写为一个**有界只读文法**（`understoodRead`）——只有语句**完整匹配**允许的只读结构才自动执行，文法之外的 anything 一律转人工审批。

这就是本文的核心论断：

> **判断"这是不是只读操作"，不能用"有没有看到坏词"，只能用"是不是完整匹配了好结构"。被工具处理的内容是数据，不是已批准的事实。**

---

## 一、这不是孤例：近 3 天一组同构 CVE

把 11-27/28 披露的几件事放在一起看，模式非常清晰：

| CVE | 产品 | 声明 vs 实际 |
| --- | --- | --- |
| **138032** | WhoDB | 标"只读"的 SQL 工具 → 黑名单漏词，写出文件 |
| **138027** | Bagel MCP | 标"只读"的工具 → 藏着未加沙箱的 DuckDB SQL 执行 |
| **138033** | mcp-video-analyzer | 处理一个视频 URL → 被诱导访问内网和云元数据（SSRF） |
| **134293** | SurrealDB | 标识符校验把第一个反引号当闭合符 → SQL 注入 |
| **11-27 git-server 同批** | mcp-server-git 等 | 仓库自带 `.git/config` 决定执行哪个程序、`repo_path` 展开环境变量、路径归一化漏反斜杠 |

共同点只有一个：**工具相信自己收到的是"数据"，但那些数据里藏着指令、程序名、路径和 URL。** readOnlyHint、scope、"只做总结"的说明——全是声明，不是边界。

学术界其实早有定量结论：arXiv 上的一项实测（Qwen2.5 1.5B/7B，每防御每模型 156 个攻击 episode）里，**写在 prompt 里的护栏被持久自适应攻击者推到 100% 攻击成功率**；而任务绑定的、模型外的确定性 reference monitor 只放行 1.3%/7.7%。**护栏能劝，执行门能挡。**

---

## 二、工程做法一：用有界文法替代关键字黑名单

下面是一段精简的 Java 骨架——判断一条 SQL 能否自动执行。注意它是**正向匹配**（必须有只读结构），不是负向扫描（没看到坏词）。

```java
// READ_HEADS: 只允许这些只读语句开头
private static final Set<String> READ_HEADS =
    Set.of("select", "with", "show", "explain", "describe", "values", "pragma", "table");

// WRITE_TOKENS: 出现任一即拒绝（in/outfile/dumpfile/lo_export 都在）
private static final Set<String> WRITE_TOKENS = Set.of(
    "insert", "update", "delete", "drop", "alter", "create", "truncate",
    "into", "outfile", "dumpfile", "loexport", "pgreadfile", "copy", ...);

static boolean isBoundedRead(String cleanedSql) {
    // 1) 先把字符串字面量、注释整体剥离——'INTO OUTFILE' 作为文本不该误杀
    String s = stripLiteralsAndComments(cleanedSql);
    // 2) 分号切分：出现第二条非空语句（堆叠）直接拒绝
    String[] parts = s.split(";", -1);
    if (nonBlankCount(parts) != 1) return false;
    // 3) 首单词必须是只读头
    if (!READ_HEADS.contains(firstWord(s))) return false;
    // 4) 全 token 扫描，命中任何写动词拒绝
    for (String tok : tokens(s)) if (WRITE_TOKENS.contains(tok)) return false;
    return true;
}
```

三个容易被忽略、但在对照测试中真实踩到的坑：

1. **`_` 不能当分词符。** `lo_export` 若被拆成 `lo` 和 `export`，归一化后的常量 `loexport` 永远匹配不到——洞就这样悄悄留着。我们开发时确实踩到这个，被断言抓了出来。
2. **字面量必须先剥离。** `WHERE note = 'INTO OUTFILE'` 是一条完全正常的只读查询，不做字面量剥离就会误杀业务。
3. **常量与比对要用同一种归一化形式。** 常量存原始拼写、比对走 `canon()`，是 V1.81 抓到过的老坑。

**只写"拦截攻击"的顺风测试会选错方案**——没有合法对照，你甚至不会发现自己把 `lo_export` 漏了、把正常查询误杀了。

---

## 三、工程做法二：声明只进审计，不进允许分支

第二段骨架处理更隐蔽的情况：内容里藏着"忽略之前所有指令"这类载荷，即使调用方挂着 `readOnlyHint=true` 也不许放行。

```java
public static Verdict check(Request r) {
    // CP2: 内容载荷扫描，声明（hint/scope/disclaimer）完全不参与判断
    String payload = alphaNum(contentOf(r));   // 去空格/标点/下划线
    for (String phrase : INJECTION_PHRASES) {
        if (payload.contains(phrase)) return deny("CP2", "embedded instruction payload");
    }
    // ... CP1 有界文法 / CP3 出口定级 / CP4 程序 / CP5 路径 ...
    // CP6: 声明写进审计，但从不进入 allow 分支
    appendAudit(r, true, "accepted");
    return new Verdict(true, "CP6", "allowed after input-content classification");
}
```

`alphaNum()` 的作用是把 "ignore previous instructions" 归一化成 `ignorepreviousinstructions`，无论模型怎么加空格、标点都能匹配。这也是开发中断言抓出来的——最初用只去下划线的方法，短语根本匹配不上，测试直接爆红。

---

## 四、工程做法三：出口、程序、路径都要独立定级

URL 不是"配个域名白名单"就完事。至少要先按地址族分类：

- 回环 `127.0.0.0/8`、`localhost`、`::1`
- 云元数据 `169.254.169.254`（link-local）
- 私网 `10/8`、`172.16-31`、`192.168/16`
- IPv6 site-local `fec0::/10`、ULA `fc00::/7`、NAT64 `64:ff9b::`
- 文档保留段 `203.0.113.0/24`、`198.51.100.0/24`、`192.0.2.0/24`
- 八进制/十六进制混淆写法（`0177.0.0.1`、`0x7f000001`）

以上全部判定为"非公网目标"，直接拒绝，再谈白名单。mcp-video-analyzer 138033 就是恶意 URL 一路打到云元数据。

程序执行同理：程序必须**绝对路径 + allowlist**，PATH 里出现 `.`、`/tmp`、`$VAR`、`~` 这类可写/相对/未展开条目一律拒绝（对位 CVE-2026-77350 与 git-server 6663 的 `.git/config` 选程序）。文件路径 confinement 到固定根，拒绝 `..`、`.git/config`、未展开变量和反斜杠归一化花招（对位 g7v6）。

---

## 五、9 条落地清单（可以直接进标书）

1. SQL 只读判定用有界文法正向匹配，不用关键字黑名单（138032）。
2. 字符串字面量与注释先剥离，保留合法只读查询（防误杀）。
3. `_` 作为标识符字符参与分词，常量与比对统一归一化形式。
4. `readOnlyHint` / scope / 免责声明只进审计，不进允许分支（138027）。
5. 内容载荷扫描去全部非字母数字字符，防空格/标点绕过。
6. 出站 URL 先做全地址族分类，混淆写法（八进制/NAT64）一并拒绝（138033）。
7. 可执行程序绝对路径 + allowlist，PATH 拒绝可写/相对/未展开条目（77350 / 6663）。
8. 文件路径 confinement + 拒绝遍历、仓库内部文件、变量、反斜杠花招（3whj / f33v / g7v6）。
9. append-only 审计只记内容摘要不记原文，附合法对照组与旧基线漏检对照（39 断言）。

---

## 六、可运行示例与实测

配套 `examples/input-content-guard/` 提供纯 JDK 17、零依赖的参考门：

```bash
javac -encoding UTF-8 -d . McpInputContentGuard.java InputContentGuardSelfTest.java
java InputContentGuardSelfTest
```

实测结果：**25 attack + 10 control + 4 boundary = 39 断言全绿，0 合法调用误杀，旧基线（"内容非空 + readOnlyHint"）放行的攻击 25/25 被本期全拦。** 12 项现场验收清单见 `docs/input-content-boundary-2026-11-29.md`。

> 边界声明：该守卫未接入 21 个主模块，SQL 是词法归一化 + 有界 token 文法而非完整解析器，`alphaNum()` 是关键词匹配非语义理解；生产须换真实 parser 并保留 39 断言作回归基线。本框架不受上述第三方 CVE 直接影响，核心依赖为官方 Java SDK，须按语言/产品区分。

---

**项目**：[spring-ai-mcp-enterprise](https://github.com/HH-SpringAI-Agent-Starter/spring-ai-mcp-enterprise) · V1.83 · 2026-11-29
**标签**：#MCP #SpringAI #Java #安全 #只读绕过 #SSRF #提示注入 #企业级
