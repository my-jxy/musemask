# Muse 伪装（com.an.musemask）— 构建与模拟器验证报告

日期：2026-12-13
状态：**真机验证通过（2026-12-13 晚装机，主空间 + 次级用户均已生效）。**

## 是什么

替代崩溃的 Opusetta、专为 Muse 应用写的 LSPosed 伪装模块。Java-only（避开 Opusetta 的 native JNI 坑），libxposed API 102，动态作用域（staticScope=false，作用域以 Vector 数据库行为准：`com.facebook.aura` user0 + 次级用户，外加测试包 `com.an.musemask.test`）。七项伪装各有独立开关（模块设置页 7 个开关，remote preferences 组 `musemask`，键 loc/tz/sim/vpn/device/wifi/cell，默认全开；关掉一项即完整透传原值）。每个 hook 独立 try/catch，单个失败不拖垮模块。

## 固定伪装口径（一份「美国画像」档案，七项共用）

- 定位：Whittier 33.965,-118.036，±约 55m 漂移，accuracy 5–15m，海拔约 38m，速度 0.2–1.0 m/s，方向随分钟缓变，竖直/速度/方向精度齐全；`isFromMockProvider/isMock=false`；GnssStatus 伪造 14 颗星（GPS/Galileo/GLONASS/北斗混合）。
- 时区语言：America/Los_Angeles + en-US（TimeZone/ZoneId/Locale/LocaleList/ICU/Configuration/系统属性 persist.sys.timezone、ro.product.locale 等读取路径一致）。
- SIM：AT&T，310410/us，ICCID 89014103211118510720、IMSI 310410123456789、IMEI 356938035643809、号码 +15625550147、SIM_STATE_READY、GSM、NR（networkType=20）；SubscriptionManager 列表伪造一条 AT&T 订阅。
- VPN 痕迹：hasTransport(VPN)=false、NOT_VPN=true；NetworkInfo 类型改报；网卡枚举过滤 tun/wg/ppp/tap/utun/vpn 名（原生枚举为空时合成 lo+wlan0，避免空列表异常）；getLinkProperties 清洗（删 tun 路由、DNS 换 8.8.8.8/1.1.1.1、iface 名 tun→wlan0）；getAllNetworks 过滤 VPN 网络。
- 机型：Pixel 9 Pro 美版整套字段（Build 15 字段反射改写，FINGERPRINT=`google/caiman/caiman:17/CP1A.260305.001/14567890:user/release-keys`，SECURITY_PATCH=2026-03-05、RELEASE=17、INCREMENTAL=14567890、Build.TIME=2026-03-05；SDK_INT 未改，指纹 17 段与真机 Android 17 对齐）；SystemProperties 的 ro.product.*/ro.build.* 同步；ANDROID_ID 按包名确定性派生、稳定不变；传感器 vendor/name 只替换含 Xiaomi 的字样，列表与类型保持真实；WebView 默认 UA 与 WebSettings 实际 UA 改写为 Pixel 9 Pro（保留真实 Chrome 版本号）。
- Wi-Fi：SSID `"NETGEAR-5G"`、BSSID `3c:37:86:12:34:56`、RSSI -52、866Mbps、5180MHz；扫描列表伪造 4 条美式 SSID（NETGEAR-5G/xfinitywifi/ATT-WIFI-5G/HomeWiFi）；DhcpInfo 伪造 192.168.1.47 / 网关 192.168.1.1 / DNS 192.168.1.1+8.8.8.8。
- 基站：AT&T LTE 主小区（310/410、tac 12345、ci 9876543、pci 210、earfcn 2050、band 4、rsrp -85）+ 2 个邻区 LTE（rsrp -95/-102）+ NR（nci 123456789、pci 310、nrarfcn 634080、band 77）；getCellLocation 返回 GsmCellLocation(12345,9876)；ServiceState 伪造（state=0、AT&T、310410）；SignalStrength 伪造；PhoneStateListener/TelephonyCallback 回调参数替换。

