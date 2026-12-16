# 额度卡英文诊断分析（2026-12-14 15:13 CST，主聊天外分析，供续跑轮与主聊天核对）

## 证据范围
- diag-deep-1.txt（15:03，误开 Claude 那轮的混合日志，含 Muse 进程 6746 的链）
- diag-settings-1.txt（15:10，Muse 冷启动进设置页，进程 17091）
- diag-phaseA-chat.txt（15:12，Muse 冷启动聊天页，进程 19485）
- QUOTA-CARD-TARGET.md + muse-quota-card-english-user-shot.jpg（小柠檬本人截图，正确目标）
- 钩子代码：MuseMaskModule.java 1142–1265 行（isRnI18nCaller 白名单 + TEMP-DIAG）

## 三份日志共同证明的事实
1. 三次捕获里，**没有任何订阅/额度数据请求链读取过被伪装的 Locale.getDefault**（无 subscription fetch、GraphQL、header 构建链出现在 locale-spoofed 日志里）。
2. 设置页捕获中 AuraSubscriptionUsageMetersKt 出现两次，链为 `X.6l6.AFI <- X.6fL/X.6fm <- … <- LabelValueLine.measure`——这是 Compose 文本测量（段落布局取默认语言列表），只影响断行/排版，**不决定字符串语言**。把这一条加白名单不会让额度卡变中文，不要据此宣布修复。
3. 冷启动捕获（phaseA 15:12:45）中，**com.facebook.aura.network.AuraUserAgent.generate 在进程启动时读取了被伪装的 en_US**（main 与 Aura-IO 两条链，generateUserAgent <- instanceWithoutWaiting/fullUserAgent）。这是三份日志里唯一一条把伪装语言送进网络面的链。
4. 其余被伪装读取均为文本测量（X.6l6.AFI 占绝大多数）、时间戳格式化、SQLite 初始化、推送令牌注册——与额度卡语言无关。

## 结论（推断，待实测确认）
额度卡文案（Free plan / Weekly limit resets on Dec 16 / Additional tokens / Upgrade）为服务器下发字符串，服务器按客户端上报语言本地化；上报语言最可能来自 AuraUserAgent 生成的 UA 语言标记（Meta 系应用惯例），而 UA 生成读的是被伪装的 en_US。请求构建本身不再读 Locale.getDefault，所以请求链不在日志里。

## 建议修法（与既定「精确白名单」口径一致）
- 在 isRnI18nCaller 白名单中加入 AuraUserAgent（类名含 "useragent" 或精确 "aurauseragent"），使 UA 携带真实语言（zh），与既有「服务器上报语言保持中文」设计（ICU 真实、RN i18n 真实、activitydatasource 白名单）一致。
- 进程内检测面不变：非白名单调用方读 Locale.getDefault 仍为 en_US，自检应保持全绿。
- 代价需向小柠檬说明：UA 语言标记变 zh_CN，与美国 IP/时区/GPS 形成一处不一致信号；但服务器侧本来就已收到中文上报（活动标题已中文），此项不新增暴露类别。

## 决定性验证（修完必做，不要跳过）
1. 装修复版后强停 Muse 再冷启动（phaseA 证据：UA 在进程启动时生成，强停重开即可刷新，无需清数据）。
2. 抓 diag：AuraUserAgent 链应从 locale-spoofed 日志消失（已被白名单放行）。
3. 打开 Muse 设置页截图：额度卡应变中文（免费版/每周额度/额外 token 等），其余界面保持中文。
4. musemask 自检页复核：语言读数仍 en-US、一致性全绿。
5. 若第 3 步仍英文：说明服务器本地化不只看 UA，下一探针为抓订阅请求实际发送的语言字段（请求头/GraphQL 变量），不要继续盲加白名单。

## 备注
- diag-settings-2.txt 在 15:12 时为空文件，若续跑轮以它为准绳需确认捕获是否真正开始。
- 本分析只读日志与代码，未动手机与公司电脑。
