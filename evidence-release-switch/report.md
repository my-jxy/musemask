# musemask 换发布版验证报告（2026-12-14）

## 换装
- 卸载 v1.0.0 debug（pm uninstall --user 0，pm path 已空确认）
- 安装 v1.0.1 发布版：versionName 1.0.1 / versionCode 101；APK SHA-256 3f7e78f563f2317dab841c94a8587c208728e19dc242ac6295429c3385494fb7 与 GitHub Release 一致；签名证书 SHA-256 36724bee2bd354a0b0f4d1aa504a6018f502fe07ab5f1da0de65e6f5dc500644（正式签名，与 v1.0.0 发布版一致）
- Vector 管理器：musemask 启用（9 个模块中 6 个已启用）
- 作用域（管理器界面勾选+应用）：用户 0 = Muse 伪装（自身）+ Muse；XSpace(999) = Muse。证据 scope-user0-checked.jpg / scope-user0-applied.jpg / scope-999-checked.jpg / scope-999-applied.jpg
- 999 既定顺序执行：ctl.restart zygote → pm install-existing --user 999 com.an.musemask 成功 → 经 adb shell su 重启 vectord → 强停重开 999 Muse

## 验证（当次证据）
- Vector 日志 Loaded：999 Muse（uid 99910389）2026-12-14T16:01:22 Loading/Loaded musemask successfully；主空间 Muse（10389）16:00:22 Loaded
- 自检页：已激活 musemask v1.0.1 (101)；一致性检查（目标进程上报）：未发现矛盾项；语言英语（美国）(en-US)；出口 IP 美国 · 47.151.88.222（Muse 刚刚上报）；Widevine L1；未发现 VPN 痕迹。证据 selfcheck-top.jpg / selfcheck-bottom.jpg
- Muse 冷启动设置页额度卡中文：免费版 / 周限额重置时间：12月16日 / 额外的使用额度。证据 quota-card-chinese.jpg
- 备注：自检「定位」行显示「上报的目标应用未获定位权限」（灰），一致性结论仍为未发现矛盾项；自检本地注入探针（selfHooked）在本机为 false，页面走目标进程上报模式（与 v1.0.1 候选验证时同模式）。信号快照首轮因通道令牌在 Muse 冷启动后才生成而未收到，Muse 再次冷启动后上报正常。

## 收尾
- 虚拟屏已关（仅剩 display 0）；守护进程已停；adbd 端口 0；悬浮岛已收；mode.txt 不存在（缺省 virtual）；无障碍 accessibility_enabled=1 且服务已 Bound（down 后曾变 0，已按既定修复法恢复并复核）
- Muse 已切回主屏前台（topResumedActivity = com.facebook.aura/.main.AuraMainActivity）
- vectord 正常运行（pid 7367）；musemask 用户 0 与 999 均已安装

## 过程备注
- 通道多次中断：adbd TCP 端口两次被重置为 0、无障碍进程多次死亡、虚拟屏 displayId 多次更换；均按既定修复法恢复（重设 5555 重启 adbd、强停挞控重写无障碍设置、重启守护进程），未盲目重试。
- zygote 重启后守护进程旧实例 createDisplay 失败，杀旧守护进程重启后恢复。
- vectord 曾需 kill 后经 adb shell su 跑 service.sh 才真正重启（service.sh 对已运行实例直接退出）。