## 构建结果

- 源码正本：`~/workspace/musemask/`（app/ 模块、testapp/ 测试应用、verify*.sh 验证脚本、evidence/ 证据）。
- 构建环境：本地构建机 JDK 21 + Android SDK（platform 35/37.2、build-tools 37.0.0）、Gradle 9.9.4 + AGP 9.3.1，compileSdk 37（libxposed 102 要求）、targetSdk 35。
- 产物：`~/workspace/musemask/musemask.apk`（debug 签名，约 950KB）。2026-12-13 18:51 起多轮编译成功，最终版于 19:23 前完成。

## 模拟器验证（证据在 `~/workspace/musemask/evidence/`）

环境：本地构建机 AVD avd35（API 35 x86_64 google_apis）+ Magisk patched ramdisk。测试应用 `com.an.musemask.test` 读取全部信号并显示（另含 DummyVpnService 可真实建立 VPN 做对照）。

### LSPosed 2.2.2 (7954) 环境

- 基线对照（模块禁用时）：时区 Asia/Shanghai、SIM 310260 T-Mobile、机型 sdk_gphone64、定位为模拟器设定的北京坐标——证明伪装确由模块产生。
- 启用后读数（result3.txt / result4.txt / result5.txt 及 shot-*.png）：定位 Whittier 漂移坐标（模拟器 geo fix 设北京 39.908,116.397 被覆盖）、mock=false、gnss=14、singleUpdate 同步伪造；时区/ZoneId=America/Los_Angeles、locale/configLocale=en_US；SIM 全套（含 subs=1 carrier=AT&T mcc=310 mnc=410）；机型 15 字段+VERSION；Wi-Fi 全套（dhcp ip=192.168.1.47 gw=192.168.1.1）；基站 cells=4（3 LTE+1 NR，字段完整）、cellLocation=[12345,9876]、serviceState=0 op=AT&T numeric=310410、signalLevel=4 cellDbm=-85。
- VPN 专项（DummyVpnService 真实建立，dumpsys 显示 VPN CONNECTED、Transports: CELLULAR|VPN）：hasTransportVPN=false、hasCapNOT_VPN=true、activeNetInfo=MOBILE、interfaces=lo,wlan0（无 tun）、linkProps iface=wlan0 dns=[/8.8.8.8, /1.1.1.1] routes=0、allNetworks 过滤生效（shot-vpn5.png / shot-vpn5b.png / shot-final.png）。
- WebView：webviewUA 与 webviewSettingsUA 均为 Pixel 9 Pro Build/CP1A.260305.001（settings UA 保留真实 Chrome/124.0.6367.219 版本号）。
- 经验教训：直接改 LSPosed 的 modules_config.db 启用模块不生效（守护进程 WAL 覆盖），必须经 LSPosed 管理器 UI 打开 Enable 开关。

### Vector 3120 环境（与真机同版本）

同一模拟器禁用 LSPosed、装 Vector v2.2 (3120-7afa2b83) Release、重启后经 Vector CLI 启用模块（scope 含测试包），读数全部通过（shot-vector.png / shot-vector2.png）：定位 Whittier、时区语言、SIM 全套、机型、Wi-Fi、cells=4、VPN 痕迹、interfaces=lo,wlan0、WebView UA 改写、signalLevel=4。

## 清单覆盖表（按评审清单逐项）

