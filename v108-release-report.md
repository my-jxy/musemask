# musemask v1.0.8 发布报告

日期：2026-12-16。起因：小号评审 v1.0.4–v1.0.7 挑出三处中等问题，小柠檬实测详情页返回键直回桌面；她拍板修完模拟器测试后直接发布，用应用自带检查更新试下载。

## 修复项

小号评审三处中等：

1. **出口读数按 userId 分键**：`ExitReadingReceiver` 存储键由 `exit_reading_<pkg>` 改为 `exit_reading_<userId>:<pkg>`，与 `signal_report_` 一致；读取端解析新键，旧键回退读 payload 里的 userId（升级不丢旧读数）。
2. **详情页三态**：`AppCheck` 由布尔改 `state`（0 正常 / 1 异常 / 2 未知）。无上报、无定位权限、读数为空、出口过期或检测失败、信号过期都归未知（灰点），只数 state=1 为「N 项异常」，未知单列「N 项待确认」；列表状态点与详情页同一口径。
3. **CSL ICCID 校验位**：`89854001234567890124` → `89854001234567890122`，Luhn 通过；新增单测覆盖全部 8 个运营商 ICCID。

低项顺手：

- 配置 JSON 损坏时 `parseAppProfiles` 返回 null 而非空表，种子指派（Claude/双开美国）兜底生效；合法 `{}` 仍尊重为空。
- 详情出口判定看新鲜度：过期/失败归未知并写明原因，与总览一致；列表出口行过期显示「出口已过期」。
- 999 双开行只在设备存在双开用户（user 999）时显示，无双开的手机不再恒显死行（反射读 UserHandle id，异常时保持旧行为）。

返回键 bug：详情页加 `BackHandler`，系统返回回应用列表，列表页返回才退出；顶栏在详情时显示返回箭头、标题换应用名。

## 模拟器测试（公司电脑 tartop35，API 35，debug 包）

- 单测 `testDebugUnitTest`：3 个用例全过（ICCID Luhn、坏输入拒绝、配置损坏种子兜底）。构建期公司电脑代理下不了 org.json，云端下 jar 播种本地 Maven 后通过（初始化脚本未入库）。
- 种子数据三态：Claude（时区故意错）列表与详情均「1 项异常」；Muse（无定位/空读数）「6 项待确认」；Instagram「1 项待确认」（仅出口未检测）；无双开用户时双开行不出现（0 行）。
- 返回键：详情页按返回回列表，列表页再按返回退出到桌面。
- 证据：`v108-evidence/list.png`、`detail-claude.png`（时区红、出口灰）、`after-back.png`。
- 模拟器无 LSPosed 框架，出口读数加载路径（需 remote prefs）在模拟器测不了，改真机验证（下）。

## 真机验证（Xiaomi 17，release 包覆盖装）

- 装前备份 v1.0.7 到 `/data/local/tmp/musemask-backup-107.apk`；999 已 install-existing 同步。
- 列表：Claude/Instagram/Muse 均为「1 项待确认」（出口过期/失败归未知，不再报红）；Muse·双开行在（双开用户存在）；一致性检查绿。
- Muse 详情：出口行灰显「已过期…点「请求刷新出口」重试」；走完请求→冷启 Muse→刷新后转绿「203.198.248.215 · HK · 刚刚检测，与画像国家一致」；prefs 出现新键 `exit_reading_0:com.facebook.aura`（分键生效）。
- 返回键：详情按返回回列表（截图哈希与列表一致）。
- 应用内检查更新：设置页点「检查更新」回「已是最新版（v1.0.8）」，机制读 GitHub `releases/latest`，与本次 Release 对齐。
- 证据：`v108-evidence/phone-detail-muse.jpg`、`phone-update-check.jpg`。
- 系统设置零改动：装机前后快照一致（息屏 60000、动画 1.0×3、字体 1.0、密度 479、亮度 255/自动 1）；收尾 adbd 0、岛 0、悬浮窗 0、虚拟屏已关。

## 发布

- 源码提交 `c75703d` 已推 GitHub main（远端回读一致）。
- Release：https://github.com/my-jxy/musemask/releases/tag/v1.0.8 ，资产 `musemask-v1.0.8.apk`（1,678,532 字节，签名证书 SHA-256 36724bee…0644 与现装一致）；`curl -IL` 回读资产链接 200、Content-Length 一致；`releases/latest` 回读为 v1.0.8。
- 应用内更新机制核实：读 `api.github.com/repos/my-jxy/musemask/releases/latest` 的 tag_name 比版本，点开跳 Release 页下载资产——本次发布即按此机制，无需适配。
- 公司电脑签名材料（keystore + properties）构建后已删除。

## 回滚点

- 手机备份包 `/data/local/tmp/musemask-backup-107.apk`。
- GitHub Release v1.0.7 之前的版本未发过 Release（v1.0.8 为首个正式 Release）；回滚装备份包即可。
