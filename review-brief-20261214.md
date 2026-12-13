# musemask 借鉴两项评审简报（2026-12-14）

## 背景

与 Opusetta v2.2.0 同台对比后，musemask 借鉴其两项实测胜出的能力补齐自身：Widevine 安全级别伪装、系统代理痕迹隐藏。Opusetta 本体未安装，仅借鉴思路、代码自研。改动已装机并在虚拟屏真机复验，本简报请评审者重点看宽面钩子的风险。

相关提交：`12a15bf`（两项实现）、`1fa55eb`（夜间漂移 + 设置页内边距，顺带可看）。

## 改动一：Widevine / MediaDrm（归 device 开关）

`hookMediaDrm()`，位置 `MuseMaskModule.java` 约 1325 行起。

- 构造器钩子：记录每个 MediaDrm 实例的 scheme（WeakHashMap），其余透传。
- `isCryptoSchemeSupported(Widevine)` 恒 true（含带 mimeType 的重载）。
- `getPropertyString`：仅 Widevine 实例改写——`securityLevel=L1`、`hdcpLevel/maxHdcpLevel=HDCP_V2_2`、`usageReportingSupport=true`、`vendor=Google`；其余属性透传。
- `getPropertyByteArray`：`deviceUniqueId`/`provisioningUniqueId` 返回按包名 SHA-256 派生的 32 字节（稳定、按包区分）。
- 未知 scheme（构造器钩子没记录到的实例）按 Widevine 处理，理由：被问的都是 Widevine 专有属性。

请评审：
1. 构造器钩子是否可能干扰 DRM 会话创建/密钥请求路径（只记录+透传，但请确认无副作用）。
2. 未知 scheme 按 Widevine 处理是否稳妥：ClearKey 等其他 scheme 若被问 `securityLevel` 会拿到 L1，是否构成可识别的矛盾？
3. HDCP 报 V2_2 而非 V2_3 的取舍是否合理（Pixel 9 Pro 真机值如何，是否应更贴近真机）？
4. `vendor=Google` 与其他属性透传之间有无矛盾（如 `version`、`algorithms` 等真值是否与 L1 画像冲突）？
5. deviceUniqueId 派生：32 字节 SHA-256 与真实 Widevine ID 的长度/格式是否一致，检测方能否从格式识破？

## 改动二：代理痕迹隐藏（归 vpn 开关）

`hookProxyHiding()`，位置约 1215 行起。覆盖面：

- 启动时 clearProperty 掉 12 个代理相关键（http/https/ftp/socks 的 host/port/nonProxyHosts）。
- `ConnectivityManager.getDefaultProxy()` → null；`LinkProperties.getHttpProxy()` → null。
- `System.getProperty(key)`：代理键返回 null；`java.net.useSystemProxies` 返回 "false"。
- `System.getProperty(key, def)`：代理键返回调用方默认值（未设置语义）。
- `System.getProperties()`：从返回的 Properties 中移除代理键。
- `ProxySelector`：对 getDefault() 返回的平台类钩 `select(URI)` 恒答 `[DIRECT]`，含后续替换的 selector。
- 旧版 `android.net.Proxy`：getDefaultHost/getHost → null，端口 → -1。

请评审：
1. **宽面风险（重点）**：`System.getProperty` 钩子覆盖进程内全部属性读取。代理键的返回语义是否正确（单参版 null、双参版返回默认值）？是否有调用方依赖 `getProperty` 对代理键抛异常或返回空串的边角？
2. `getProperties()` 直接修改返回对象：该对象是系统属性表本体，移除键会改变全局状态——与启动时 clearProperty 的效果叠加是否合理？有无竞态或重复修改问题？
3. ProxySelector 钩平台内部类的 `select`：恒答 DIRECT 是否会破坏依赖 selector 做真实代理选择的网络栈（如某些 HTTP 客户端的代理回退逻辑）？钩子类加载时机（getDefault 时才钩）是否留有窗口？
4. 覆盖面完整性：Java 层还有哪些代理读取面未盖（环境变量、NetworkInterface 的代理相关、OkHttp 的 ProxySelector 注入点）？native 层（getifaddrs、环境变量）已知未覆盖，是否应在报告里更明确标注？
5. 性能：getProperty 热路径上多了一次键匹配（12 键线性比较），对高频调用场景的影响是否可接受，是否应改 HashSet？

## 改动三（顺带）：夜间漂移 + 设置页内边距

- 定位漂移按画像时区（America/Los_Angeles）分模式：23:00–06:00 收缩为静止抖动（半径 12m、速度上限 0.06 m/s、海拔抖动减小），白天维持慢速游走（半径 80m、1.2 m/s）。
- 设置页根布局加 statusBars insets 内边距，标题不再钻到状态栏下。

请评审：夜间模式的时段边界（按画像时区而非设备真实时区）是否合理；模式切换瞬间速度场是否平滑（速度/航向字段与位移是否仍自洽）。

## 已验证（虚拟屏真机，测试包 com.an.musemask.test）

- `mediadrm_securityLevel=L1`、`hdcpLevel=HDCP_V2_2`、`deviceUniqueId` 派生值 len=32。
- 测试包植入 `http.proxyHost=10.0.0.99` 等属性后读回：http/https/socks 全部 null，双参版返回默认值 DEF，`useSystemProxies=false`，`defaultProxy=null`，`linkHttpProxy=null`，`proxySelector=[DIRECT]`。
- 原有读数（定位漂移、Fused 回调、路由表、基站）不受影响；Vector 日志 hook failed=0。
- 夜间漂移的夜间模式尚未在画像时区深夜实测（已设一次性任务在洛杉矶 23:30 复验）。

## 已知限制（请确认标注是否足够）

- 代理隐藏只覆盖 Java 读取面；native 读环境变量、getifaddrs 等仍可看到真实网络环境（与既有 native 限制一致）。
- MediaDrm 只改属性查询面；真实密钥协商走 Widevine CDM 时，服务端仍能通过 license 请求识别真实设备等级——本改动只防本地属性探测，不防服务端校验。