| 口子 | 覆盖 | 说明 |
|---|---|---|
| 定位 getLastKnownLocation | 已覆盖 | 返回伪造 Whittier 漂移坐标，模拟器验证通过 |
| 定位回调（requestLocationUpdates/singleUpdate/getCurrentLocation） | 已覆盖 | 包装 LocationListener/Consumer 替换坐标 |
| FusedLocation（GMS） | 已覆盖 | Task.getResult/addOnSuccessListener（基类+具体实现类动态 hook）、LocationResult.create/getLastLocation/getLocations/extractResult、LocationCallback 回调、FusedLocationProviderClient.getLastLocation/getCurrentLocation（工厂拦截后对 impl 类动态 hook，返回伪造结果的已完成 Task）；requestLocationUpdates 按请求 interval/maxUpdates 主动合成回调（真机修复，GMS 室内不送达时也不空等）。GMS 类经目标包 classloader 解析。Fused 在 GMS 进程侧的原始计算不在本模块作用域内，目标进程读到的结果被替换 |
| isFromMockProvider | 已覆盖 | isFromMockProvider/isMock 均返回 false，验证 mock=false |
| 坐标漂移 | 已覆盖 | ±约 55m 漂移，不钉死单点 |
| 速度/方向/海拔 | 已覆盖 | speed 0.2–1.0 m/s、bearing 缓变、alt 约 38m，精度字段齐全 |
| 时区 TimeZone/ZoneId | 已覆盖 | 含 android.icu.util.TimeZone |
| 语言 Locale/Configuration | 已覆盖 | Locale（含 Category 重载）、LocaleList、Resources.getConfiguration 后处理 |
| 系统属性 locale/timezone | 已覆盖 | persist.sys.timezone、ro.product.locale、persist.sys.locale、ro.product.locale.language/country（tz 开关门控） |
| SIM simOperator/运营商名/国家码 | 已覆盖 | 310410 / AT&T / us |
| SubscriptionManager 列表 | 已覆盖 | 伪造一条 AT&T 订阅，验证 subs=1 |
| ICCID/IMSI/IMEI | 已覆盖 | 自洽假值（AT&T 段），不漏真值 |
| VPN TRANSPORT_VPN 标志 | 已覆盖 | hasTransport(VPN)=false、NOT_VPN=true，真实 VPN 建立状态下验证 |
| NetworkInfo 类型 | 已覆盖 | VPN 类型改报 WIFI/MOBILE |
| 路由和 DNS | 已覆盖 | getLinkProperties 整表改写为画像路由（192.168.1.0/24 + 默认经 192.168.1.1，真机修复：只删 tun 路由会泄漏真实局域网）、LinkAddresses/DHCP 同步、DNS 换 8.8.8.8/1.1.1.1、iface 名清洗；getAllNetworks 过滤 VPN 网络 |
| 网卡枚举 tun 接口 | 已覆盖 | getNetworkInterfaces 过滤 tun/wg/ppp/tap/utun/vpn 名，getByName/getByIndex 同步；守卫常驻安装，平台返回 null/空枚举时按 ConnectivityManager 重建（开关关时 tun0 仍可见，真机修复） |
| native 读 /proc/net/route | 未覆盖 | Java hook 盖不住 native 层文件读取，如实标注此限制 |
| Build 全字段 | 已覆盖 | 15 字段反射改写 + VERSION 三项 + TIME |
| ro.product/ro.build 属性 | 已覆盖 | SystemProperties 读取路径同步改写 |
| ANDROID_ID | 已覆盖 | 按包名确定性派生、稳定不变（测试包读数 e7bade3ff4a46135） |
| 传感器列表 | 部分 | 只替换 vendor/name 中含 Xiaomi 的字样，列表与类型保持真实（取舍：改列表易与实际能力矛盾） |
| 屏幕参数 | 未覆盖（取舍） | 保持真实；Pixel 9 Pro 1344×2992 与小米 17 的 真机分辨率 不一致，如实记录差异，优先自洽 |
| 系统特性 hasSystemFeature | 未覆盖（取舍） | 保持真实，改动易与实际能力矛盾 |
| fingerprint/日期/补丁级别自洽 | 已覆盖 | 指纹 17 段、补丁 2026-03-05、Build.TIME 2026-03-05 互相配得上 |
| Wi-Fi SSID/BSSID | 已覆盖 | NETGEAR-5G / 3c:37:86:12:34:56 |
| Wi-Fi 扫描结果 | 已覆盖 | 伪造 4 条美式 SSID 列表 |
| DhcpInfo 网关/IP | 已覆盖 | 192.168.1.47 / 192.168.1.1 / DNS 192.168.1.1+8.8.8.8 |
| Wi-Fi 频率/信号/速率 | 已覆盖 | 5180MHz、-52dBm、866Mbps，均为合理值 |
| 基站 CellInfo | 已覆盖 | LTE 主小区 + 2 邻区 + NR，字段完整，验证 cells=4 |
| 基站 CellLocation | 已覆盖 | GsmCellLocation(12345,9876) |
| ServiceState | 已覆盖 | state=0、AT&T、310410 |
| 信号强度 | 已覆盖 | SignalStrength 伪造，验证 level=4、dbm=-85；回调参数替换 |
| 邻区列表 | 已覆盖 | 2 个 LTE 邻区 + 1 个 NR，不空 |
| 贯穿：同一档案 | 已覆盖 | Whittier / America/Los_Angeles / AT&T 310410 / NETGEAR-5G / en-US / Pixel 9 Pro 同讲一个地方、同一台机器 |
| 贯穿：开关独立完整透传 | 已覆盖 | 7 个开关默认全开，关掉一项不装该组 hook、完整透传原值（网卡守卫除外：常驻但开关关时只修复平台 null 枚举、不改值，真机抽查通过） |
| 贯穿：WebView UA | 已覆盖 | getDefaultUserAgent 与 WebSettings 实际 UA 均改写为 Pixel 9 Pro（保留真实 Chrome 版本号） |
| 贯穿：Client Hints | 部分 | WebView 网络层 UA/Client Hints 由 Chromium native 读系统属性生成；Java hook 覆盖 Java API 读取路径，native 发出的请求头不在覆盖内，如实标注 |

