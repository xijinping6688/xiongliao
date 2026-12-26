# 雄聊 v0.1

去中心化、超级隐私的通讯软件。借鉴 Telegram 等软件的好体验，但去掉它们的缺点：
没有云端明文聊天、没有广告和追踪、没有一家公司能封你的号。界面是液态玻璃风格
（半透明毛玻璃、镜面高光、大圆角、悬浮底栏），深海军蓝 + 亮蓝 + 暖金配色，
图标为作者照片。

> 官网：[https://xl.xingqiba888.top](https://xl.xingqiba888.top)
> 下载 Android 版：[雄聊 v0.1 Release](https://github.com/xijinping6688/xiongliao-web/releases/download/v0.1/xiongliao-v0.1.apk)
> 免费、无广告、无支付。

**作者 Telegram：[@D6X88](https://t.me/D6X88)**
**作者 Telegram 频道：[https://t.me/xijinping5864](https://t.me/xijinping5864)**

## 注册与登录（没有验证码）

三种方式任选，也可以都不选：

- **手机号注册**：手机号 + 密码
- **邮箱注册**：邮箱 + 密码
- **用户名注册**：用户名 + 密码
- **免注册**：不用任何账号，身份就是手机里的密钥，之后也能在设置里绑定账号

原理（没有自己的服务器）：你的密码在手机上通过 PBKDF2（21 万次迭代）派生密钥，
把身份密钥加密成一团密文，发布到公共中继和 Nostr 公共节点上。在另一台手机输入
账号+密码，手机把密文取回来在本地解密登录。**密码从不上传，中继只能看到密文，
不知道你是谁。** 密码强度决定密文强度，请用长密码。登录输错多次会暂时锁定。

老实说：手机号/邮箱绑定是**自签名**的（没有短信/邮件验证服务，所以没有验证码），
别人搜到你的名片后应核对指纹防冒充。以后可以接入验证服务升级。

## 密码库与找回密码（密码不会丢第二次）

- 注册时账号密码和恢复码**自动存入本机加密密码库**；每次改密码、重置密码后自动更新。
- 密码库用指纹/面容（BiometricPrompt）或独立 PIN 解锁，2 分钟无操作或切后台自动锁定，
  输错多次暂时锁定。每个人的密码库只在自己手机上，用设备密钥（Android Keystore）加密：
  别人打不开你的，你也打不开别人的，中继上只有各自密码加密的密文。
- 登录页可以**从密码库填充**账号密码（需先解锁密码库）。
- 注册时生成**恢复码**，强制保存流程（存密码库 + 复制 + 确认已保存）。
- **忘记密码**：账号 + 恢复码（或可选密保答案）→ 设置新密码 → 生成**新的恢复码**
  （旧的作废）并再次强制保存。可以反复找回，不是一次性的。
- 密码库可**导出/导入加密备份文件**，换手机/重装不丢；数据格式稳定，应用升级不丢。
- 底线：密码、恢复码、密码库备份全丢了，账号无法找回——没有服务器和客服能重置。

## 语音 / 视频通话（大白话说明）

点私聊右上角 📞 语音、📹 视频即可。通话用 WebRTC：两台手机尽量**直接点对点**
连接（P2P），声音画面端到端加密；只有呼叫信令（相当于“敲门”信号）经过加密中继。
同一 Wi-Fi 最稳最快；移动数据下靠公共 STUN/TURN 服务器穿透，个别严格网络可能接不通，
换 Wi-Fi 或稍后再试。群通话当前为一对一（在群里选一位成员拨打）。
来电有全屏提醒和铃声，后台也能接（保持雄聊后台运行、允许通知和全屏提醒）。

## 大文件传输（两种模式）

- **离线中继模式**：文件切成 1MB 分片逐个加密上传公共中继，对方上线自动下载拼装，
  有进度、断点续传（ACK 位图）、分片哈希校验，架构支持最大 2GB。但免费公共中继
  （ntfy.sh）有每日消息数/带宽限制和约 12 小时保留时间，超大文件会很慢、可能要分几天
  或换自建中继——界面里会明确提示。
- **直连 P2P 模式**：双方同时在线、同一 Wi-Fi 时，流式 TCP 直连传输，只受手机存储
  空间限制，可传多 GB，不占中继流量。
- 全程流式分片，不把整个文件读进内存；分片在本地加密存储，拼装时校验整文件哈希。

## 需要翻墙吗？（连接说明）

雄聊本身**不需要 VPN**。默认内置多个不同国家/服务商的公共中继
（ntfy.sh、ntfy.envs.net、ntfy.adminforge.de、ntfy.tedomum.fr、ntfy.jae.fi）
自动切换，一个连不上自动用下一个；通话 STUN 也来自多家服务商（Google、Cloudflare、
Nextcloud 等），不只依赖 Google。同一 Wi-Fi 下的局域网直连聊天和直连传文件
完全不经过中继，交换过联系人后断网也能在局域网用。

实话实说：如果你的网络把所有公共中继都挡住了，离线送达和通话信令会失败，
直到添加一个能连通的中继或换网络——我们不能保证每个网络都能连通海外公共中继。
在「设置 → 中继服务器列表」可以逐个测速看可用状态，添加自定义中继
（任何兼容 ntfy 协议的公共或自建中继都可以，协议很简单），或恢复默认列表。

## 其他功能

- 私聊、群聊、频道、动态（朋友圈式，加密分享给好友，可点赞评论）、收藏夹、
  本地机器人小助手（/help）
- 文字、图片、文件、语音消息、表情、贴纸、投票、位置、联系人名片、定时发送
- 回复、回应、编辑、删除（本地/对所有人）、转发、置顶消息
- 聊天文件夹（全部/私聊/群聊/频道/归档）、消息全文搜索、草稿自动保存
- 按手机号/邮箱/用户名找人（对方开启“允许被找到”时）、扫码/邀请码加好友、
  局域网自动发现
- 群成员管理：群主移除成员后自动更换群密钥
- 阅后即焚、应用锁 PIN、防截屏、紧急销毁
- 全部数据加密备份导出/导入；多设备同步（加密同步聊天/联系人/动态/密码库）
- 主题色（金/蓝/绿/紫/粉）、字体大小
- 前台服务保持中继长连接：后台也能收到消息和来电提醒（通知栏有常驻提示）
- 隐私默认最严：已读、正在输入、在线、最后上线默认全关；无广告无追踪

## 已知限制（实话实说）

- 手机号/邮箱绑定为自签名，无短信/邮件验证（所以也没有验证码）。
- 密码+恢复码+密码库备份全丢 = 账号无法找回。
- 通话在严格 NAT/移动网络下可能接不通（公共 TURN 不保证可用）；群通话为一对一。
- 中继大文件受免费公共中继限速和保留时间影响；多 GB 请用同一 Wi-Fi 直连。
- 中继能看到包裹大小和时间，看不到内容和身份；极高 IP 隐私需求请配 VPN/Tor。
- 极端省电 ROM 可能杀后台，影响来电/消息实时性；请把雄聊加入后台白名单。
- 当前为 debug 签名，正式发布前换正式签名并做安全审计。

## 双机实测方法

见 TEST-CHECKLIST.md，包含：注册→密码库查看密码→退出→密码库填充登录→
忘记密码→恢复码重置→新恢复码保存→第二次找回；语音/视频通话（同 Wi-Fi 与移动数据）；
大文件直连与中继续传；动态、群聊、频道等。

## 构建

纯 Java、无 Gradle、无 AndroidX，程序化 UI。APK 只含 arm64-v8a + armeabi-v7a
原生库（不带 x86），目标远低于 120MB 上限，不要臃肿。

```bash
export ANDROID_HOME=~/android-sdk   # 需要 JDK 17、platform 34、build-tools 34.0.0
./build.sh   # 自动下载并校验 ZXing 与 WebRTC AAR（Maven Central）
# 产物：~/workspace/your_files/xiongliao-v0.1.apk
```

包名 `com.xiongliao.app`，minSdk 26（Android 8.0+），targetSdk 34。

## 目录

- `MainActivity.java` — 界面与消息引擎（液态玻璃 UI）
- `Account.java` — 账号注册/登录/恢复码/发现名片（PBKDF2）
- `Nostr.java` — Nostr 公共节点持久化（secp256k1 + BIP-340 + WebSocket）
- `CallActivity.java` / `CallManager.java` / `Signaling.java` — WebRTC 通话
- `RelayService.java` / `Net.java` — 前台服务、中继长连接、局域网
- `FileTransfer.java` — 大文件分片/续传/直连
- `Crypto.java` / `Store.java` — 加密与加密本地存储

## 作者

- Telegram：[@D6X88](https://t.me/D6X88)
- Telegram 频道：[https://t.me/xijinping5864](https://t.me/xijinping5864)

## v0.1 全功能清单（本版新增）

- **相册与视频**：相册权限（Android 13+ 照片/视频分开申请，旧版存储权限）+ 应用内相册网格多选；
  免权限系统选择器也在。视频带封面、时长，分片加密发送，聊天内播放。
  拒绝权限时有说明和去系统设置的按钮，不给权限也能聊天。
- **删除**：撤回/对所有人删除**无时间限制**，群主/管理员可删成员消息，频道主可删帖子；
  删除**不留痕**（无占位提示，列表预览/未读/搜索/引用/通知同步清理）；
  仅删除自己这边、清空聊天记录也支持。对方已截图或保存到应用外的副本删不掉。
- **阅后即焚照片/视频**：看一次后双方删除，查看时防截屏。
- **密封发件人**：中继信封里没有发件人公钥/昵称明文（临时密钥 + 身份在密文内）。
  中继仍能看到：收件人主题（公钥哈希）、时间、包裹大小、连接 IP（配 VPN/Tor 可隐藏）。
- **实时位置共享**：15 分钟/1 小时/8 小时，加密更新位置，可点开地图。
- **电脑扫码登录**：`desktop.html` 显示二维码/登录码，手机确认后加密同步会话到电脑。
- **小程序**：记事本、计算器、骰子/硬币、二维码生成、单位换算（全本地，无远程代码）。
- **社区**：多个群聊/频道装进一个社区容器。
- **群功能**：群公告、群文件、群相册、话题列表、话题回复串、论坛模式、
  多条置顶消息、慢速模式、语音房、群语音/视频通话（网状连接，最多约 8 人）。
- **频道**：评论区、匿名管理员发帖、公开 @频道名链接。
- **机器人**：自动回复规则、提醒机器人（/remind）、翻译机器人（/tr）、/dice、/coin，
  命令说明在设置 → 机器人。
- **一次性邀请链接**：24 小时有效、用一次失效；群/频道邀请链接可重置（换群密钥）、
  设有效期、人数上限、加入审批。
- **@用户名**：1-40 字符任意文字/符号（全网唯一），先到先得，签名认领发布到中继/Nostr；
  搜 @用户名加好友，链接 https://xl.xingqiba888.top/@用户名（备用 xiongliao://@用户名）；
  可更换（旧名释放）、可关闭被搜索。作者 @D6X88 是作者的 Telegram 账号，
  与雄聊内用户名是两回事。
- **链接**：用户/群/频道/一次性邀请都有 https://xl.xingqiba888.top 链接 + 二维码 + 纯文本邀请码兜底；
  消息里的链接和 @用户名可点；外部点链接打开雄聊（部署见 website/DEPLOY-DOMAIN.md，
  网站已部署，https 链接可打开落地页）。
- **应急 PIN**：输入应急 PIN 打开空的假资料，真数据隐藏（需先开应用锁）。
- **单聊锁 + 隐藏聊天**：每个聊天可单独设 PIN；隐藏的聊天需解锁才显示。
- **屏幕共享**：一对一视频通话中共享屏幕（系统授权 + 前台服务）。
- **语音转文字**：安卓语音识别听写（识别已录语音文件受系统限制，见应用内说明）。
- **翻译**：内置离线词典（assets/dict）+ 可选在线翻译接口（LibreTranslate 兼容）。
  图片 OCR 未内置引擎（避免臃肿），应用内有说明和打开图片入口。
- **多账号切换**：多个身份快速切换，各自聊天/联系人独立，密码库共用。
- **代理**：HTTP/SOCKS5 代理连中继，带测试按钮。
- **自定义壁纸**：设置 → 壁纸与铃声 → 全局聊天壁纸，或任意聊天菜单 →
  聊天壁纸，都可从手机相册添加自己的照片（相册权限或免权限系统选择器），
  预览里调模糊（毛玻璃）/压暗/填充方式（填充裁剪、完整显示、拉伸），
  设为全局（所有聊天）或仅某个聊天；单聊可跟随全局或设无壁纸。
  自定义照片只加密存在本机（与聊天媒体同一加密存储），不发给任何人；
  「我的壁纸」图库长按可删除（相册原图不受影响）。内置 24 张壁纸保留。
- **液态玻璃主题**：全界面分层半透明玻璃（斜向光泽、镜面高光边、底部内辉光）、
  彩色光晕背景、悬浮玻璃底栏/输入框、玻璃气泡、按压缩放与页面进入动画；
  聊天列表、对话、通话/群通话、密码库、注册登录、设置/关于、动态、频道统一风格，
  Android 12 以下自动降级为同样的半透明渐变（不依赖系统模糊）。
- **内置素材**：24 张液态玻璃壁纸、60 个贴纸、12 个铃声 + 8 个通知音、
  吉祥物高清图、引导图、教程文本、离线词典。APK 因此约 75MB（上限 120MB），
  运行不臃肿：素材按需加载，不常驻内存。
- **作者信息**在「设置 → 关于雄聊」页内（紧凑一行）：作者 Telegram @D6X88、
  频道 t.me/xijinping5864，均可点开。设置主页不放作者大卡片。

## 权限说明（只在用到时申请）

| 权限 | 用途 | 不给会怎样 |
|---|---|---|
| 相册照片/视频 | 应用内相册选照片视频、选自定义壁纸照片 | 用免权限系统选择器 |
| 相机 | 视频通话、群视频 | 只能语音 |
| 录音 | 语音通话、语音消息、听写 | 不能发语音/通话 |
| 通知 | 后台新消息/来电提醒 | 后台不提醒 |
| 定位 | 发送位置、实时位置 | 手动输入地点 |
| 生物识别 | 解锁密码库 | 用 PIN 解锁 |
| 蓝牙 | 通话连蓝牙耳机 | 用听筒/扬声器 |
| 前台服务 | 后台收消息、屏幕共享 | 后台可能被杀 |
| 网络 | 连公共中继 | 只能局域网直连 |

## v0.1 优化轮（versionCode 6）
- 启动/登录：本机优先登录（注册密文先落本机，登录先本机验证，秒进不依赖海外中继）；启动先画界面、后台初始化、8 秒兜底日志/重试，绝不停在启动屏。
- 截图默认允许（防截屏改为设置开关，默认关），方便反馈问题。
- 图标为作者照片；登录页同样显示照片图标。
- 视觉：克制的液态玻璃（深海军蓝 + 单一暖金点缀、降低光泽/光晕、统一圆角与字阶行距），底部导航/通话按钮改线条绘制图标，去 emoji 化。
- 顶栏中继连接状态指示（已连接/连接中/待连接/已关），点开有 VPN 提示与测速入口。
- 空状态引导（聊天/联系人/频道没内容时有加好友、邀请码、创建频道按钮）；返回键行为：聊天→列表→聊天页→连按两次退出。
- 找人/@用户名认领/搜索改为进度弹窗（最多约 15 秒，含开 VPN 提示），不再只有 toast 干等。
- 指纹/手机密码登录：注册/登录后可开启，身份用需用户验证的 Keystore 密钥加密；打开 App 或登录页可用指纹、面容或锁屏密码解锁，账号密码登录始终保留为兜底；设置里可开关。无锁屏/无指纹时有中文说明。密码库解锁同样支持手机锁屏密码（Android 11+）。

## v0.1 (versionCode 9) UI shell rebuild + add-friend fix
- Old UI archived to `archive/old-ui-v8/`. Shell is a plain vertical
  LinearLayout: fixed header (wrap), weighted content, bottom nav (wrap).
  No overlay header; pages scroll inside the content area only.
- Add-friend-by-phone root cause: discovery card was published LAST,
  sequentially to 5 ntfy relays with up to 75s timeouts each, so on a
  slow/blocked network it effectively never went out. Now: discovery
  publishes first and in parallel (ntfy + Nostr), republished on every
  app start (public deterministic seed, no password needed), manual
  "重新发布我的名片" button in Contacts, search runs Nostr+ntfy in
  parallel with phone-format variants (+86/86/bare) and clear Chinese
  errors distinguishing relay-down (open VPN) vs not-found.
- Friend requests: adding by phone/@username/invite now sends an
  encrypted friend-request payload; peer accepts in Contacts page.
- Headless tests: `tools/headless-test/Test.java` (12/12 pass:
  phone normalize, login blob, discovery card verify/tamper,
  friend-request + chat bundle roundtrip, sealed sender, recovery).

## Telegram feature port (code 14)
Added without server/payment: Stories (24h, E2EE to contacts), spoiler
`||text||` tap-to-reveal, formatting (**bold** *italic* `code` ~~strike~~
__underline__), message effects, quiz polls with answer/explanation, group
permissions (send/media/invite/pin/poll, synced to members), local channel
stats, per-chat auto-delete + link-preview toggle, chat export (copy/share),
privacy settings (last seen/avatar/forward source/phone/calls), data &
storage manager, call settings, night schedule, identity card, active
sessions (local), blocked list management, two-step verification status.
Skipped: payment/gifts/Premium emoji/server cloud sync (by design).

## 从源码构建

纯 Java，无 Gradle/AndroidX。需要 JDK 17 与 Android SDK（platform 34、
build-tools 34.0.0）：

```bash
export ANDROID_HOME=$HOME/android-sdk   # 按你的 SDK 路径改
./build.sh
```

`build.sh` 会从 Maven Central 下载 ZXing 与 WebRTC 依赖并校验 SHA-256，
产物默认写到 `~/workspace/your_files/xiongliao-v0.1.apk`（可用 `OUT_APK` 改）。
签名：本地没有 `debug.keystore` 时脚本自动生成调试密钥；自编译包与官方包
签名不同，不能覆盖安装官方版。正式发布请使用自己的正式签名密钥并妥善保管，
切勿把 keystore 提交到仓库（`.gitignore` 已排除）。

## 许可证

雄聊源码目前**未授予开源许可证**，保留所有权利（All rights reserved）；
公开源码供学习与审计，未经作者许可不得再分发或商用。第三方组件见
`NOTICE.md`（ZXing Apache-2.0、WebRTC BSD-3-Clause）。借鉴 Telegram/微信
的功能体验，未使用其代码、素材或商标。

## 社区

LINUX DO：https://linux.do
