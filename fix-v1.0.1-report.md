# musemask v1.0.1 修复报告（2026-12-14）

候选包：musemask-v1.0.1-candidate.apk，SHA-256 `3f7e78f563f2317dab841c94a8587c208728e19dc242ac6295429c3385494fb7`，签名证书与 v1.0.0 一致（SHA-256 `36724bee2bd354a0b0f4d1aa504a6018f502fe07ab5f1da0de65e6f5dc500644`）。发布等小柠檬确认，本报告不构成发布。

## 六条修复逐项验证

### 1. EXIT_CHECK 广播鉴权
- 代码：API 34+ 反射校验发送包为 com.an.musemask；全版本校验每安装令牌（远程偏好 channel_token）；回显/归属 URL 只读远程偏好，不再信广播 extras；未来时间戳（>now+120s）直接拒绝且不更新已处理标记；ExitReadingReceiver 同步令牌校验。
- 真机证据（2026-12-14 15:11–15:30 CST）：shell 发无令牌 EXIT_CHECK 广播，logcat 无 exitIp 查询；root shell 带正确令牌发广播，仍无查询（发送方非模块应用，被发送包校验拒绝）；设置页「请求刷新出口」正常路径触发 Muse 与 Claude 两进程查询并写回读数。

### 2. ICCID 校验位
- 六个新运营商 ICCID 末位重算（Rogers …018、EE …033、Vodafone DE …032、docomo …031、Singtel …032、Telstra …036）。脚本全量验证：7 个 ICCID 与 3 个 IMEI 的 Luhn 校验全部通过。

### 3. Pixel 8 / Galaxy S24 SDK 对齐
- 两预设 RELEASE 改为 17，与 SDK_INT 37 对齐。Pixel 8 指纹取 Google OTA 元数据（CP4A.261105.040.A1，补丁 2026-11-05）；bootloader 按 ripcurrent-<版本>-<incremental> 模式拼装；radio 取 2026 年 8/9 月构建实证，11 月构建基带未单独查证。S24 指纹由 SamFrew 固件记录（S921BXXSIEZJ1，One UI 9.0，补丁 2026-10-05）的部件按三星标准形式拼装，完整字符串未在公开页直接查到。

### 4. musemask.probe 随机键
- 键名改为 musemask.probe.<8 位随机 hex>，设置应用生成并存远程偏好 probe_key；旧固定键不再答 "1"。SignalCollector 同步注入当前键。

### 5. 出口兜底绕过配置
- 任一接口（回显或归属）与默认不同即禁用 ipinfo.io / checkip.amazonaws.com 兜底。真机证据：回显改成 https://echo.invalid.example/ip 后请求刷新，Muse 与 Claude 两进程日志都只有该自定义地址一次尝试，无备用服务请求；验后已恢复默认接口。设置页新增明说文案，已过 humanizer-zh 检查（平实说明句，无模板化表达）。

### 6. 小项
- 5 秒轮询退避：空闲 5s→30s 翻倍，处理到请求重置 5s，广播唤醒保留。
- IMEI TAC：Pixel 8 换 35612569、S24 换 35145542（公开 TAC 库），IMEI 经 imeiWithLuhn 生成，全量 Luhn 通过。
- ExitReadingReceiver 在 API 34 以下信任 payload 的问题已被第 1 条令牌机制覆盖。

## 追加条目：额度卡英文

目标：Muse 设置页额度卡（com.facebook.aura）。此前误开 Claude 截的三张图已作废，移入 evidence-v101/void-claude-wrong-target/。

定位过程：TEMP-DIAG 诊断日志抓到订阅请求链（AuraSubscriptionRepository.fetchSubscriptionDetailsState）带的是真实 Accept-Language，额度卡组件读语言那条只是文本排版；唯一把 en_US 送进网络面的是 AuraUserAgent.generate。结论：额度卡文案由服务器按 User-Agent 里的语言标记本地化。

修法：isRnI18nCaller 白名单按类名精确加 aurauseragent，UA 生成时给真实语言。代价：UA 语言变 zh_CN，与美国 IP/时区有一处不一致；服务器本来就已收到中文 Accept-Language，不新增暴露类别。通用网络调用方仍给伪装值。

验证：最终构建（诊断日志已移除、白名单只剩 UA 一处）冷启动 Muse 进设置页，额度卡为中文（免费版 / 已使用 100% / 周限额重置时间：12月16日 / 额外的使用额度 / 升级）；自检语言行仍显示 en-US（目标上报伪装值不变）；自检无矛盾项。证据：evidence-v101/quota-card-chinese-final.jpg、selfcheck-final.jpg、diag-deep2.txt。

## 验证中发现并修复：targetSdk 37 进程设备字段写不进

自检一度报机型指纹不一致：Claude 进程（targetSdk 37）上报真机指纹，日志显示设备字段 0/15。根因：反射 Field.set 写 Build 静态 final 字段在 targetSdk 37 进程被 ART 拒绝（IllegalAccessException），清 Field.accessFlags 的 final 位无效（ART 查 ArtField 标志）；Android 的 sun.misc.Unsafe 没有 staticFieldOffset/staticFieldBase，objectFieldOffset 只收实例字段。最终改法：Unsafe.putObject 以声明类为基址、Field.offset 为偏移直写静态存储，反射作兜底。修复后 Claude 与 Muse 两进程均为 15/15，自检无矛盾项。Muse 升 targetSdk 37 时同样受益。

## 构建与真机收尾

- 构建：公司电脑串行构建，限堆 2GB、max-workers=2、nice，每步先查 free（可用约 9–11GB）。release 首次失败是 keystore.properties 别名写错（release vs 实际 musemask），已修正。
- 真机：验证用 debug 包（bebecb7e…）；验完已恢复现装备份 v1.0.0 debug（/data/local/tmp/musemask-backup-v100-debug.apk）。收尾核干净：虚拟屏关、adbd 端口 0、岛收、mode virtual、无障碍 enabled=1，Muse 进程已在主屏重开（她当时在微信，微信已切回前台）。
- 签名材料：公司电脑 ~/musemask/release.keystore 与 keystore.properties、云电脑 /tmp/ks.properties 已删除（见提交记录）。