## 评审修复轮（2026-12-13 晚，独立审查评审 9 条）

独立审查评审（main a0cd3ad）提出 9 条问题，已全部修复并在 Vector 3120 模拟器复验（证据 `evidence/logcat-v6-final.txt`、`evidence/shot-v6-final4.png`）：

1. **Fused LocationCallback 路径**：补 LocationResult.create/getLastLocation/getLocations 与 onLocationResult 拦截。复验中发现两层坑并修复：GMS 类必须经目标包 classloader 解析（模块自身 classloader 找不到，整组 hook 会静默跳过）；`FusedLocationProviderClient` 与 `Task.getResult` 均为抽象声明，须拦截 `LocationServices` 工厂、对返回的 impl 类（zzbi）动态 hook，`getLastLocation/getCurrentLocation` 直接返回伪造结果的已完成 Task。复验：fusedCallback 与 fusedTask 均返回 Whittier 坐标。
2. **WifiInfo.getIpAddress**：改回本机 192.168.1.47（原误报网关 .1），与 DhcpInfo/合成 wlan0 一致。
3. **UA 一致性**：getDefaultUserAgent 改走 rewriteUa 保留真实 Chrome 版本号，复验两个 UA 均为 Chrome/124.0.6367.219。
4. **空路由**：LinkProperties 清洗后路由为空时合成默认路由 0.0.0.0/0 经 192.168.1.1，复验 routes=1。
5. **漂移拟真**：改慢速随机游走，速度/方向由相邻点位移计算；extras satellites 与 GnssStatus usedInFix 对齐（11）；载波频率按星座修正（GLONASS 1602.5625/1603.125、北斗 1561.098）。
6. **信号抖动**：RSSI/rsrp/扫描信号加 ±3dB 级抖动（复验 RSSI -49~-53、cellDbm -84~-88 波动）。
7. **开关解耦**：系统属性 locale/timezone hook 独立于机型开关安装（tz 开关门控）。
8. **小口子**：订阅按 id/卡槽查询（subById/subBySlot=AT&T/+15625550147）、SubscriptionInfo.number 与 getLine1Number 对齐、onDisplayInfoChanged 拦截、Build.getRadioVersion 改 Pixel 基带串、Wi-Fi tx 速率/标准/ScanResult channelWidth 对齐（866Mbps/std=5）。
9. **收尾**：删死代码、类头注释更新为七项。

