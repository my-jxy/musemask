# v1.0.2 区分性验证证据（2026-12-14 18:12–18:17 CST，真机）

候选包：musemask-v1.0.2-candidate.apk SHA-256 0633314adc66070de7c2bb4978784d561ccb0b3082620ed2e1448f40bdd74a0c，证书 36724bee…（与 v1.0.0/v1.0.1 一致）。
logcat 缓冲在 999 验证前清过一次，以下为当次工具输出原文转录；999 段见 verify-logcat.txt。

## 广播路径延迟（区分性：静置 42 秒等轮询退避到 30 秒后点「请求刷新出口」）

```
18:14:03.029 (adb date, 点按前)
12-14 18:14:05.178 19564 19564 I MuseMask: exitCheck recv sdk=37 sender=null
12-14 18:14:05.178 19564 19564 I MuseMask: exitCheck accepted ts=1797243244674 now=1797243245178
12-14 18:14:05.550 19564 22081 I MuseMask: exitIp http failed url=https://api.ipify.org?format=json ...
12-14 18:14:08.321 19564 22081 I MuseMask: exitIp pkg=com.facebook.aura ip=47.151.88.222 country=US
12-14 18:14:08.324 21389 21389 I MuseMask: exitReading recv tokenValid=true hasReading=true
12-14 18:14:08.324 21389 21389 I MuseMask: exitReading store reading pkg=com.facebook.aura sender=null
```
- 广播 ts(18:14:04.674) → accepted(18:14:05.178)：0.50 秒；查询启动 18:14:05.550（0.88 秒）。轮询兜底此前实测约 70 秒（17:31:17 点按 → 17:32:27 查询）。广播路径真活。

## 阴性对照

shell 无令牌 EXIT_CHECK：
```
12-14 18:14:17.851 exitCheck reject token-mismatch storedLen=32 givenLen=-1
```
app 上下文伪造令牌 EXIT_CHECK（com.an.v102sender）：
```
12-14 18:14:25.116 exitCheck reject token-mismatch storedLen=32 givenLen=16
```
app 上下文伪造令牌 EXIT_READING signal/reading + shell 无令牌 EXIT_READING（musemask 前台时投递）：
```
12-14 18:15:04.993 exitReading recv tokenValid=false hasSignal=true
12-14 18:15:07.045 exitReading recv tokenValid=false hasReading=true
12-14 18:15:09.594 exitReading recv tokenValid=false hasReading=true
```
伪造读数（198.51.100.9/ZZ）未落盘：musemask_exit.xml 中 exit_reading_com.facebook.aura 仍为 47.151.88.222/US（ts 1797243248319），全文无 198.51.100.9。

app 上下文带真令牌 EXIT_CHECK（令牌持有者即受信，与口径一致）：
```
12-14 18:15:33.797 exitCheck accepted ts=1797243363296 now=1797243333797
```

## Greezer 投递限制（附带发现）

musemask 进程不在前台时，EXIT_READING 清单广播被 HyperOS Greezer 拒绝投递（dumpsys: SKIPPED reason: Greezer Denial，18:14:26/18:14:29 两条）。musemask 前台（设置页打开）时投递正常。设置页请求刷新路径下 musemask 本就在前台，不受影响；Muse 冷启动的 signalReport 若遇 musemask 冻结可能被丢弃，下一次上报补齐。建议：把 musemask 加入 HyperGreeze 白名单可消除此限制（未擅自改用户配置）。

## 回归

- 额度卡中文：Muse 设置页树读数「免费版 / 周限额重置时间：12月16日 / 额外的使用额度」，截图 quota-card-chinese-final.jpg。
- 自检：已激活 v1.0.2(102)、一致性检查（目标进程上报）：未发现矛盾项、出口 IP「美国 · 47.151.88.222 · 1 分钟前上报（Muse）」，截图 selfcheck-final.jpg。
- 999：force-stop 后 am start --user 999 --display 30，logcat `Loaded module com.an.musemask successfully`（pid 25444，uid 99910389），hook ok: exitIpWatcher / signalReport。
