# GBQlog 当前状态

本文档只记录项目**当前版本的状态与进度**，按现状描述各端能力、仓库与发布状态、测试基线、待办事项和部署边界；不承担版本变更日志或历史沿革的记录职责。历史变更请看 [CHANGELOG.md](CHANGELOG.md)。

## 1. 当前版本与 Git 状态

| 项目 | 当前状态 |
| --- | --- |
| 当前版本 | **1.83.0** |
| 后端版本号 | `backend/pom.xml` = 1.83.0 |
| 前端版本号 | `frontend/package.json` / `package-lock.json` = 1.83.0 |
| Android 版本 | `versionName = 1.83.0`，`versionCode = 18300` |
| 小程序版本 | `wx_miniprogram/config.js` 的 `clientVersion = 1.83.0` |
| Docker 默认版本 | `GBQLOG_VERSION=1.83.0`（`docker/.env.example`、`docker/docker-compose.yml`） |
| 当前分支 | `master` |
| 当前标签 | `v1.83.0` |
| Git 远端 | GitHub 与 Gitee 的 `master`、`v1.83.0` 已同步 |
| 数据库迁移 | 最新为 `V48__audit_actor_client.sql`（`audit_log` 新增 `actor_type / actor_account / client_type / client_version`）；后续结构变更必须从 `V49` 开始，已发布脚本不可修改 |
| 发布状态 | GitHub Release 与 Gitee Release 发布 `v1.83.0`，各 5 个上传资产并通过下载大小校验 |
| 工作区状态 | 仓库内已追踪文件干净，无未提交改动 |

### 当前 Release 资产

| 资产 | 大小 | 说明 |
| --- | ---: | --- |
| `gbqlog-server-1.83.0.jar` | 58,761,269 B | 后端服务端 jar |
| `gbqlog-dist-1.83.0.tar.gz` | 2,952,918 B | Web 前端 `dist/` 打包，根目录含 `index.html` 与新品牌图标 |
| `gbqlog-src-1.83.0.tar.gz` | 约 2.5 MB | 源码树打包（根目录 `gbqlog/`，不含 target / node_modules / dist / build / 凭据） |
| `gbqlog-android-1.83.0.apk` | 12,565,912 B | Android 正式签名 Release 包（1.83.0 / 18300） |
| `gbqlog-wx-miniprogram-1.83.0.tar.gz` | 37,083 B | 微信小程序游客端源码包，根目录 `wx_miniprogram/`，AppID 为占位 `touristappid`，含本地品牌图标 `images/logo.png` |

发布地址：

- GitHub：https://github.com/liujitong/GBQlog/releases/tag/v1.83.0
- Gitee：https://gitee.com/liujitong/gbqlog/releases/tag/v1.83.0

### Android 签名状态

- 包名：`xyz.mlxkj.gbqlog.admin`。
- 正式 Release APK 已使用仓库外正式 release keystore 签名并通过 `apksigner verify` 校验。
- 校验结果：包名 `xyz.mlxkj.gbqlog.admin`、`versionCode=18300`、`versionName=1.83.0`；APK Signature Scheme v2 通过；证书 DN 为 `CN=GBQlog, OU=LIUJITONG, O=LIUJITONG, L=Harbin, ST=Heilongjiang, C=CN`；SHA-256 证书指纹为 `88:A9:C3:B0:FB:2D:D7:CD:5E:D9:23:64:6E:65:D9:E5:E9:A5:FF:1B:02:90:48:85:0C:AA:E5:C0:8F:BE:21:43`。
- keystore、口令和 `keystore.properties` 全部保存在仓库外，不随源码发布。
- 当前签名配置支持 `GBQLOG_ANDROID_KEYSTORE_PROPERTIES` 指向仓库外 properties 文件，`storeFile` 的相对路径按 properties 文件所在目录解析。

## 2. 整体运行状态

| 环境 | 当前部署版本 | 状态 |
| --- | --- | --- |
| 公网生产环境 | 1.78.0 | 1.83.0 尚未部署，等待管理员通过系统更新或部署 Agent 上线 |
| 内网环境 | — | 测试宿主机近期不可达，部署前需要先探测连通性 |
| 本地开发环境 | 1.83.0 源码 | 后端可使用 H2 文件库直接启动；前端依赖可重新安装构建 |