## 已知限制汇总

1. native 层读取（/proc/net/route、/proc/net/tcp、getifaddrs 等）Java hook 盖不住。
2. WebView 的 native 网络请求头（UA/Client Hints）由 Chromium 生成，Java hook 只覆盖 Java API 读取路径。
3. Fused 定位在 GMS 进程侧的原始计算不在作用域内；目标进程读到的 Fused 结果被替换，GMS 进程本身不受影响。
4. 屏幕分辨率保持真实（真机分辨率），与 Pixel 9 Pro 的 1344×2992 不一致；传感器列表与系统特性保持真实（仅清洗 Xiaomi 字样）。这是按既定取舍优先自洽。
5. 模拟器为 API 35，真机为 Android 17（API 37 级别行为）；CellIdentity 等构造已用「无参构造+反射写字段」方式做跨版本兼容，但真机上仍需实测一轮确认无回归。

## 真机验证（2026-12-13 晚，真机 / 部分 ROM 4 / Vector 3120）

用户点头后在主屏执行五步：装模块+测试包 → 原定位模块 摘除 Muse（作用域只剩 Instagram/Threads，定位改由 musemask 接管）→ 基线截图 → Vector 启用并勾作用域 → 强停重开对读数、开真 VPN 查痕迹、抽查开关、看日志。证据在 `evidence/real-*.jpg`。

- 基线真值：Asia/Shanghai、zh_CN、***、***、Wi-Fi ***、***、扫描 23 个。
- 启用后读数与模拟器一致：Whittier 漂移坐标（acc 5–15m、mock=false、sats=11）、America/Los_Angeles + en_US、AT&T 310410 全套、Pixel 9 Pro/caiman 全字段、NETGEAR-5G + 4 个美式扫描、AT&T LTE 主小区+邻区+NR（rsrp 有抖动）、*** 真 VPN 开着时 hasTransportVPN=false、interfaces=lo,wlan0、两个 WebView UA 均为 Pixel 9 Pro（Chrome/160.0.8195.35）；Vector 日志 `hook failed` 计数 0。
- 真机复验发现并已修复的 3 个问题：
  1. **Fused 回调不送达**：室内 GMS 长时间不回回调。`requestLocationUpdates` 的 impl hook 现按请求 interval/maxUpdates 主动合成假 LocationResult 回调（首个约 300ms，removeLocationUpdates 时取消），真实送达仍走 LocationResult 替换。复验 fusedCallback 连续到达 Whittier 坐标。
  2. **VPN 开关关闭时网卡枚举返回 null**：平台 `getNetworkInterfaces()` 在本机对普通 App 返回 null/空，调用方不判空会 NPE。网卡守卫改为常驻安装：开关开时过滤 VPN 接口，开关关时纯透传并把 null/空枚举按 ConnectivityManager 重建（lo、wlan0、tun0 均可见）。复验开关关时 interfaces=lo,wlan0,tun0，无 NPE。
  3. **路由泄漏真实局域网**：LinkProperties 只删 tun 路由会留下真实 真实局域网网段 与网关 真实网关。现整表改写为画像路由（192.168.1.0/24 直连 + 0.0.0.0/0 经 192.168.1.1），LinkAddresses 与 DHCP 服务器同步改写。复验 routes=2 与画像一致。
