# GBQlog Android 管理端

原生 Kotlin + Jetpack Compose 的 GBQlog 后台管理客户端，面向 **任意自建 GBQlog 服务器**，不绑定作者域名或固定 IP。

## 功能

- **登录与服务器配置**：登录页填写服务器地址、用户名、密码；支持域名 / IP / 端口 / 子路径、`http://` 与 `https://`（含局域网明文 HTTP）；最近使用的服务器和用户名保存在本机，令牌失效自动刷新。
- **活动（快速 QSO）**：参考 N1MM Entry Window 与 Wavelog 快速录入逻辑的架台窗口。大号呼号输入框自动聚焦，回车 / 输入法完成直接记录并清空呼号，保留波段、模式与频率；常用波段芯片、波段/模式下拉，按波段记忆频率，模式切换自动带出默认频率与 RST；可选日志簿与台站；网格 / POTA / SOTA / WWFF / 备注可展开填写。联网实时预校验（`GET /api/logbooks/{id}/qso/precheck`，返回 DXCC、旗帜、地区、DUPE、历史通联次数与最近一次摘要），离线时用本地最近通联与待同步队列查重。
- **离线与同步**：输入草稿自动保存与恢复；离线或网络异常时记录进入待同步队列（按服务器 + 账号隔离），本地缓存日志簿、台站与最近通联供离线使用；恢复网络且开启自动同步时自动逐条上传，支持手动同步、失败原因展示与删除待同步记录。
- **概览**：全部 / 单一日志簿切换，通联总数、本月新增、DXCC、日志簿数，QSL 收发统计，波段 / 模式分布，最近通联（呼号右侧展示旗帜、DXCC 与地区）。
- **通联日志**：按呼号 / 波段 / 模式检索与分页；新增、编辑、删除；通联时间按本地时区选择并转 UTC 保存；编辑时保留 LoTW / eQSL / 坐标 / 确认来源等未展示字段；列表卡片呼号右侧展示旗帜、DXCC 与地区。
- **QSL 收发**：寄卡列表（新增寄卡，排期 / 已寄出 / 忽略 / 标记签收 / 删除）、收卡列表（QSO 收卡标记收到 / 撤销，独立来卡展示）；点击寄卡 / 收卡卡片弹出详细概览（卡片编号、状态、递送/邮寄方式、单号、关联 QSO 数、波段/模式、时间、RST、台站、网格、活动参考、备注、签收/邮箱/图片状态等）；卡片呼号右侧展示旗帜、DXCC 与地区（独立来卡按收件呼号解析）。
- **底部导航**：活动 / 概览 / 日志 / QSL / 我的。
- **我的**：账号信息、日志簿管理（子页面，带返回栏）、系统设置（主题模式：跟随系统 / 浅色 / 深色；6 种主题色；快速通联默认功率；恢复网络自动同步；离线待同步队列管理与清空；版本/服务器信息）、应用更新（检查更新、下载并安装、实时显示阶段 / 百分比 / 已下载与总字节 / 速度 / 剩余时间 / 当前操作；下载后校验包名与签名并调起系统安装器）、退出登录。
- **品牌图标**：启动图标为自适应蓝色电台塔图标（`mipmap-anydpi-v26` + 各密度 PNG），登录页与「我的」使用 `res/drawable-nodpi/ic_brand.png`。
- **审计使用端（1.82.0）**：`ApiClient` 对所有请求附带 `X-GBQ-Client: android`、`X-GBQ-Client-Version: BuildConfig.VERSION_NAME` 与 `User-Agent: GBQlog-Android/<版本>`，管理端操作审计可区分 Android 端。

## 通用化约定

- 源码内**没有任何默认服务器地址**，所有请求都发往登录时填写的服务器。
- 服务器地址规范化规则见 `data/UrlUtils.kt`：无协议默认 `http://`（便于局域网 IP），自动去掉末尾 `/` 与 `/api`。
- 微信小程序 AppID / AppSecret、后端微信配置均不在 Android 源码内；Android 端只消费后端已公开的 REST 接口。

## 构建环境

- JDK 17+（本机验证：JDK 21）
- Android SDK：`compileSdk / targetSdk = 37`，`minSdk = 24`，Build-Tools 36+
- Gradle Wrapper 9.5.0，Android Gradle Plugin 9.3.2，Compose 编译器插件 2.2.10
- `local.properties` 写入本机 SDK 路径（已 gitignore），或使用环境变量 `ANDROID_HOME`

## 构建与测试

```bash
cd android
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew assembleRelease
```

Windows 使用 `gradlew.bat`。产物位置：

- Debug：`android/app/build/outputs/apk/debug/app-debug.apk`（`applicationId` 带 `.debug` 后缀）
- Release：`android/app/build/outputs/apk/release/app-release.apk`（配置签名后才有签名，否则为 `app-release-unsigned.apk`）

> 若 Windows 上仓库路径包含中文/括号导致 Gradle 单测报 `ClassNotFoundException`，可将项目放到纯 ASCII 路径，或用 Gradle `--init-script` 将 `layout.buildDirectory` 指到 ASCII 目录后执行测试；正常构建 APK 不受影响。

## 发布签名（仓库外管理）

签名配置按以下顺序读取，**任选其一**，不要提交到仓库：

