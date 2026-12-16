# 主号切香港报告（2026-12-16）

范围（小柠檬 09:44 CST 拍板，后两次纠正）：仅主号 musemask 切香港；FlClash 由小柠檬手动切（主组默认已是香港，只需把 Muse 分流切过去）；小号维持美国不动；FakeLoc 与打卡脚本不动（FakeLoc 继续管钉钉打卡与 IG/Threads/抖音，恢复点 Whittier 不变）。

## 完成项

### 1. musemask v1.0.4 构建与装机
- 源码补丁核实：ProfileCatalog 新增 CSL 运营商（454-00）与「香港·中环」预设（22.2819, 114.1583、Asia/Hong_Kong、zh-HK、HKBN-5G）；SettingsActivity 补 hk 旗标/时区/语言文案。版本 103/1.0.3 → 104/1.0.4，本地提交 `428eb07`（未推 GitHub、未发 Release，等小柠檬逐版确认口径）。
- 公司电脑串行构建（可用内存 6.8G，限堆 2G、max-workers=2、nice）：assembleRelease 成功。首轮因 v103 构建树缺 keystore.properties 产出未签名包，已从正本 ~/workspace/musemask-private/ 传签名材料重建，构建后已删除公司电脑上的 keystore 与 properties。
- 签名核对：新包证书 SHA-256 与现装 v1.0.3 一致（36724bee…0644），可覆盖升级。
- 装机前备份：现装 1.0.3 包已备到手机 /data/local/tmp/musemask-backup-103.apk（sha256 前缀 959e8a0677221120）。pm install -r 成功，回读 versionName 1.0.4。

### 2. 切香港预设与自检
- 虚拟屏（display 126）操作：画像页选「🇭🇰 香港 · 中环」→ 保存画像（提示「已保存。重启目标应用后生效」）。中途发现预设点选只暂存、必须点「保存画像」才落盘（首次未保存被强停打回，已纠正）。
- 强停重开 musemask 后主页自检全绿：「已激活」「一致性检查：未发现矛盾项」；定位香港·中环（22.28190, 114.15830）、时区 Asia/Hong_Kong、语言 zh-HK、运营商 CSL 45400。截图证据 hk-switch-evidence/selfcheck-hk.jpg。
- 重启主空间 Muse（com.facebook.aura，仅 user 0，未动 999）：musemask 信号上报回读 lat 22.2819、lng 114.1583、tz Asia/Hong_Kong、sim CSL 45400、WiFi HKBN-5G——Muse 进程内香港画像已生效。主聊天消息挂载坐标变香港待小柠檬下一条消息由主聊天回读确认。

### 3. 小号维持美国（未动，复核通过）
- 公司电脑 mihomo US-RELAY 节点与 muse.ai 规则未改（config 回读确认）；muse-cli 隧道重建后 status 正常返回（隧道曾断，已按既有命令重建）。
- 999 mihomo US04 未动。注：musemask 画像为全局单画像，999 里的小号定位读数会随全局画像变香港，但其网络出口仍走 US04 美国——定位与出口不一致这一点请主聊天知悉（小柠檬口径是小号网络维持美国）。

### 4. FakeLoc 与打卡（按纠正未改）
- 中途曾尝试给 FakeLoc 加香港收藏点（坐标输入框被 type 注入弄乱，未保存），已强停丢弃并复核：fakeloc_local.xml 仍 33.965/-118.036、虚拟定位运行中、字段干净。打卡脚本 dingtalk-checkin.py 未改，恢复点维持 Whittier。

## 设置快照（本轮改过的系统设置：无）
装机前/后逐项一致：亮度 37、自动亮度 1、息屏 60000、font 1.0、density override 479、动画三项 1.0。
收尾：phone.sh down 完成（adbd port=0、island_left=0、float_left=0）。

## 待办
- FlClash：小柠檬手动把 Muse 分流（AI 组）切香港家宽 01 后，主聊天验证主号出口 IP 为香港、倍率 ×1。
- musemask v1.0.4 是否推 GitHub / 发 Release，等小柠檬确认（本地提交 428eb07 已备）。
- 主聊天挂载坐标变香港的回读确认（下一条消息）。

## 回滚点
- musemask：画像页切回「美国 · 洛杉矶 (Whittier)」保存 + 重启 Muse；或装回备份包 /data/local/tmp/musemask-backup-103.apk。
- FlClash：切回美国-家宽 04（小柠檬手动）。