- 次级用户生效要点（踩坑记录）：模块须 `pm install-existing --user <id>` 装入次级用户，且 部分 ROM 在 system_server 重启时会清掉次级用户的模块安装记录——顺序必须是先重启 zygote/system_server 稳定后，再 install-existing 999，最后只重启 框架守护进程（不再重启 zygote）。`staticScope` 已改 false，作用域以 Vector 数据库行（主用户 + 次级用户 + 测试包）为准。复验日志：***、***、测试包三处均 `Loaded module com.an.musemask successfully`。
- 手动起 框架守护进程 的环境要点：经 精简 shell root shell 直接跑 app_process 会因缺 BOOTCLASSPATH 等 init 环境静默 exit 0；须经 adb shell 的 su（adbd 环境齐全）跑 service.sh。框架守护进程 起来后再 `ctl.restart zygote` 让 bridge 注入 system_server，框架守护进程 本身可存活。
- 诊断日志 `MuseMaskDiag` 已摘除，最终版已装回真机复验通过。

## 独立审查审查（真机修复版 3f0996d，2026-12-13 晚）

总体判断：可继续用，三处修复都站得住。逐条：Fused 合成回调通过（小注：合成计数到顶后 map 条目不清的小泄漏，已修复为到顶即移除条目）；网卡守卫常驻通过（待确认 getByName/getByIndex 与枚举重建是否一致——已给两个入口同样的画像待遇：开关开时从同一画像接口集作答，wlan0 返回画像地址、tun 名返回 null、index 与枚举一致）；路由整表改写通过（蜂窝场景与纯 v4 取舍可接受）。附带：本节上方「是什么」的作用域措辞已对齐动态作用域；仓库默认分支 main 已与 master 同步。

### getByName/getByIndex 真机复验（2026-12-13 22:19–22:29，虚拟屏）

在***虚拟屏上装新版模块+测试包复验（证据 `evidence/real-byname-verify-20261213.jpg`），过程抓出并修掉两个真问题：

1. **合成接口对象半成品 NPE**：第一版 getByName 直接返回 allocateInstance 合成的接口，`getInetAddresses()` 抛 NPE（null 数组取长度）。改法：优先拿平台真实接口对象、只把地址字段改写成画像（其余字段平台已初始化）；平台返回 null 才合成，且合成时把所有数组/列表字段扫成非空。
2. **Android 17 字段布局与旧 libcore 不同**：真机实测 `NetworkInterface` 字段为 `addrs:InetAddress[]`、`bindings:InterfaceAddress[]`、`childs:List`，`InterfaceAddress` 为 `address`/`broadcast:Inet4Address`/`maskLength:short`——此前按旧布局写 addrs/bindings 类型写反、maskLength 字段名写错，反射静默失败导致地址为空。已按真机布局修正（新旧字段名都写）。

最终读数：`interfaces=lo,wlan0`、`byNameWlan0=192.168.1.47, idx=2`、`byIndexName=wlan0`、`byNameTun0=null`、`ifaceAddrs=1`，三个入口与枚举一致；Vector 日志 `hook failed` 计数 0。另：平台 `getByIndex(2)` 本身返回 null，已加回退从画像接口集按 index 作答。枚举重建现优先用真实接口对象（真实 index），与 getByName/getByIndex 的 index 天然一致。

### ChatGPT 审查跟进（2026-12-13 22:33–22:47，虚拟屏）

用户把读数给 ChatGPT 看后转回四条意见，逐条核实与处理（证据 `evidence/real-gptfix-verify-20261213.jpg`）：

