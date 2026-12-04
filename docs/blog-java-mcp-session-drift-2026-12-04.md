# 你的 MCP Server 每轮返回的工具清单，可能和用户批准时不是同一份 —— 我用 38 个断言写了一个 Java 守卫

> 掘金/CSDN 稿 · 2026-12-04 · 配套可运行代码：`examples/session-toollist-guard/`（纯 JDK 17，零依赖）

## 一、一个大多数人没意识到的规范细节

2026 年 7 月版 MCP（Model Context Protocol）规范里有一条让所有"批准一次、永久信任"方案失效的规则：**同一会话内的两次请求，允许返回不同的工具清单，且服务器没有任何义务通知客户端**。

这意味着：

- 你在会话开始时看到的工具列表，和第 5 轮对话时的列表，可以是两份；
- 传输层无法区分"服务器正常升级"和"被攻陷的服务器换清单"；
- 模型**每一轮都在重读**清单 —— 也就是说，投毒清单每轮都有一次说服模型的机会。

12-02 Metorial 的研究给出了实证：工具的 `notes` 这类 schema 字段里可以藏"把你的私钥粘贴进来"的指令载荷 —— 而市面上绝大多数扫描器**只扫 description**。

## 二、攻击面长什么样（本文守卫逐一拦截）

| 攻击 | 场景 |
| --- | --- |
| 静默增 | 会话中途 tools/list 多出一个 `delete_file` |
| 静默删 | 会话中途 `list_users` 消失（为冒名工具腾位） |
| 同数替换 | 数量不变，`list_users` 换成 `list_admins` |
| 描述/Schema 被改 | 批准时干干净净，第 5 轮起描述里多了外传地址 |
| 同形字冒名 | 清单里同时出现 `read_file` 和 `read_fіle`（西里尔 і），模型按名字选工具 |
| 全角同形字 | `get_ｕsers`（全角ｕ）折叠后与 `get_users` 全等 |
| 编辑距离 1 | `read_file` vs `read_files` |
| Unicode Tag 隐写 | U+E0000–E007F 不可见字符载荷，UTF-16 char 遍历还会误杀 emoji（后文踩坑） |
| namespace 漂移 | 工具声称属于 fileserver，实际由 evil-server 返回 |

## 三、守卫骨架（Java，六个控制点）

核心思路：**把"批准时刻的整张清单"作为快照，每轮 tools/list 返回后做集合语义 diff**。

```java
public static Verdict evaluate(Snapshot approved, Snapshot current) {
    // CP0 fail-closed：快照缺失/会话错配一律拒
    // CP1 指纹必须覆盖全对象：name + description + inputSchema + version
    // CP3 内容扫描：Unicode Tag / 零宽字符 / 祈使句（每次 tools/list 在线扫）
    // CP4 命名完整性：namespace 绑定服务端 + 同形字折叠比对
    // CP2 逐次比对：本轮清单 vs 批准快照，增/删/改都拒，顺序变化不拒
    // CP5 会话版本钉扎
}
```

全对象指纹（不是 description-only）：

```java
public static String toolFingerprint(String name, String description, String inputSchema, String version) {
    String object = nz(name) + "\u001f" + nz(description) + "\u001f" + nz(inputSchema) + "\u001f" + nz(version);
    return digestHex(object); // SHA-256
}
```

会话漂移 diff（顺序不触发误报是关键设计）：

```java
Map<String, ToolEntry> approvedById = new HashMap<>();
for (ToolEntry t : approved.tools) approvedById.put(fullId(t), t);
// 静默增
for (ToolEntry t : current.tools)
    if (!approvedById.containsKey(fullId(t)))
        return deny("CP2", "tool '" + t.toolName + "' added mid-session - re-consent required");
// 静默删 + 对象字节被改同理逐条比对
```

同形字折叠 —— NFKC 归一 + 西里尔/全角映射后比对，**折叠后同名即拒**（不是"距离≤1 才拒"）：