部署 1.83.0 后需要重点核对：

1. 管理后台「系统管理 → 系统更新」或部署流程是否正确拉取 1.83.0 的 jar 与前端 dist。
2. `GET /api/meta/config` 返回的 `data.version` 是否更新为 `1.83.0`。
3. 后端启动日志是否确认 Flyway 已处于 V48（`V48__audit_actor_client.sql`，1.83.0 不新增迁移），`audit_log` 新字段存在。
4. 前端浏览器强刷后是否加载新的静态资源 hash；系统管理 → 操作审计是否正确显示操作人 `OUT` 徽标、使用端标签与使用端筛选。
5. 分别用 Web、Android 与小程序访问后，审计日志的 `client_type` 是否分别显示 `WEB`、`ANDROID`、`MINIPROGRAM`；API 令牌与 Wavelog 导入是否显示 `OUT` 且 `actor_account` 保留真实账号。
6. 管理员在「系统管理 → 微信小程序」保存配置并测试生码是否成功；`GET /api/meta/config` 是否返回 `miniprogramEnabled`（启用且已配置）与 `miniprogramWechatRedirect`；QSO 确认/QSL 签收弹窗是否可切换并打印小程序码；微信内打开公开确认/签收链接是否自动跳转小程序，失败或点「留在网页版」是否继续网页版。

## 3. 各端当前能力状态

### 3.1 后端服务

- 技术栈：Spring Boot 3.3.5、Java 21、Spring Security 6、MyBatis-Plus 3.5.9、Flyway 10、MySQL 8（生产）/ H2（开发）。
- 账号与权限：注册/登录、JWT 双令牌续期、BCrypt 密码、RSA 传输加密、邮箱验证码限流（同一 IP+邮箱 15 分钟 5 次、同一 IP 15 分钟 20 次，超出业务码 429）、API Token、系统管理员与普通用户角色。
- 微信小程序运行时配置与跳转：`MiniProgramSettingsService` 使用 `app_setting` 的 `wxmp.enabled / appId / appSecret / page / envVersion / width / wechatRedirect` 保存运行时配置，未配置字段回落环境变量 `GBQLOG_WX_MP_APP_ID/SECRET/PAGE/ENV_VERSION`；管理员接口 `GET/PUT /api/admin/miniprogram-settings` 与 `POST /api/admin/miniprogram-settings/test` 仅系统管理员可用，AppSecret 不回显且不写审计。公开入口 `GET /api/public/qso/{token}/wechat-entry` 与 `GET /api/public/card/{token}/wechat-entry` 先校验公开令牌再生成微信 URL Link（24 小时缓存，配置变更失效），无效令牌不消耗微信配额；URL Link 生成失败返回业务 502，公开页留在网页版。\n- 公开接口边界：公开元数据仅白名单 `config / site / spots / satellites / bands / modes / stats / wavelog-api`，`/api/meta/update` 必须登录；`/api/setup/status` 初始化后隐藏管理员用户名；`/api/setup/checks` 初始化后仅 `SYSTEM_ADMIN`；`/h2-console/**` 仅在 `spring.h2.console.enabled=true` 时放行；Wavelog CORS 补齐 `/api/v2`。
- 呼号与日志簿：呼号由系统管理员登记；日志簿按执照呼号建立；一个日志簿下可有多个台站与操作员，支持 OWNER / OPERATOR / VIEWER 权限和软删除。
- QSO 日志：完整 ADIF 字段、分页筛选、批量导入导出；ADIF 支持全量导出、按预设导出和按字段勾选导出，核心字段始终保留。
- 快速 QSO 预校验：`GET /api/logbooks/{logbookId}/qso/precheck?callsign=&band=&mode=`（需登录，遵循日志簿读权限与操作员隔离）返回呼号 DXCC/旗帜/地区、同呼号+波段+模式 DUPE、历史次数与最近一次通联摘要；空呼号返回空结构而不报错。
- DXCC 与地区：内置 346 个 DXCC 实体标准中文名与英文名；支持中国 31 个省级行政区、日本 10 个呼号区；公开接口与桌面/手机列表均可返回旗帜、DXCC 实体、下一级地区与 ADIF STATE。
- QSL 收发：寄卡与收卡双向状态流、卡片号与卡片图片库、卡片签收链接、关联多 QSO 的卡片展示；收卡支持不关联 QSO 的独立来卡；`QslCard` 响应为独立来卡补齐 contact DXCC/地区字段。
- 电子 QSL：卡片 PNG 渲染并作为邮件附件发送，邮件正文使用附件说明模板，不再内嵌卡片图片。
- LoTW：导入 `.p12` 证书、服务端签名上传 ARRL、自动/手动拉取确认结果、逐条台站匹配与不一致巡检。
- 对外确认与公开日志：公开日志簿免登录浏览；公开确认页与卡片签收页免登录使用；公开日志接口不返回邮箱、备注、地址、精确坐标等隐私字段。
- 第三方集成：`POST /api/v1/qso` 推送接口；Wavelog 兼容 API（`/index.php/api` v1、`/api/v2`）；OpenAPI 3 文档。
- 操作审计：
  - `audit_log` 包含 `actor_type`（`USER` 登录用户 / `EXTERNAL` 第三方接口 / `SYSTEM` 后台任务 / `PUBLIC` 公开页游客）、`actor_account`（第三方真实账号）、`client_type`（`WEB / ANDROID / MINIPROGRAM / API / WAVELOG / SYSTEM / UNKNOWN`）与 `client_version`。
  - API 令牌与 Wavelog 兼容接口等第三方操作人的 `username` 统一记录为 `OUT`，真实账号保留在 `actor_account`；后台任务为 `System`；公开页确认/签收为 `PUBLIC`。
  - 使用端优先读取官方客户端请求头 `X-GBQ-Client` / `X-GBQ-Client-Version`，缺失时按 User-Agent 与路径回退；Wavelog 鉴权成功后在请求上下文记录真实密钥账号；`AsyncJobService` 将触发端写入任务并传递到后台线程与任务审计。
  - `GET /api/admin/audit` 支持 `action / clientType / actorType / page / size`；`GET /api/admin/audit/export` 支持 `format / limit / days / clientType / actorType`，JSON 导出包含新字段，TXT 导出末尾追加使用端、版本、操作人类型与真实账号。
  - 审计保留最近 5 天、最多 1000 条；不记录敏感数据，detail 长度上限 900。
