# Muse 伪装（musemask）

专为 Muse 应用（com.facebook.aura）写的 LSPosed 伪装模块：定位 / 时区语言 / SIM / VPN 痕迹 / 机型 / Wi-Fi / 基站，七项共用一份「美国画像」档案（Whittier / America/Los_Angeles / AT&T 310410 / Pixel 9 Pro 美版）。

- Java-only，libxposed API 102，静态作用域只含 com.facebook.aura（另含测试包）。
- 七项各有独立开关，默认全开，关掉一项完整透传原值。
- 模拟器 LSPosed 2.2.2 与 Vector 3120 双框架验证通过；评审清单逐项覆盖表见 report.md。
