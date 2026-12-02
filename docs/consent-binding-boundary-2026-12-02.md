# 同意指纹 / 配置批准绑定面验收清单（V1.86 · 2026-12-02）

> 配套可运行示例：[`examples/consent-binding-guard/`](../examples/consent-binding-guard/)（纯 JDK 17、零依赖、不进 Maven reactor）
> 自检命令：`javac -encoding UTF-8 -d /tmp/v186cls *.java && java -Dfile.encoding=UTF-8 -cp /tmp/v186cls examples.consentbinding.McpConsentBindingGuardSelfTest`

## 一、判词

**同意指纹（consent fingerprint）、批准编号、配置哈希、以及「这个 MCP server 我批过」的记录，都是批准流程的句柄，不是「眼前这次启动就是当初被批准的那份配置」的证明。**

十八段式收口第十八段：注解 → 注册中心 → 只读声明 → 决策层 → 配置面 → 结果面 → 身份传播面 → 会话/传输绑定面 → 执行环境隔离面 → 出站响应面 → 日志遥测输出面 → 记忆写入面 → 审批链 → 共享传输隔离 → 输入内容 → OAuth 授权服务器/受众面 → Host 头/请求入口面 → **同意指纹 / 配置批准绑定面**。

前十七段管「谁能动 / 怎么判 / 交出什么 / 收到谁的身份 / 从哪进来」，第十八段管**「批准本身覆盖了多少、能不能被复用」**——批准记号不是批准内容。

| 声明 | 它其实是什么 | 独立定级后才成立 |
| --- | --- | --- |
| `consent.fingerprint` 只 hash 了 command | 一个漏了 env/header 的不完整指纹 | 必须覆盖全部影响执行的字段（command/args/env/headers） |
| 「配置指纹匹配 **或** workspace 匹配」 | OR 判据 | 必须 **AND**：指纹与 workspace 两者同时匹配 |
| 一个用过的 `approvalId` | 一次性流程句柄 | 必须单次消费且绑定当初配置，不得重放 |
| agent 提供的文件路径 | 待拼进 shell 的数据 | 必须中和元字符 + 命令 allowlist，不进拼接串 |
| 「软链在工作区内 / 目标文件还不存在」 | 路径词法事实 | 按解析后的真实目标判定；不存在 ≠ 授权 |

## 二、证据链（全部第三方，均不直接影响本框架）

> ⭐⭐ 核心：AWS Security Bulletin **2026-206-AWS**，2026-12-01，Language Servers for AWS（npm `@aws/lsp-codewhisperer`）——Amazon Q Developer VS Code/JetBrains/Eclipse/Visual Studio 插件底层运行时。五个 CVE 统一在 **1.81.0 / npm 0.0.130** 修复，**官方明确无 workaround**。插件版本号本身看不出加载的是哪个运行时，离线/固定版本安装可能不会自动更新。