- 运维与更新：系统更新检查与下载进度接口、更新器替换 jar/dist、备份与迁移向导。

### 3.2 Web 管理端

- 技术栈：Vue 3.5、Vite 6、Element Plus、Pinia、vue-i18n、ECharts、three.js、Leaflet。
- 响应式：桌面端表格与手机端卡片流均已实现；QSO 日志、QSL 寄卡/收卡、公开日志在手机宽度下使用卡片布局。
- 品牌图标：`frontend/public/` 为蓝色电台塔图标的 `favicon.svg / favicon.ico / favicon-32.png / favicon-64.png / apple-touch-icon.png / icon-192.png / icon-512.png`；主布局、首页、登录页、首次安装向导、公开日志与公开确认页均使用新品牌图片。
- 呼号徽标：手机端 QSO 日志卡片、QSL 寄卡/收卡卡片、公开日志卡片、公开确认页、卡片签收页均在呼号右侧展示旗帜、DXCC 实体和下一级地区；长名称截断，不挤压时间与状态标签。
- 公开日志：桌面表格与手机卡片流并存；桌面 DXCC 列同步显示下一级地区。
- 操作审计：系统管理 → 操作审计中，第三方操作人显示 `OUT` 徽标及真实账号，后台任务显示 `System`，公开页显示「公开页」；新增「使用端」列（标签 + 版本号）与使用端筛选；查询与导出均携带使用端筛选。
- 二维码展示与打印：QSO 确认弹窗与 QSL 签收弹窗在启用小程序码时默认展示小程序码、可切换网页二维码；打印改为页面根下独立打印区域 `.qr-print-sheet`，按钮随当前选择显示「打印小程序码 / 打印网页二维码」，配置小程序开关和相关凭据且生成成功时可直接打印小程序码，未配置或生成失败回退网页二维码。
- 请求头：axios 请求携带 `X-GBQ-Client: web` 与 `X-GBQ-Client-Version: <package version>`，供后端审计区分 Web 端。
- 微信小程序管理：系统管理 → 微信小程序页签可修改启用开关、微信内自动跳转开关、AppID、AppSecret（不回显，留空保持，可清除已保存的数据库密钥）、小程序码尺寸（280–1280）、生码环境（正式版/体验版/开发版）与落地页，保存后立即生效，并可「测试生码」预览（不写入 `mp_link`）。\n- 微信内自动跳转：公开确认页与卡片签收页在微信内置浏览器（UA 含 `MicroMessenger`）且未带 `?web=1` 时自动请求 URL Link 跳转小程序对应确认/签收页，显示「正在打开微信小程序…」遮罩与「留在网页版」按钮；跳转失败或留在网页版时继续网页确认/签收，与小程序双线并行。\n- 系统更新：系统管理页面提供更新进度弹窗，展示阶段、百分比、已下载/总字节、速度、剩余时间、步骤条与日志。
- 地图与地球视角：地图页使用免 key 高德瓦片（可切换天地图或关闭底图），支持网格覆盖、DXCC/省级完成度与本台台站标记；地球视角按波段显示通联弧线与 DXCC 桌面筛选。
- 公开页面：公开日志、公开确认页、卡片签收页均带多语言切换与移动端适配。

