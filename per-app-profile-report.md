# musemask 按应用自定义画像报告（v1.0.5）

日期：2026-12-16。起因：小柠檬拍板「改成应用可以自定义画像，比如 Claude 现在没跟着一起香港了，他应该美国才对」。

## 设计

- 配置结构：remote prefs 新增 `app_profiles_json`，映射键 `"<userId>:<包名>"` → 预设 id。同一包名在不同用户（0/999）可分别配置。
- 钩子取画像：`MuseMaskModule.readConfig` 按目标包名 + userId（uid/100000）查映射；无映射走全局默认画像。musemask 自身进程走默认画像，自作用域自检不变。
- 信号上报：报告 JSON 新增 `profileId`、`userId`；`ExitReadingReceiver` 存储键改 `signal_report_<userId>:<pkg>`，避免双开与主空间同包名互相覆盖。
- 设置界面：画像页新增「按应用画像」区，列出作用域内应用（Claude、Muse、Muse·双开），每应用下拉可选「跟随默认 / 各预设」；主页新增「各应用画像」区，显示每应用当前画像与最近读数。风格沿用现有 Miuix 参数。
- 预设库保持 9 个（含香港·中环）。默认画像 = 香港·中环（主号 Muse 现行）。

## 迁移与种子指派

- 旧全局配置（`profile_id` 等）保留为默认/兜底，不动。
- 首次打开新版设置界面时，若 `app_profiles_json` 不存在，写入种子映射：
  - `0:com.anthropic.claude` → `us-los-angeles`
  - `999:com.facebook.aura` → `us-los-angeles`
- 作用域现状核实（modules_config.db mid 545）：musemask(0,999)、com.facebook.aura(0,999)。Claude 原不在作用域内（模块未加载，读真实信号）；本次经 Vector 管理器界面勾选 Claude 并应用，Claude 下次启动起模块生效。

## 验证证据（2026-12-16 真机）

构建：公司电脑串行构建（限堆 2GB、max-workers=2、nice、--offline），BUILD SUCCESSFUL；apksigner 验签 V2 通过，versionCode 105 / versionName 1.0.5。装机前备份现包 `/data/local/tmp/musemask-backup-104.apk`。

三处信号上报回读（musemask_exit.xml）：

| 应用 | profileId | 坐标 | 时区 | 运营商 |
|---|---|---|---|---|
| Muse 主空间（0:com.facebook.aura） | hk-hong-kong | 22.28189, 114.15830 | Asia/Hong_Kong | CSL 45400 |
| Claude（0:com.anthropic.claude） | us-los-angeles | 33.96500, -118.03600 | America/Los_Angeles | AT&T 310410 |
| Muse 双开（999:com.facebook.aura） | us-los-angeles | （无定位权限） | America/Los_Angeles | AT&T 310410 |

- 自作用域自检：主页「一致性检查：未发现矛盾项」，定位/时区/语言/运营商均为香港读数，全绿。
- 界面证据：`per-app-evidence/home-per-app.jpg`（各应用画像区：Claude 美国·洛杉矶、Muse 香港·中环、Muse·双开 美国·洛杉矶）。
- 已知显示局限：主页「Muse·双开」读数显示「暂无读数」——999 的信号上报存 999 的 musemask prefs，主空间界面读不到；prefs 实证 999 已上报美国画像。Claude 行时间标签读旧键显示「1 天前」，坐标为新读数。

## 系统设置快照

装机前后对比：息屏 60000、动画缩放 1.0、密度 override 479 均不变；亮度 36→37（自动亮度漂移，本轮未发任何亮度命令）。收尾：adbd 端口 0、岛 0、悬浮窗 0、虚拟屏已关。

## 回滚点

- 手机备份包：`/data/local/tmp/musemask-backup-104.apk`（v1.0.4），`adb install -r` 即可回退；回退后 `app_profiles_json` 被旧版忽略，全局画像仍香港。
- 源码：本地提交 `a5f95d9`（v1.0.5，5 文件 +284/-10），未推 GitHub、未发 Release，等小柠檬逐版确认。上一版 `428eb07`（v1.0.4）。
- 作用域变更：Claude 已加入 musemask 作用域；如需撤销，在 Vector 管理器取消勾选即可。
- 构建环境备注：公司电脑 10:07 死机重启后恢复；云电脑本地 Gradle 因 Java 回环连接被沙箱拦截无法构建，Simular Box 备用构建已停用并休眠，签名材料未离开本机与公司电脑（公司电脑上临时 keystore 已删除）。
