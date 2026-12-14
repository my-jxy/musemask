# musemask v1.0.2 修复报告（广播发送方校验）

2026-12-14。候选包 `musemask-v1.0.2-candidate.apk`，SHA-256 `0633314adc66070de7c2bb4978784d561ccb0b3082620ed2e1448f40bdd74a0c`，签名证书 SHA-256 `36724bee2bd354a0b0f4d1aa504a6018f502fe07ab5f1da0de65e6f5dc500644`（与 v1.0.0/v1.0.1 一致）。证据目录 `evidence-v102/`。

## 问题

外部审查发现 v1.0.1 四处反射调用写错方法名（`getSendingPackage`，正确是 `getSentFromPackage`）。异常被吞，发送方校验永远失败：EXIT_CHECK 把所有广播都拒，功能靠 5–30 秒轮询兜底；EXIT_READING 的发送方校验同样是死的，实际由令牌鉴权。v1.0.1 的两项广播测试因此是假阳性。

第一轮修复改了方法名并升版 1.0.2/102（commit 3f7c056），真机验证时广播送达接收器但仍不触发查询，令牌两侧一致。本报告是第二轮：先做对照实锤，再按结论修。

## 对照实锤

诊断包在两个接收器里同时用直调 `getSentFromPackage()` 和反射 `getClass().getMethod("getSentFromPackage")` 读发送方，并记录异常与每条拒绝原因。真机（Xiaomi 17 / HyperOS 4 / SDK 37）结果，原文见 `evidence-v102/sender-contrast-evidence.md`：

| 接收器 | 发送方 | 直调 | 反射 | 异常 |
|---|---|---|---|---|
| EXIT_CHECK（动态注册，Muse 进程） | 第三方应用（带真令牌） | null | null | 无 |
| EXIT_CHECK | shell `am broadcast` | null | null | 无 |
| EXIT_CHECK | 设置应用（真实路径点「请求刷新出口」） | null | null | 无 |
| EXIT_READING（清单注册，musemask 进程） | 第三方应用伪造上报 | null | null | 无 |
| EXIT_READING | 真 Muse 上报 | null | null | 无 |

结论：不是反射失效。改名本身没错，但这台机器的框架不填充 sentFromPackage，动态和清单接收器都拿不到发送方，任何发送方都一样。所以「sender 为 null 就拒绝」在这台机器上等于广播路径永远死掉，只能靠轮询。

## 修法

两个接收器统一口径：

- 发送方改直调 `getSentFromPackage()`（SDK ≥ 34 守卫），不再用反射；读失败记日志。
- 系统给了发送方时严格执行：EXIT_CHECK 的发送方必须是 musemask 本身，否则拒绝；EXIT_READING 以系统发送方为身份，忽略 payload 里的包名。
- 系统不给发送方（null）时，以每安装随机令牌为唯一鉴权。令牌存在模块 remote prefs，只有模块应用和被钩子进程读得到，第三方应用拿不到令牌就伪造不了。EXIT_READING 在 null 时用 payload 包名作身份，同样只在令牌有效时成立。
- 每条拒绝都记原因（sender-mismatch / token-mismatch / future-ts / stale-ts），日志只记令牌长度不记令牌值。以后再有静默丢弃，能直接从日志分清是哪道门。

威胁模型说清：令牌持有者等于受信。能读到令牌的只有模块应用和用户自己勾选的目标应用进程；目标应用本来就能上报自己的出口读数，伪造他人读数只影响自检展示，不构成安全决策。系统能报发送方的机器上，身份自动升级为系统验证，不依赖令牌。

## 区分性验证

真机，候选包覆盖安装，Muse 冷启动后静置 42 秒等轮询退避到 30 秒，原文见 `evidence-v102/verify-evidence.md`：

- 广播延迟：点「请求刷新出口」，广播时间戳 18:14:04.674 → 接收器 accepted 18:14:05.178（0.50 秒）→ 查询启动 18:14:05.550（0.88 秒）→ 读数落盘 18:14:08.324（网络耗时）。修复前同一路径靠轮询实测约 70 秒。广播路径确认真活，不是轮询兜底。
- 阴性对照：shell 无令牌 EXIT_CHECK → token-mismatch 拒绝；第三方应用伪造令牌 EXIT_CHECK → token-mismatch 拒绝；伪造令牌的 EXIT_READING signal/reading、shell 无令牌 EXIT_READING → tokenValid=false 拒绝，伪造读数（198.51.100.9/ZZ）未落盘，原读数 47.151.88.222/US 完好。
- 令牌持有者：第三方应用带真令牌发 EXIT_CHECK → accepted，与口径一致（令牌即凭证）。
- 真 Muse 的 EXIT_READING 上报被接受并落盘。
- 回归：Muse 设置页额度卡中文（免费版 / 周限额重置时间：12月16日）；自检已激活 v1.0.2(102)、一致性检查未发现矛盾项、出口行「美国 · 47.151.88.222 · 1 分钟前上报（Muse）」；999 双开日志 Loaded 成功（uid 99910389）。

## 附带发现

musemask 进程不在前台时，EXIT_READING 清单广播会被 HyperOS 的 Greezer 拒绝投递（dumpsys 记录 `SKIPPED reason: Greezer Denial`）。设置页请求刷新时 musemask 本就在前台，不受影响；Muse 冷启动的信号上报若撞上冻结会被丢弃，下一次上报补齐。把 musemask 加入 HyperGreeze 白名单可以消除这一条，本轮未改用户配置。

## 状态

候选包已留在真机（同签名覆盖 v1.0.1）。main 已推送，未发布 Release，等确认。