### 3.3 微信小程序（`wx_miniprogram/`）

- 定位：游客端，**不含登录和后台管理**，只调用 `/api/public/**` 公开接口。
- 页面：公开日志 `pages/index/index`、扫码 `pages/scan/scan`、小程序码入口 `pages/gateway/gateway`、通联确认 `pages/confirm/confirm`、卡片签收 `pages/card-sign/card-sign`。
- 品牌图标：公开日志首页优先使用站点配置图标，未配置时展示本地 `images/logo.png`（蓝色电台塔），已移除字母占位回退。
- 呼号徽标：公开日志卡片、通联确认页、卡片签收页均在呼号右侧显示旗帜、DXCC 实体与下一级地区。
- 审计使用端：`utils/api.js` 所有请求携带 `X-GBQ-Client: miniprogram` 与 `X-GBQ-Client-Version: config.clientVersion`（当前 `1.83.0`）；公开确认/签收在后端审计中记为操作人 `PUBLIC`、使用端 `MINIPROGRAM`。
- 配置状态：仓库内 `project.config.json` 的 AppID 保持占位 `touristappid`；正式 AppID 与 AppSecret 不写入仓库，可由部署 Agent 在部署环境或通过 Web 管理端「系统管理 → 微信小程序」写入数据库 `app_setting`（不回显）；数据库未配置字段回落环境变量。
- 入口配置：`config.js` 的 `apiBase` 为可修改的 HTTPS 站点地址；其他部署者需同时替换为自己的 `apiBase` 与小程序 AppID，并同步修改 `clientVersion`。
- 测试状态：9 项 Node 单元测试通过，覆盖链接解析、查询参数清洗、时间与 QSL 文案、呼号徽标文案、工程结构校验与审计使用端请求头。

### 3.4 Android 管理端（`android/`）

