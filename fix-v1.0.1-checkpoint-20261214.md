# musemask v1.0.1 修复检查点（2026-12-14，公司电脑硬卡死停手时）

## 状态总览
- 源码修改：全部完成（云电脑 ~/workspace/musemask/，未提交、未推送）。
- 构建：未成功。公司电脑构建三次失败后硬卡死（SSH banner 超时、尾网失联），已停手等主聊天通知恢复。构建日志在公司电脑 /tmp/musemask-build.log（恢复后可看）。
- 真机验证：未开始。现装 debug 包已备份到手机 /data/local/tmp/musemask-backup-v100-debug.apk（18,343,311 字节，2026-12-14 14:42 CST 备份）；手机未动（adbd 0、accessibility_enabled=1、未开虚拟屏）。
- 发布：未发布（按要求等小柠檬确认）。

## 逐条修复状态

### 1. EXIT_CHECK 广播鉴权 ✅ 代码完成
核实属实：MuseMaskModule.registerExitCheckReceiver 原为 RECEIVER_EXPORTED 且不验发送方，echo/geo URL 与 ts 全信 payload。
改法（MuseMaskModule.java）：
- API 34+ 反射 getSendingPackage() 须为 com.an.musemask（直接调用编译不过，已改反射，与 ExitReadingReceiver 同写法）。
- 全 API 验令牌：intent extra "token" 须等于远程偏好 channel_token（设置应用生成，16 字节随机 hex）。
- echo/geo 不再读广播 extras，改读远程偏好（只有设置应用可写），令牌泄漏也打不了任意地址。
- 时间戳：ts > now+120s 直接拒绝且不更新 exitIpHandledTs；handledTs 钳到 min(ts, now)；偏好路径同样钳制未来时间戳。
- 设置侧：ensureChannelSecrets() 在服务绑定与请求出口时生成令牌+probe 键，广播只带 ts+token。
- ExitReadingReceiver 同步加令牌校验：令牌镜像存本地偏好 musemask_channel；已存令牌时不匹配即丢；未生成令牌的引导窗口只接受 API 34+ 系统验证的发送方，34 以下 payload 一律丢（覆盖第 6 条小项）。
- 出口读数与信号上报广播均已带令牌 extra。

### 2. ICCID 校验位 ✅ 代码完成，脚本验证通过
核实属实：六个新运营商 Luhn 全不过，AT&T 正确。已逐个重算最后一位：
- Rogers 89302720123456789012 → …018
- EE 89443012345678901234 → …033
- Vodafone DE 89490212345678901234 → …032
- docomo 89811012345678901234 → …031
- Singtel 89650112345678901234 → …032
- Telstra 89610112345678901234 → …036
全量脚本验证：7 个 ICCID + 3 个 IMEI 全部 Luhn 通过（脚本输出见本检查点末尾）。脚本曾把两个 IMSI 误报 BAD——IMSI 无校验位要求，非问题。

### 3. Pixel 8 / S24 SDK 对齐 ✅ 代码完成（查证后升级指纹）
核实属实。两机型均查到 Android 17 官方固件，已升级：
- Pixel 8：google/shiba/shiba:17/CP4A.261105.040.A1/16581829:user/release-keys（Google OTA 元数据记录，otachecker.com/ota/3563，补丁 2026-11-05、sdkLevel 37）；bootloader ripcurrent-17.0-16581829（按 ripcurrent-<版本>-<incremental> 模式，17.0 有 P9P 与 shiba beta 两例实证）；radio g5300i-260317-260505-B-15346003（2026 年 8/9 月构建实证，11 月构建基带未单独查证，报告须注明）；buildTime 用 OTA timestamp 1791850580。
- Galaxy S24：固件 S921BXXSIEZJ1（One UI 9.0 / Android 17，SamFrew 记录：build number CP2A.260605.016.S921BXXSIEZJ1、补丁 2026-10-05、modem 同 PDA、构建日 2026-10-13）；指纹按三星标准 brand/product/device:release/id/incremental 形式由已查证部件拼装：samsung/e1sxeea/e1s:17/CP2A.260605.016.S921BXXSIEZJ1/S921BXXSIEZJ1:user/release-keys（完整字符串未在公开页直接查到，报告须注明拼装依据）。
两预设 RELEASE 均为 17，与 SDK_INT 37 对齐，无需 UI 标注。

### 4. musemask.probe 随机键 ✅ 代码完成
核实属实。改法：键名 musemask.probe.<8 位随机 hex>，设置应用生成存远程偏好 probe_key；模块钩子按「musemask.probe」前缀触发时现读偏好比对全键，旧固定键不再答 "1"；SignalCollector.setProbeKey 同步（模块在 currentProbeKey() 时注入）。

