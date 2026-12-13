# musemask 真机修复版审查简报（给独立审查）

仓库：https://github.com/my-jxy/musemask
待审版本：提交 3f0996d（真机修复版）
上次审查版本：308e18f（你的二轮评审通过、批准上真机的版本）
报告：仓库同目录 report.md「真机验证」一节

## 背景
308e18f 上真机（真机 / 部分 ROM 4 / Vector 3120）五步实测后，发现 3 个模拟器没暴露的问题，已修复并复验通过。真机结论：主空间 + 次级用户 + 测试包三处加载成功，hook failed=0，七项读数一致。请重点审这 3 处修复有没有引入新问题。

## 308e18f → 3f0996d 的改动

1. **Fused 回调不送达（室内 GMS 长时间不回回调）**
   - 改法：requestLocationUpdates 的 impl hook 按请求的 interval/maxUpdates 主动合成假 LocationResult 回调（首个约 300ms，removeLocationUpdates 时取消合成任务）；GMS 真实送达仍走 LocationResult 替换路径。
   - 请审：合成任务的生命周期（取消、重复注册、maxUpdates 计数）、与真实送达并存时是否会双发、线程与 Handler 选择是否安全。

2. **VPN 开关关闭时网卡枚举返回 null**
   - 改法：网卡守卫改为常驻安装。开关开时过滤 VPN 接口；开关关时纯透传，但平台 getNetworkInterfaces() 返回 null/空时按 ConnectivityManager 重建枚举（保留 lo、wlan0、eth0 及开关关时的 tun 类），避免调用方 NPE。
   - 请审：守卫常驻后「开关关=完整透传」的承诺是否还成立（只修 null、不改值）；重建枚举的接口取舍是否会漏掉真实接口或多出假接口；getByName/getByIndex 是否一致。

3. **路由泄漏真实局域网**
   - 改法：getLinkProperties 由「只删 tun 路由」改为整表改写为画像路由（192.168.1.0/24 直连 + 0.0.0.0/0 经 192.168.1.1），LinkAddresses 与 DHCP 服务器地址同步改写，DNS 8.8.8.8/1.1.1.1。
   - 请审：整表改写在蜂窝网络、双栈 IPv6、VPN 关三种情况下是否自洽；LinkAddresses 与路由、DhcpInfo 三处是否互相配得上。

## 附带改动
- staticScope 改为 false，作用域以 Vector 数据库行为准（多用户场景生效需要）。
- 诊断日志 MuseMaskDiag 已摘除。

## 请输出
逐条结论（通过 / 有问题+定位+建议），最后给一句总体判断：可继续用，还是需要修完再用。
