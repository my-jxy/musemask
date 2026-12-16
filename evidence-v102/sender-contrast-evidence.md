# v1.0.2 发送方对照实锤证据（2026-12-14 17:29–17:32 CST，真机 Xiaomi 17 / HyperOS 4 / SDK 37）

诊断包：musemask-v1.0.2-diag.apk SHA-256 027cf70d080458f4d8444be5e266a8701f8819c6777109f97b78ff9e2e8198b1（证书 36724bee…）。
诊断代码在两个接收器里同时用直调 getSentFromPackage() 与反射 getClass().getMethod("getSentFromPackage") 读 sender 并记录异常。
logcat 缓冲在 17:31 设置页实测前被清过一次，17:29–17:30 段为当次工具输出原文转录，17:31 后段见 sender-contrast-logcat.txt。

## EXIT_CHECK 动态接收器（Muse 进程 pid 23259）

app 上下文发送方（com.an.v102sender，带真令牌）：
```
12-14 17:29:54.682 23259 23259 I MuseMask: com.an.musemask: MuseMask exitCheck recv sdk=37 senderDirect=null senderRefl=null directErr=- reflErr=-
12-14 17:29:54.682 23259 23259 I MuseMask: com.an.musemask: MuseMask exitCheck reject sender-mismatch sender=null
```

shell 发送方（am broadcast，无令牌）：
```
12-14 17:30:05.663 23259 23259 I MuseMask: com.an.musemask: MuseMask exitCheck recv sdk=37 senderDirect=null senderRefl=null directErr=- reflErr=-
12-14 17:30:05.664 23259 23259 I MuseMask: com.an.musemask: MuseMask exitCheck reject sender-mismatch sender=null
```

设置页真实路径（设置应用发送，点「请求刷新出口」17:31:17）：
```
12-14 17:31:17.384 23259 23259 I MuseMask: com.an.musemask: MuseMask exitCheck recv sdk=37 senderDirect=null senderRefl=null directErr=- reflErr=-
12-14 17:31:17.384 23259 23259 I MuseMask: com.an.musemask: MuseMask exitCheck reject sender-mismatch sender=null
```

## EXIT_READING 清单接收器（musemask 进程 pid 25629）

app 上下文伪造上报（com.an.v102sender，带真令牌，payload pkg=com.facebook.aura）：
```
12-14 17:30:34.483 25629 25629 I MuseMask: exitReading recv tokenValid=true hasSignal=true hasProbe=false hasReading=false
12-14 17:30:34.483 25629 25629 I MuseMask: exitReading sender sdk=37 direct=null refl=null directErr=- reflErr=-
12-14 17:30:34.483 25629 25629 I MuseMask: exitReading store signal pkg=com.facebook.aura
12-14 17:30:37.522 25629 25629 I MuseMask: exitReading sender sdk=37 direct=null refl=null directErr=- reflErr=-
12-14 17:30:37.523 25629 25629 I MuseMask: exitReading store reading pkg=com.facebook.aura sender=null
```

真 Muse 上报（轮询兜底查询后，17:32:30）：
```
12-14 17:32:30.858 23259 28300 I MuseMask: com.an.musemask: MuseMask exitIp pkg=com.facebook.aura ip=47.151.88.222 country=US
12-14 17:32:30.860 25629 25629 I MuseMask: exitReading sender sdk=37 direct=null refl=null directErr=- reflErr=-
12-14 17:32:30.860 25629 25629 I MuseMask: exitReading store reading pkg=com.facebook.aura sender=null
```

## 结论

- 直调与反射双双返回 null、零异常：不是反射失效（v1.0.2 改名本身没错，但改名解决不了 null）。
- 动态接收器与清单接收器、设置应用/第三方应用/shell/真 Muse 四类发送方，sender 恒 null：本机框架（HyperOS 4 / Android 17）不填充 sentFromPackage。
- 因此鉴权口径：sender 非 null 时必须合规（EXIT_CHECK 须为模块包名；EXIT_READING 以 sender 为身份）；sender 为 null 时以每安装随机令牌为唯一鉴权。令牌存模块 remote prefs，仅模块应用与被钩子进程可读，第三方应用拿不到。