### 5. 出口兜底绕过配置 ✅ 代码完成
核实属实。改法：queryExitIp 中任一接口（回显或归属）与默认不同即视为自定义，禁用 ipinfo.io/checkip.amazonaws.com 兜底回显与 ipinfo 归属兜底；设置页出口节新增明说文案（「接口保持默认时，主接口查不到会自动再问两个备用服务：ipinfo.io 和 checkip.amazonaws.com。只要你改了回显或归属接口，就只用你填的，不再问备用服务。」——humanizer-zh 检查点待过，文案为平实说明句，预计可过，恢复后走一遍技能确认）。

### 6. 小项
- ExitReadingReceiver 34 以下信任 payload：已被第 1 条令牌机制覆盖 ✅。
- 5 秒轮询退避 ✅：空闲时 5s→30s 翻倍退避，处理到请求重置 5s；广播唤醒路径保留即时性。
- IMEI TAC ✅：Pixel 8 换 35612569（公开 TAC 库 FCCID.io/TAC/35612569，GKWS6）；S24 换 35145542（FCCID.io/TAC/35145542，SM-S921B/DS）。IMEI 经 imeiWithLuhn 生成，全量验证通过。

### 追加条目：额度卡英文（Locale 路径）⏳ 诊断代码已加，未复现
- 已加临时诊断：Locale.getDefault / getDefault(Category) / LocaleList.getDefault 在返回伪装值时记录去重调用链（Log.i "MuseMaskDiag" 前缀 locale-spoofed caller，取前 6 帧，过滤模块与钩子帧），标记 TEMP-DIAG，验完移除。
- 待办：构建 debug 包 → 装真机（备份已备）→ 虚拟屏打开 Muse 设置页复现 → logcat 抓 MuseMaskDiag 定位额度卡调用方 → 精确白名单（按调用方类名匹配，不放宽网络层）→ 验证额度卡中文、自检语言行仍伪装值、目标上报不变 → 移除诊断日志重构建。

## 版本与构建
- versionCode 100→101、versionName 1.0.0→1.0.1 已改（app/build.gradle.kts）。
- 构建失败记录：①getSendingPackage 直接调用编译错误（已改反射）；②validateSigningRelease 找不到 keystore（storeFile 相对 app/ 解析，已改绝对路径 /home/bxn/musemask/release.keystore）；③第三次构建期间公司电脑硬卡死，SSH 经 ecs-jump 反复 Broken pipe 后 banner 超时。
- 签名材料：release.keystore 与 keystore.properties 已传到公司电脑 ~/musemask/（600），构建完成后必须删除；云电脑 /tmp/ks.properties 待删。keystore 正本 ~/workspace/musemask-private/。
- 公司电脑内存：构建时可用 2.2–4.4GB（有其他分身并行用机），恢复后按主聊天调度串行构建。

## 恢复后下一步（按序）
1. 主聊天确认公司电脑恢复后：串行构建 assembleRelease + assembleDebug（JAVA_HOME=$HOME/jdk21、ANDROID_HOME=$HOME/android-sdk、限堆 2GB/max-workers=2/nice、先查 free）。
2. 拉回 APK：release 候选包算 SHA-256、验签名证书与 v1.0.0 一致（36724bee…）；debug 包推手机验证。
3. 真机验证（虚拟屏、收尾核干净）：装 debug（覆盖现装同签名）→ 自检全绿 → adb 发无令牌 EXIT_CHECK 广播验不触发 fetch（logcat 无 exitIp 查询）→ 带令牌正常路径通 → 自定义回显接口时无兜底请求（日志证据）→ 额度卡诊断复现与白名单修复 → 移除诊断日志重构建复验 → 恢复现装备份包。
4. 写 fix-v1.0.1-report.md（含额度卡追加节）+ release-notes-v1.0.1.md（过 humanizer-zh）；提交推 main（提交者 252670567+my-jxy@users.noreply.github.com，GIT_ASKPASS cat ~/workspace/github-pat.txt、用完删脚本）；删公司电脑与云电脑签名临时材料。
5. 汇报候选包 SHA-256 等小柠檬确认再发布；不碰 master 分支。

## Luhn 全量验证脚本输出（2026-12-14）
```
ICCID 89014103211118510720 OK
ICCID 89302720123456789018 OK
ICCID 89443012345678901233 OK
ICCID 89490212345678901232 OK
ICCID 89811012345678901231 OK
ICCID 89650112345678901232 OK
ICCID 89610112345678901236 OK
IMEI  356125690000018 OK
IMEI  351455420000011 OK
IMEI  356938035643809 OK
（脚本另报两条 IMSI BAD，IMSI 无校验位，不计）
```