1. 环境变量 `GBQLOG_ANDROID_KEYSTORE_PROPERTIES` 指向 properties 文件（推荐）；
2. `android/keystore.properties`；
3. `android/app/keystore.properties`；后两者已被 `android/.gitignore` 忽略。

properties 字段（示例见 `keystore.properties.example`）：

| 字段 | 说明 |
| --- | --- |
| `storeFile` | JKS / PKCS12 keystore 路径；相对路径按 properties 文件所在目录解析，推荐绝对路径并放在仓库外 |
| `storePassword` | keystore 密码 |
| `keyAlias` | 签名 key 别名 |
| `keyPassword` | key 密码 |

未找到 properties 或 `storeFile` 为空时，Release 仍可构建，但产物为未签名 APK。

> **正式发布要求**：维护者发布 Android Release 时必须使用部署 Agent 预先写入仓库外的正式 release keystore 签名，不要临时重新生成或更换 key；禁止用 debug 签名、测试签名或未签名包上传。上传前用 `apksigner verify` 校验包名、versionName 与证书指纹。其他部署者/开源构建者应使用自己的正式 release keystore，同样不要提交到仓库。

## 目录

```
android/
├─ app/src/main/java/xyz/mlxkj/gbqlog/admin/
│  ├─ MainActivity.kt          入口与登录态切换
│  ├─ data/                    ApiClient / GbqRepository / Models / SessionStore / UrlUtils / TimeUtils / AppUpdate / SettingsStore / OfflineStore / QuickQsoLogic
│  └─ ui/                      Theme / Components / Login / Main / Activity / Dashboard / Qso / Qsl / Logbooks / Profile（系统设置与应用更新）
├─ app/src/main/res/           自适应启动图标（mipmap-anydpi-v26 + mipmap-*）、drawable-nodpi/ic_brand.png、drawable/ic_launcher_foreground.png、values/colors.xml
├─ app/src/main/res/xml/       file_paths.xml（更新 APK 的 FileProvider 共享路径）
├─ app/src/test/java/...       UrlUtils / TimeUtils / Models / Update / QuickQsoLogic 单元测试（15 项）
├─ app/build.gradle.kts        版本 1.82.0（versionCode 18200），签名读取逻辑
├─ gradlew / gradlew.bat       Gradle Wrapper 9.5.0
└─ keystore.properties.example
```

## 给部署 Agent 的提示词（可直接复制）

```text
请为 GBQlog 当前发布版本完成以下部署（Git 公开仓库，凭据只在仓库外维护）：

一、后端与 Web
1. 部署 backend 新包与 frontend 新 dist；启动时确认 Flyway 迁移 V47__wx_miniprogram.sql 与 V48__audit_actor_client.sql 已执行。
2. 后端环境变量（可选，不配也能运行，只是后台不显示小程序码，网页二维码仍可用）：
   GBQLOG_WX_MP_APP_ID=<微信小程序 AppID>
   GBQLOG_WX_MP_APP_SECRET=<微信小程序 AppSecret>
   GBQLOG_WX_MP_PAGE=pages/gateway/gateway
   GBQLOG_WX_MP_ENV_VERSION=release
   对应配置项为 gbqlog.wechat.mini-program.*，不要把真实值写入仓库。
3. 反向代理需保证 /api 与前端静态资源可访问，公开页与小程序接口走同一域名。

二、微信小程序（游客端，源码在 wx_miniprogram/）
1. 在微信公众平台创建/选择小程序，取得 AppID；把 AppID 写入 wx_miniprogram/project.config.json 的 appid（源码占位为 touristappid）。
2. 修改 wx_miniprogram/config.js 的 apiBase 为线上 GBQlog HTTPS 站点地址（其他部署者也按自己站点改）。
3. 在微信公众平台「开发管理 → 开发设置 → 服务器域名」登记 request 合法域名（必须 HTTPS，与 apiBase 同域）。
4. 用微信开发者工具导入 wx_miniprogram，确认已包含 pages/gateway/gateway、pages/confirm/confirm、pages/card-sign/card-sign 等页面，上传并提交审核发布；发布后再配置后端 AppID/AppSecret 生成小程序码。
5. 如小程序使用体验版联调，可把 GBQLOG_WX_MP_ENV_VERSION 临时设为 trial。

三、Android 管理端 release 签名包（源码在 android/）
1. 优先使用部署 Agent 已写入仓库外的正式 release keystore，不要临时重新生成或更换；仅在首次确实没有正式 key 时用 keytool 新建并安全备份、限制访问权限；禁止提交 keystore、密码或 properties 到 Git。
2. 在仓库外创建 keystore.properties（字段 storeFile / storePassword / keyAlias / keyPassword），设置环境变量 GBQLOG_ANDROID_KEYSTORE_PROPERTIES 指向该文件。
3. 执行：
   cd android
   ./gradlew testDebugUnitTest
   ./gradlew assembleRelease
4. 用 apksigner verify --verbose 验证 APK 签名，确认包名 xyz.mlxkj.gbqlog.admin、versionName 与本次发布版本一致；把正式签名 APK 作为 Release 附件上传（禁止上传未签名包、debug 签名包或临时签名包）。
5. Android 登录页默认不绑定任何服务器，用户自行填写部署的 GBQlog 地址即可（支持 http/https、端口与局域网地址）。
```
