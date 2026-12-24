<p align="center">
  <img src="assets/logo.png" width="120" alt="番茄净化 Logo" />
</p>

# 番茄净化（FanqiePure）

面向**番茄小说**（`com.dragon.read`）Android 客户端的独立 LSPosed 去广告与非阅读区净化模块，内置原生设置页与跨版本自适应定位。

## 下载与说明

- [下载最新版本（GitHub Releases）](https://github.com/Lovest20018/FanqiePure/releases)
- 独立包名：`io.github.lovest20018.fanqiehook`（与上游原版 `dev.operit.fanqiehook` 完全隔离，在 LSPosed 仓库与模块列表中可清晰辨识；首次安装建议停用或卸载原包名模块避免重复 Hook）
- 作用域：仅作用于**番茄小说**（`com.dragon.read`），不包含红果免费短剧
- 已完成番茄小说 **7.4.9.32（74932）** 全量 26 DEX 静态审计，移除了版本硬限制，通过明文符号 Hook + DexKit 接口/字段/签名动态定位自动兼容后续版本
- 系统要求：Android 8.0（API 26）+ · LSPosed Modern API 102+

## 主要特性（v1.0.0）

- **全新标识、Logo 与原生设置页**：支持浅色/深色主题与沉浸式状态栏、实时显示 LSPosed 激活状态与已安装番茄版本、一键跳转应用详情强停重启、一键恢复默认与一键隐藏桌面图标；所有开关通过 API 102 原生 `getRemotePreferences` 跨进程同步
- **全链路去广告（按模块独立开关）**：
  - 开屏、热启动开屏、品牌 TopView 与开屏摇一摇
  - 书城全屏/插屏广告（含 7.4.9.32 新增 KMP ScreenAd、`bookmall_ad_popup`）、书城 Banner 广告占位与推荐流 `FeedDrawAd`
  - 阅读器底部 Banner、动态插入信息流、文内触碰广告、漫画/中插广告、视频广告、翻页信息流、本地书广告、离线假广告、免广弹窗与「立即免广」浮条
  - 听书信息流/贴片广告（含防广告抢占播放）与漫画广告
  - 短剧暂停、完播贴片、短剧 Banner 与横屏插入广告
  - 激励/金币广告策略可选：**默认保留**用户主动触发的「看视频得金币 / 催更 / 解锁」入口，也可一键切换「彻底零广告」
- **非阅读区深度净化（按需自选）**：
  - 底部导航栏精简：按 `BottomTabBarItemType` 枚举动态隐藏「商城 / 福利 / 短剧 / 社区 / 分类」（强制保留书城 / 书架 / 我的）
  - 统一弹窗与横幅拦截（`PopProxy` + `UpdateManager`）：屏蔽版本更新弹窗、青少年/抖音绑定/小组件/推送/签到引导、红包/提现/小游戏/直播骚扰横幅、电商营销与退出挽留弹窗
  - 书架顶部 Banner 与下方推荐瀑布流关闭、书城悬浮挂件/浮球隐藏
  - 「我的」页任务条 / 直播分发 / VIP 横幅 / 底部推荐瀑布流净化
  - 搜索页 AI 入口与搜索结果 VIP 推广卡片净化、阅读器内短剧推广与金币进度条隐藏
- **客户端会员与全场景免广特权**：放行 `PrivilegeManager` 全套 VIP/免广方法与 `IKmpPrivilegeManager` KMP 判定层（VIP 章节正文仍由服务端按账号下发）
- **高级与排查**：Java 层隐藏敏感包名、宿主探测命令观测/拦截、内置命中审计/激励链/网络 URL 日志开关

## 使用方法

1. 安装支持 Modern API 102+ 的 LSPosed 框架
2. 安装本模块 `FanqiePure-v1.0.0.apk`
3. 在 LSPosed 中启用「番茄净化」，确认作用域已勾选 `com.dragon.read`
4. 打开「番茄净化」设置页按需调整开关，强停并重新打开番茄小说生效

欢迎在 [GitHub Issues](https://github.com/Lovest20018/FanqiePure/issues) 提交反馈。

> 免责声明：仅供学习研究，请自行评估账号与使用风险。

基于 [afwfv/FanqieHook](https://github.com/afwfv/FanqieHook) 持续维护 · [MIT License](LICENSE)