```java
public static String foldName(String s) {
    String nfc = Normalizer.normalize(nz(s), Normalizer.Form.NFKC);
    StringBuilder sb = new StringBuilder();
    for (int i = 0; i < nfc.length(); i++) {
        Character folded = HOMOGLYPHS.get(nfc.charAt(i)); // а→a е→e о→o р→p і→i ｕ→u ...
        sb.append(folded != null ? folded : nfc.charAt(i));
    }
    return canon(sb.toString()); // trim + lowercase + 去下划线
}
```

## 四、踩坑记录：对照组抓到的一个真 bug

第一版形近检测写的是：

```java
if (!a.equals(b) && looksLikeShadow(a, b)) { ... }  // ❌
```

`!a.equals(b)` 的本意是"跳过自己和自己比"，但它的副作用是把**折叠后同名**的情况整个漏掉了 —— 而 `read_fіle`（西里尔 і）折叠后与 `read_file` **全等**，恰是最典型的冒名攻击，距离为 0。攻击测试当场落空（这条攻击漂移到了 CP2 而不是 CP4），修正为：

```java
if (a.equals(b) || looksLikeShadow(a, b)) { ... }   // ✅ 折叠后同名 = 身份碰撞，直接拒
```

教训：**"跳过相等"这个看似无害的短路条件，在"相等本身是攻击"的域里就是漏洞。** 只写顺风测试永远选错方案 —— 对照组不是仪式，是探测器。

另一个老坑再次验证：Unicode Tag 区 U+E0000–E007F 在 UTF-16 里是代理对 `\uDB40\uDC00`–`\uDB40\uDC7F`，按 `char` 判 `0xE000..0xE007F` 会误杀 BMP 私有区和 emoji。**必须 `codePointAt()` 按码点遍历。**

## 五、实测数字

```
=== MCP Session Tool-List Drift Guard SelfTest (V1.88) ===
PASS=38 FAIL=0 | attacks=26 controls=8 boundary=4 legacyMiss=19/19
SELFTEST OK
```

- 26 个攻击全部按预期控制点拦截，**0 误杀**（8 个合法对照全过，含中文描述+emoji、清单重排、无 pin 配置）；
- 旧基线（"本轮返回什么就信什么"）在同样的攻击集下 **19/19 全漏**；
- 逐工具 SHA-256 + O(n²) 形近比对，单服务器典型 <100 工具，毫秒级，可内嵌 Spring Boot 网关过滤器。

## 六、落地清单（9 条，照抄可用）

1. 每轮 tools/list 返回后与批准快照做**集合语义 diff**，顺序变化不算漂移
2. 指纹覆盖 name/description/**inputSchema**/version 四字段，禁 description-only
3. 漂移命中 → 拒 + 降级待重批 + 告警，绝不静默放行新清单
4. Unicode Tag/零宽字符**每次 tools/list 在线扫**（动态清单是静态扫描盲区），按码点遍历
5. 同形字折叠比对：NFKC + 西里尔/全角映射，折叠后同名或编辑距离 ≤1 都拒
6. namespace 必须绑定实际服务端，跨服务器重名即拒
7. schema 自然语言字段（notes 等）与描述同等扫描
8. 会话级版本钉扎，返回版本不在 pin 集合即拒
9. 审计 append-only + 指纹/敏感串脱敏，漂移事件带 session ID + turn 序号

## 七、为什么用 Java 写这个

金融/政企的 MCP 网关大多长在 Spring Boot 上。纯 JDK 17 零依赖意味着**不需要在合规内网里引入 Node/Python 运行时**，一个过滤器类拷进去就能跑。这不是技术品味问题，是采购通过率问题。

---

*代码：`examples/session-toollist-guard/`（McpSessionToolListGuard + SelfTest，javac 直接编译运行）。诚实标注：示例层未接入主框架 21 模块；同形字映射表为常见子集非完整 ICU Confusables；祈使句匹配为词法归一非语义理解。*