1. **手机号 555-0147 是虚构号段**——属实。已改为空字符串（getLine1Number 与 SubscriptionInfo number 均为空；真实美国 SIM 多不存 MSISDN，空号码比虚构号段更不显眼）。复验 `line1=` 为空。
2. **基站 Cell ID 重复 2147483647**——实为信号 toString 里的 `cqiTableIndex=2147483647`（UNAVAILABLE）每条都有；CellIdentity 的 ci 字段在 Android 17 上反射写不进去（与网卡字段同类问题）。已改用 CellIdentityLte/Nr 真实构造器建身份（按参数类型填充、additionalPlmns 用 ArraySet），并把 LTE/NR 的 cqiTableIndex 设为 1。复验 getter 读数：ci=9876543/9876544/9876550、pci=210/211/98、tac=12345、earfcn=2050/600、NR nci=123456789，cqiTableIndex=1。注：Android 17 的 CellIdentityLte.toString 本身不打印 ci/pci/tac，须用 getter 核对。NR 邻区 timingAdvance 保持 UNAVAILABLE（真实邻区常见）。
3. **VPN 状态 false**——模块本职，Java 层各入口已对齐；native 层限制见已知限制，不变。
4. **安全补丁 2026-03-05 偏旧**——已刷到 2026-11-05，构建号同步 CP1A.261105.001、增量号 15234781、Build.TIME 与 UA/指纹/属性表全套对齐。复验 `versionPatch=2026-11-05`、UA Build/CP1A.261105.001。

### Muse 原生库扫描（2026-12-13 22:46–22:52，真机 APK 静态检查）

扫了 com.facebook.aura 全部 51 个 arm64 原生库（base + browser_engine split）的符号与字符串，结论：native 层风险低，暂不补 Zygisk 原生钩子。

- `getifaddrs` 只出现在 librsysmergedlatest.so（Meta RSys 音视频通话栈，WebRTC 系 ICE 候选收集的常规用法）；全部库无 `tun0` 字符串、无 `/proc/net/*` 读取。
- RSys 有 VPN 相关字符串（`network_duration_vpn_ms`、`underlying_type_for_vpn`），属通话质量遥测与 VPN 下底层网络选路；其网络监测走 Java ConnectivityManager 回调（已被模块覆盖）。即便通话时原生枚举网卡，也只是通话元数据，不是地区判定。
- `__system_property_get` 多个库都有，但实际读取的属性名只有 ro.build.changelist、ro.product.manufacturer（RSys 设备适配）、ro.build.version.sdk、ro.arch；无 persist.sys.timezone、无 ro.build.fingerprint 等画像相关属性直读。
- 无 lspd/xposed/zygisk/magisk/frida 等框架检测字符串；`/proc/self/maps` 只在 startup 与浏览器核心库（崩溃转储/unwindstack 常规用途）。

### 界面语言修复（2026-12-13 22:49–22:57，虚拟屏）

用户发现 Muse 界面部分文字变英文：根源是模块钩了 Resources.getConfiguration 并把资源配置 locale 改成 en-US，App 按英文资源加载界面。已摘掉该钩子，只保留 Locale.getDefault/LocaleList/TimeZone 的伪装；资源配置回到真实 zh_CN，界面恢复中文（与安卓「单应用语言」造成的系统英文+应用中文组合一致）。虚拟屏复验：测试包 locale=en_US、configLocale=zh_CN；Muse 界面（邀请/消息等）恢复中文。

第二轮（23:01 她截图指出权限页与头像下状态仍英文）：权限页英文段落来自 JS i18n，其默认语言经 ICU/LocaleList 初始化时吃到了 en-US。已把 Locale/LocaleList 钩子改成调用方感知——i18n/locale/ICU/Intl/Hermes 等界面与上报路径返回真实 zh_CN，其余调用方仍 en_US。虚拟屏复验：权限页「连接器默认设置/执行某些操作前询问/始终询问/网页访问默认设置」全中文。活动标题与头像下状态文字是服务器按客户端上报语言生成的，客户端现已上报中文，新活动应恢复中文（服务器会话语言可能滞后一轮）；活动时间显示洛杉矶时间是时区伪装的必然结果。

附带修复：同轮发现***无障碍服务已死（accessibility_enabled=0、连接 DEAD）导致悬浮岛不显示，已强停***并重写无障碍开关恢复，岛与控件树均已复验正常。
