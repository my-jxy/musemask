# musemask v1.0.3 修复报告：作用域页「自检注入 待重启」常驻

日期：2026-12-14
提交：c860f56（已推 main，未发布 Release）
候选包：musemask-v1.0.3-candidate.apk，SHA-256 `959e8a0677221120ebdf608dbb38051d5f325ec2d99e982c05e204880c0f4ac7`，签名证书 36724bee… 与历版一致，已覆盖装真机。

## 现象

作用域页顶部一直挂「已勾选自身作用域，重启本应用后主页现读生效 待重启」，重启应用不消失；主页走目标进程上报而非本机现读。小柠檬 2026-12-14 18:44 CST 截图反馈，18:45 补充已重启过仍在。

## 根因

探针判定跨类加载器失效。判定链原本是：模块在被注入进程里把探针键写进 `SignalCollector` 的静态变量 `probeKey`，界面侧调 `SignalCollector.isHooked()` 读这个静态变量再去问 `SystemProperties.get(key)`。

模块注入到 musemask 自己的进程时，`SignalCollector` 被两个类加载器各加载一份：模块侧（框架的模块类加载器）写的是自己那份静态变量，界面侧（应用类加载器）读的是另一份，恒为空。`isHooked()` 在键为空时直接返回 false，永远不发探针，所以重启多少次都不变。

旁证（当次实测）：
- Vector 模块日志：musemask 自进程（pid 21389）18:13:29 Loaded successfully，注入本身没问题。
- 应用日志：`scope=[com.an.musemask, com.anthropic.claude, com.facebook.aura] selfScoped=true selfHooked=false`，作用域对、判定错。
- 自检读数当时全是伪装值（定位 Whittier、AT&T、Pixel 9 Pro），证明钩子在自进程是活的，坏的只有判定。
- remote prefs 里 `probe_key` 存在（`musemask.probe.ef0d44f6`），写入侧无问题；作用域表含自身 user 0。

同型教训：v1.0.1 的发送方校验是「检查写了但接错数据」，这次是「标记写了但读的是另一份」——自作用域场景下模块与应用同进程双份类，静态状态不互通。

## 修复

- `SignalCollector` 新增 `isHooked(String key)`：用显式传入的键做探针检测；无参版保留给目标进程上报用（目标进程里只有模块一份类，不受影响）。
- 界面侧新增 `selfHooked()`：从 remote prefs 读 `probe_key`（键本来就是界面生成的）传给探针，并顺手给本进程那份静态变量赋值，让 `collect()` 报告里的 hooked 字段也正确。三处调用点（作用域状态日志、自检注入状态、主页自检分支）全部改走它。
- 版本升 1.0.3（103）。伪装逻辑未动。

## 验证（真机，虚拟屏）

- 作用域页：「自检注入」卡片变为「已注入自身进程，主页现读即目标应用会读到的伪装值」+ 绿色「已注入」；自身行「自检注入：已注入，主页现读生效」。「待重启」消失。
- 主页：全部行「来源：本机现读」，一致性检查未发现矛盾项，绿卡大对勾。
- 日志：`selfScoped=true selfHooked=true`。
- 回归：Muse 出口读数完好（美国 · 47.151.88.222）；自检全项 state=0。
- 附带：修复后首次打开主页弹了位置权限请求——现读分支才会要权限，本身是修复生效的旁证；已授权（ACCESS_FINE_LOCATION、READ_PHONE_STATE），与自检现读的既定需求一致。
- 证据：`evidence-selfscope/scope-page-v103.jpg`、`evidence-selfscope/home-v103.jpg`。
- 未复验：额度卡中文（本轮未动 UA 路径，v1.0.2 已验）；广播延迟（未动广播路径）。

## 收尾

验证用虚拟屏 42、43 已关；守护进程与阶段四的 41 号屏未动（status.json 复核只剩 [41]）；无障碍=1；PC 构建密钥副本已删。

## 发版

需要发 v1.0.3：main 已推、候选包已在真机、发布说明已备（release-notes-v1.0.3.md）。Release 未发，等主聊天确认。
