# musemask 借鉴两样：交付说明（2026-12-14）

对比 Opusetta v2.2.0 后定的两样借鉴功能已做进 musemask，只借思路、自研实现。本说明由预做分身写于装机前；其后主聊天已把同一份代码提交（12a15bf）、装真机并虚拟屏复验通过、推 GitHub（HEAD 7a06bb8），小柠檬定 Opusetta 先不装真机。下文「验证状态」一节保留预做阶段的原始记录，装机后的最终结论以 MEMORY.md 与 report.md 为准。

## 改了什么

`app/src/main/java/com/an/musemask/MuseMaskModule.java`：

1. **MediaDrm / Widevine L1 伪装**（归 device 开关，Pixel 9 Pro 本身就是 L1，算机型画像的一部分，没新增开关）
   - 构造器 hook 记录每个 MediaDrm 实例的 scheme，只改 Widevine 的回答，ClearKey 等其他 scheme 透传。
   - `getPropertyString`：securityLevel 返回 `L1`，hdcpLevel / maxHdcpLevel 返回 `HDCP_V2_2`，usageReportingSupport 返回 `true`，vendor 返回 `Google`；version 等其余属性透传真实值。
   - `getPropertyByteArray`：deviceUniqueId、provisioningUniqueId 返回按包名 SHA-256 派生的 32 字节稳定值，和现有 ANDROID_ID 派生同风格。
   - `isCryptoSchemeSupported`（两个重载）对 Widevine UUID 返回 true。
   - 全部独立 safe() 包裹，失败只记日志，不拖垮其他 hook。设备上没有 Widevine CDM 时构造照常抛异常，hook 不伪造 CDM。

2. **代理痕迹隐藏**（归 vpn 开关，关掉即完整透传）
   - `ConnectivityManager.getDefaultProxy()` 返回 null。
   - `LinkProperties.getHttpProxy()` 返回 null；现有整表改写里也补了清 `mHttpProxy` 字段。
   - `System.getProperty` 对 http/https/ftp/socks 的 proxyHost、proxyPort、nonProxyHosts 等 12 个键返回 null（带默认值的重载返回调用方默认值，即「未设置」语义）；`java.net.useSystemProxies` 返回 `false`；`System.getProperties()` 返回前清掉这些键；安装时先清一遍进程里已有的代理属性。
   - `ProxySelector`：hook `getDefault()`，对返回的 selector 类动态 hook `select(URI)`，一律返回直连列表 `[DIRECT]`；系统默认 selector 和后来被 setDefault 换上的都会被覆盖到。
   - 旧 `android.net.Proxy` 的 getDefaultHost/getHost/getDefaultPort/getPort 一并清掉。

`testapp/src/main/java/com/an/musemask/test/MainActivity.java` 新增探针：mediadrm_supported、mediadrm_securityLevel、mediadrm_hdcpLevel、mediadrm_maxHdcpLevel、mediadrm_deviceUniqueId（前 8 字节十六进制 + 长度）、defaultProxy、linkHttpProxy、httpProxyProp、httpsProxyProp、socksProxyProp、httpProxyPropDefault、useSystemProxies、proxySelector。探针会先往 System 属性里种 10.0.0.99 再读回来，这样基线和启用两阶段的对照是实打实的，不是两边都 null 的空对照。

## 验证状态（预做阶段当次证据；装机后主聊天已真机复验通过）

- 本地编译通过：javac（android-37.2 + libxposed-api-102）编 MuseMaskModule 无错误；测试包用 GMS 编译桩编过，桩的方法描述符逐条和真 GMS 类核对过一致（getFusedLocationProviderClient 的 Context 重载、requestLocationUpdates、getLastLocation、addOnSuccessListener、Builder.setMaxUpdates、onLocationResult、getLocations 均对上）。
- 产物是 dex 级合并：新编的类经 d8 出 dex、dexlib2 合进原 APK 的 classes3.dex（模块 5 类替换、153 个 lambda 合成类新增，旧合成类留作死代码无引用），合并后 dexdump 确认 hookMediaDrm / hookProxyHiding / fakeDrmId / ensureProxySelectorHooks 都在；aapt2 badging 正常，apksigner verify 通过。
- **模拟器验证当时没跑成**：预做会话连公司电脑被网络出口拦下（代理返回 403，read_only_preparation），两条路（ecs-jump、tsproxy）都一样，不是公司电脑本身的问题；云电脑本地没有模拟器和 KVM，也起不来。验证脚本已备好：`verify-borrow-20261214.sh`（公司电脑上跑：gradle 重编 → 起模拟器 → 基线/启用/开 DummyVPN 三阶段采集 → 20 条断言，含 Whittier、时区、SIM、interfaces=lo,wlan0 回归和 hook 汇总），可留作以后回归用。其后主聊天改走真机虚拟屏复验并通过（测试包植入代理属性读回 null、mediadrm_securityLevel=L1），模拟器一轮不再是装机前置。

## 产物

- `musemask-borrow.apk`（858,091 字节）：本地 dex 合并版，签名是云电脑本地 debug key（SHA-256 4a857b…），和现装 musemask.apk 的签名（公司电脑 debug key ac548b…）不一致，**不能直接覆盖安装**。正式装机请用公司电脑 gradle 重编的版本（验证脚本第一步就是重编，签名与现装一致）；实在要用这个文件，先卸载旧模块再装，Vector 作用域可能要重新勾。
- `testapp-borrow.apk`（2,122,654 字节）：带新探针的测试包，同样是本地签名，模拟器里卸载重装即可。
- 现有 `musemask.apk` 未动。

## 未覆盖 / 风险

- 代理隐藏只到 Java 层：native 代码直读环境变量或系统属性的路径不在覆盖内（本任务范围就是 Java 层）。
- 应用自己显式给 OkHttp 等设的 Proxy 不受影响，那是应用自己的选择，不是系统痕迹。
- MediaDrm 的 version 属性透传真实 CDM 版本字符串，信号很弱，没硬编一个假版本号。
- 模拟器一轮未跑（真机虚拟屏复验已覆盖 L1 与代理隐藏结论）；脚本断言里基线阶段预期 mediadrm_securityLevel 不是 L1（模拟器 Widevine 是 L3），以后跑回归时仍适用。

## 装机与回滚（装机已由主聊天完成，以下留作回滚参考）

装机已完成（2026-12-14 00:0x，小柠檬选「只给 musemask 补两样，先不装它」）：公司电脑 gradle 版覆盖安装、999 补 install-existing、虚拟屏复验通过、已推 GitHub。

回滚：覆盖装回装机前的 `musemask.apk`（夜间漂移版）即可，999 同样补 install-existing；开关配置在 remote preferences 里，不受影响。两样新功能分别归 device / vpn 开关，临时关掉对应开关也能单独停用。