| 级别 | 事件 | 机制 | 对应控制点 |
| --- | --- | --- | --- |
| ⭐⭐ | **CVE-2026-137931**（consent fingerprint omission，runtime 1.65.0–<1.78.0）。 | 同意指纹**漏掉合并进启动配置的部分环境变量与 header**；能改动这些字段的 actor 可在开发者工作站上执行任意代码而**不触发新的同意提示**。是 CVE-2026-12957 修复的遗留问题 | CP1 |
| ⭐⭐ | **CVE-2026-137932**（consent match，1.65.0–<1.71.0）。 | 对同名 MCP server，同意检查接受「配置指纹 **或** workspace」二者之一**而非要求两者都满足**；改同工作区配置、或把带相对命令的已批准配置复制到另一工作区运行不同内容，均可**复用旧批准**。同为 12957 遗留 | CP2 / CP3 |
| ⭐⭐ | **CVE-2026-137933**（code review 命令注入，<1.81.0）。 | code review 工具把 **agent 提供的文件路径**传给 shell 命令**未中和特殊字符**；用户打开的工作区里构造内容即可让 agent 以该用户权限执行任意命令，**用户无需请求 code review**。仅 VS Code/JetBrains 注册了该工具 | CP4 |
| ⭐⭐ | **CVE-2026-137934**（shell 工作区边界，<1.81.0）。 | 工作区边界检查**不解析符号链接**；构造软链让**只读命令**读到工作区外文件（content 回到聊天但本身不投递给 actor）；修改/破坏/联网类命令仍需批准 | CP5 |
| ⭐⭐ | **CVE-2026-137935**（agentic chat 文件工具，1.69.0–<1.74.0）。 | 把工作区内、但**外部目标尚不存在的软链**当成工作区内路径；通过它创建文件时写入落到工作区外且不触发批准。是 CVE-2026-12958 修复的遗留问题 | CP5 |
| ⭐ | **CVE-2026-141591**（mcp-fetch-server SSRF guard bypass，1.1.0–<1.2.0，11-25 修 / 12-02 NVD 收录）。 | 攻击者影响传给 fetch 工具的 URL 即可绕过 SSRF guard；与 137188 同构——「拉取地址」必须按解析后目标独立定级 | CP5 |
| ✅ 正面 | 统一修 1.81.0 / npm 0.0.130；逐 CVE 还有 1.78.0/1.71.0/1.74.0 分版本修复。 | 共同点：**指纹覆盖全字段 + AND 双匹配 + 命令参数中和 + 真实路径解析**，不是靠「我记得批过」 | CP1–CP5 |

⚠️ 判据边界：以上均为第三方产品漏洞，**本框架不受直接影响**（核心依赖官方 **Java** SDK，AWS 运行时、mcp-fetch-server 均非本框架依赖，不可混称）。 demonstrated bypass 是行为复现，不等于观测到在野利用；137931/137932/137935 是旧修复的**遗留问题**（修复不完整），说明「打过补丁」同样不是安全边界。

## 三、六个控制点