- 定位：原生 Kotlin + Jetpack Compose 后台管理客户端，登录页手动填写任意自建 GBQlog 服务器地址，不内置作者服务器地址。
- 技术栈：AGP 9.3.2、Gradle Wrapper 9.5.0、compileSdk/targetSdk 37、minSdk 24、jvmTarget 17。
- 底部导航：活动 / 概览 / 日志 / QSL / 我的。
- 活动（快速 QSO）：参考 N1MM Entry Window 与 Wavelog 快速录入逻辑；大号呼号输入自动聚焦，回车/输入法完成提交并清空呼号、保留波段/模式/频率；波段与模式下拉 + 常用波段芯片；按波段记忆频率；模式切换自动调整默认频率与 RST；功率默认值读取系统设置；可展开填写网格 / POTA / SOTA / WWFF / 备注；联网预校验展示旗帜、DXCC、地区、DUPE、历史通联次数与最近一次摘要，离线使用本地最近通联与待同步队列查重。
- 离线与同步：草稿自动保存与恢复；离线或网络异常自动进入待同步队列；按服务器 + 账号隔离缓存待同步 QSO、日志簿、台站与最近通联（每日志簿 60 条）；恢复网络且开启自动同步时由 `OfflineSync` 逐条上传，支持手动同步、错误展示、单条删除与队列清空。
- 我的：账号信息、日志簿管理子页面（带返回栏，支持 PUBLIC/PRIVATE 切换）、系统设置子页面（主题模式跟随系统/浅色/深色、6 种主题色、快速通联默认功率、恢复网络自动同步、离线待同步队列管理、版本/服务器信息）、应用更新与退出登录。
- 主题与品牌图标：亮/暗色动态调色板覆盖主要卡片、输入框、分段选择器、底栏与弹窗；启动图标为自适应蓝色电台塔图标（`mipmap-anydpi-v26` + 各密度 PNG），登录页与「我的」使用 `res/drawable-nodpi/ic_brand.png`。
- QSL 与呼号徽标：概览最近通联、QSO 日志卡片、QSL 寄卡与收卡卡片均在呼号右侧展示旗帜、DXCC 与地区；QSL 寄卡/收卡卡片点击展示详细概览，独立来卡显示后端解析出的 DXCC 与地区。
- 审计使用端：`ApiClient` 对所有请求附带 `X-GBQ-Client: android`、`X-GBQ-Client-Version: BuildConfig.VERSION_NAME` 与 `User-Agent: GBQlog-Android/<版本>`，审计中显示为 `ANDROID` 并带版本号。
- 应用更新：从当前登录服务器 `GET /api/meta/update?force=true` 获取 Release APK，流式下载并显示阶段、百分比、已下载/总字节、速度、剩余时间与当前操作；下载后校验大小、包名与签名证书摘要，再通过 FileProvider 调起系统安装器。
- 当前构建状态：Release 使用正式 keystore 签名并校验通过（1.83.0 / 18300）。
- 测试状态：15 项单元测试通过，覆盖 URL 规范化、时间与模型映射、呼号地区标签、更新信息解析与格式化、快速 QSO 默认频率/RST/呼号规范化/本地查重、QSL 独立来卡展示字段与预校验地区标签。

## 4. 测试与构建基线

以下为当前源码的实测结果：

| 检查项 | 结果 | 说明 |
| --- | --- | --- |
| 后端全量单元测试 | **150 项通过** | `backend` 下执行 Maven 测试（新增 `MiniProgramSettingsApiTest` 1 项），H2 + Flyway V1–V48 全部启动成功 |
| 后端打包 | 通过 | 产出 `backend/target/gbqlog-server.jar`（58,761,269 B） |
| 前端构建 | 通过 | `npm run build`，Vite 生产构建成功 |
| 前端静态测试 | **24 项通过** | `npm run test:smoke`（新增 1.83.0 小程序运行时配置与微信内自动跳转契约） |
| 微信小程序测试 | **9 项通过** | `node --test wx_miniprogram/tests/miniprogram.test.mjs` |
| Android 单元测试 | **15 项通过** | `testDebugUnitTest` |
| Android Debug/Release 构建 | 通过 | `assembleDebug assembleRelease` |
| Android 正式签名校验 | 通过 | `apksigner verify` v2 签名通过，包名、版本（1.83.0 / 18300）与证书指纹核对一致 |

当前验证覆盖了后端、Web 构建与静态断言、小程序纯函数测试、Android 单测与签名构建；**尚未完成** 管理端微信小程序配置与测试生码的真实微信接口联调、微信内置浏览器自动跳转小程序真机验收、Android 真机/模拟器界面运行时验收、微信开发者工具运行时验收以及浏览器端到端截图验收（包括打印预览中小程序码输出）。

## 5. 关键配置与开源边界状态