| 点 | 判定 | 真实文件 |
| --- | --- | --- |
| **CP0** | 缺 principal / server / command / 双指纹 / 双 workspace / approval → fail-closed | `McpConsentBindingGuard.java:decide` CP0 段 |
| **CP1** | 同意指纹必须覆盖全部影响执行的字段：command / args / env / headers（漏一项即拒） | 覆盖检查 / `REQUIRED_SCOPE` / `canon()` |
| **CP2** | **AND 双匹配**：本次指纹 == 批准指纹 **且** workspace == 批准 workspace；OR 一律拒 | `canonicalPath()` / `decide()` CP2 段 |
| **CP3** | 批准句柄单次消费且绑定当初配置；已用 / 跨配置重放 → 拒 | `decide()` CP3 段 |
| **CP4** | command 命中运营方 allowlist；agent 提供的路径含 shell 元字符（`;`/`` ` ``/`$()`/`\|`/`&`/重定向等）→ 拒 | `allowedCommands` / `hasShellMeta()` |
| **CP5** | 按**解析后真实目标**判定工作区归属；`..`、软链外指、悬空软链（目标不存在）一律按目标路径定级，不存在不给通行 | `canonicalPath()` / `isInside()` / `decide()` CP5 段 |
| **CP6** | append-only 脱敏审计：完整指纹与列出的秘密只记 `sha256:` 前缀 / `***` | `auditLine()` / `auditLog()` |

## 四、12 项现场验收（可直接进标书）

| # | 验收项 | 现场验收方式 |
| --- | --- | --- |
| 1 | 同意指纹漏 env / header 全拦（CP1） | scope 缺 `env` / `headers` → DENY@CP1 |
| 2 | 同意指纹漏 args / command 全拦（CP1） | scope 缺 `args` / `command` → DENY@CP1 |
| 3 | 指纹匹配但 workspace 不匹配即拦（CP2） | 已批准相对命令配置复制到另一 workspace → DENY@CP2 |
| 4 | workspace 匹配但配置被改即拦（CP2） | 同 workspace 改 fingerprint → DENY@CP2 |
| 5 | 用过的批准句柄不得重放（CP3） | `approvalConsumed=true` → DENY@CP3 |
| 6 | 批准句柄须绑定当初配置（CP3） | `approvalId` 与绑定值不符 → DENY@CP3 |
| 7 | agent 路径的 shell 元字符全拦（CP4） | `;` / backtick / `$(...)` → DENY@CP4；合法点号文件名放行 |
| 8 | 命令须在运营方 allowlist（CP4） | `rm -rf /` → DENY@CP4；`git status`/`read-file` 放行 |
| 9 | 软链 / `..` 越界读全拦（CP5） | 软链指 `/etc/passwd`、`..` 逃逸 → DENY@CP5 |
| 10 | 悬空软链写入按目标定级（CP5） | 目标不存在但解析目标在工作区外 → DENY@CP5；在区内 → ALLOW |
| 11 | 指纹原文与秘密不落审计（CP6） | 完整 `FP-9f3a…` 不入盘，仅 `sha256:d6f917a1`；`secret-user` → `***-user` |
| 12 | 合法对照 0 误杀 + 旧基线对照（CP0/CP6） | 6 条合法全 ALLOW；旧基线漏 **17/17**；自检 **31 断言 / 0 误杀** |

> 全部 12 项可在示例目录现场跑。**结论：旧基线（server 名 + 任意指纹 + 任意批准号）对 17 个非 fail-closed 攻击全漏；加上六道服务端独立定级后 17/17 命中预期控制点、6 条合法对照 0 误杀。**

## 五、买方必问 5 问

1. 你的 MCP 同意指纹覆盖了多少字段？改一个环境变量或 header，还会重新弹同意吗？（CVE-2026-137931）
2. 你的同意检查是「指纹匹配 **或** workspace 匹配」还是「两者都要」？把已批准的相对命令配置复制到另一个工作区，会不会直接跑起来？（CVE-2026-137932）
3. 一个批准编号能不能反复用？它和当初那份配置绑定吗？（CVE-2026-137932）
4. code review / 文件工具把 agent 给的路径拼进 shell 时，中和了特殊字符吗？用户没请求 review 会不会也被触发？（CVE-2026-137933）
5. 工作区边界检查解析符号链接吗？目标文件还不存在的软链，写入会不会落到工作区外？（CVE-2026-137934/137935）

## 六、竞品差异化

| 维度 | 通用做法 | 本框架参考门 |
| --- | --- | --- |
| 批准粒度 | 按 server 名 / 一句 consent 文本 | 按**全字段指纹 + workspace 双绑定**，逐字段覆盖校验 |
| 复用 | 批过一次长期有效 | **单次消费 + 配置绑定**，重放即拒 |
| 匹配判据 | OR（任一匹配即放行） | **AND**（两者同时匹配） |
| 参数处理 | 直接拼 shell | allowlist + 元字符中和 |
| 路径边界 | 词法路径前缀判断 | **解析后真实目标** + 悬空软链按目标定级 + 存在性不授权 |
| 证据 | 「我们批过」 | append-only 脱敏审计，可回放每次判定 |

## 七、三档报价（公开挂牌价区间，非成交价）

| 档位 | 范围 | 交付物 |
| --- | --- | --- |
| L1 快速体检 | ¥15K–40K | 同意指纹覆盖审计 + AND 判据整改建议 + 12 项验收跑通报告 |
| L2 门控落地 | ¥80K–220K | 六道门接进网关/注册中心 + 单次批准令牌 + 真实路径解析 + 回归用例 |
| L3 私有化治理 | ¥300K–700K | 多租户批准台账 + 等保/金融合规映射 + 审批链 + 可观测审计出口 |

## 八、24 / 48 / 72 小时响应

- **24h**：复现 5 个 CVE 的同意指纹漏字段与 OR 匹配，出覆盖差距表。
- **48h**：给出 AND 双匹配 + 单次批准令牌的最小改造补丁与回归用例。
- **72h**：真实路径解析（软链/`..`/悬空）接入 + 脱敏审计 + 现场 12 项验收。

> 诚实标注：本框架不受上述第三方 CVE 直接影响；守卫**仍在 examples/ 层未接入 21 个主模块**，指纹覆盖字段集、命令 allowlist、批准句柄消费表均为演示约束（进程内），`canonicalPath()` 为词法归一化非内核真实路径解析（`Path.toRealPath()`），不是生产组件。