- **仓库内不保存凭据**：AppID、AppSecret、Android keystore、签名口令、GitHub/Gitee 发布令牌均只在仓库外或部署环境变量中维护。
- **小程序通用构建**：源码包中 `project.config.json` 为占位 `touristappid`，任何部署者都可以替换为自己的 AppID；后端小程序码配置未启用时回退网页二维码；其他部署者可在 `config.js` 修改 `apiBase` 与 `clientVersion`。
- **Android 通用构建**：源码无默认服务器地址；任何部署者使用自己的服务器与自己的正式 keystore 重新构建即可；审计使用端请求头随包携带。
- **数据库迁移约束**：已发布迁移 V1–V48 不可修改；后续涉及表结构变更需新增 V49 及以后脚本。
- **公开日志隐私边界**：公开日志接口仅返回呼号、时间、波段、模式、RST、网格、DXCC、地区与公开状态字段，不返回邮箱、备注、QTH 详细地址、精确坐标。
- **公开 API 边界**：登录态接口统一走 JWT/API Token 鉴权；公开元数据保持白名单，更新元数据、安装自检、H2 控制台与邮箱验证码限流保持收紧。
- **审计操作端标识边界**：`X-GBQ-Client` 属于客户端自报提示头，官方三端固定发送；后端对缺失头的旧客户端按 User-Agent 与路径回退，非浏览器 UA 归为 `API`；第三方 API 令牌与 Wavelog 接口无论自报什么端都强制归为 `API` / `WAVELOG`、操作人 `OUT`。
- **品牌图标来源**：蓝色电台塔图标由用户提供的 200×200 透明 PNG 生成各端尺寸资源，仓库只保存生成的图标文件，不包含生成脚本。
- **小程序真实配置状态**：微信公众平台的上传、审核与发布仍由部署 Agent 处理；后端 AppID/AppSecret 可由部署环境变量或 Web 管理端写入数据库 `app_setting`（`wxmp.*`，AppSecret 不回显、不写审计），仓库内只保留字段说明和占位值。微信内自动跳转使用 URL Link（`https://wxaurl.cn/...`），要求小程序已发布且为国内非个人主体；`env_version` 仅在小程序外打开时生效，生成失败时公开页自动留在网页版。

## 6. 待办与未完成项

| 项目 | 当前状态 | 下一步 |
| --- | --- | --- |
| 公网部署 1.83.0 | 未部署，线上仍为 1.78.0 | 管理员通过系统更新或部署 Agent 上线，并核对 `/api/meta/config` 的版本号、`miniprogramEnabled` / `miniprogramWechatRedirect` 与管理端微信小程序配置 |
| 内网环境验证 | 宿主机近期不可达，未验证 | 网络恢复后先探测连通性，再验证 Docker 与数据库迁移 |
| 微信小程序线上版本 | 未在本次任务中上传/审核 | 部署 Agent 使用本机真实 AppID 配置上传并发布，同步更新 `config.js` 的 `apiBase` 与 `clientVersion`；仓库内保持占位配置 |
| 微信开发者工具运行验收 | 未执行 | 导入 `wx_miniprogram/`，检查公开日志品牌图标、呼号徽标、确认页与签收页跳转及审计使用端标识；验证 URL Link 跳转确认/签收页 |
| Android 真机/模拟器验收 | 未执行 | 安装 `gbqlog-android-1.83.0.apk`，检查活动快速 QSO、离线待同步与同步、主题设置、日志簿、QSL 详情、应用更新以及审计中的 Android 端标识 |
| Web 端到端截图验收 | 未执行 | 检查新品牌图标、公开页、管理端操作审计 OUT/使用端展示、系统管理 → 微信小程序配置与测试生码、小程序码打印预览，以及模拟微信 UA 打开公开确认/签收页自动跳转与小屏回到网页版流程，确认无样式回归 |
| 操作审计第三方真实账号 | 已在 `actor_account` 记录，但 UI 仅在 `OUT` 下方单行显示 | 如需按真实账号筛选或展开查看，在后续版本扩展筛选条件与详情弹窗 |

## 7. 维护入口

- 仓库内开发规范与架构约定：`AGENTS.md`
- 版本变更日志：`CHANGELOG.md`
- 多端客户端说明：`docs/技术/多端客户端.md`、`android/README.md`、`wx_miniprogram/README.md`
- 部署与签名：`docs/维护/多端部署与签名.md`、`docs/维护/部署运维.md`
- API 与集成：`docs/技术/API与集成.md`
- 软件更新：`docs/维护/软件更新.md`
- 本机敏感指南与线上运行状态保存在仓库外，不随仓库提交。

---

*状态核对日期：2026-12-31；对应版本 1.83.0（tag `v1.83.0`）。*
