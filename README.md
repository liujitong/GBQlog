# GBQlog 当前状态

本文档只记录项目**当前版本的状态与进度**，按现状描述各端能力、仓库与发布状态、测试基线、待办事项和部署边界；不承担版本变更日志或历史沿革的记录职责。历史变更请看 [CHANGELOG.md](CHANGELOG.md)。

## 1. 当前版本与 Git 状态

| 项目 | 当前状态 |
| --- | --- |
| 当前版本 | **1.80.3** |
| 后端版本号 | `backend/pom.xml` = 1.80.3 |
| 前端版本号 | `frontend/package.json` / `package-lock.json` = 1.80.3 |
| Android 版本 | `versionName = 1.80.3`，`versionCode = 18003` |
| Docker 默认版本 | `GBQLOG_VERSION=1.80.3`（`docker/.env.example`、`docker/docker-compose.yml`） |
| 当前分支 | `master` |
| 最新提交 | `0f8647d`（`feat(1.80.3): 手机端呼号统一展示旗帜、DXCC 与地区`） |
| 当前标签 | `v1.80.3` |
| Git 远端 | GitHub 与 Gitee 的 `master`、`v1.80.3` 均已同步 |
| 数据库迁移 | 最新为 `V47__wx_miniprogram.sql`（`mp_link` 表）；新增结构变更必须从 `V48` 开始，已发布脚本不可修改 |
| 发布状态 | GitHub Release 与 Gitee Release 均已发布 `v1.80.3`，各 5 个上传资产并通过下载大小校验 |
| 工作区状态 | 仓库内已追踪文件干净，无未提交改动 |

### 当前 Release 资产

| 资产 | 大小 | 说明 |
| --- | ---: | --- |
| `gbqlog-server-1.80.3.jar` | 58,732,602 B | 后端服务端 jar |
| `gbqlog-dist-1.80.3.tar.gz` | 2,820,194 B | Web 前端 `dist/` 打包，根目录含 `index.html` |
| `gbqlog-src-1.80.3.tar.gz` | 2,255,394 B | 源码树打包 |
| `gbqlog-android-1.80.3.apk` | 12,370,896 B | Android 正式签名 Release 包 |
| `gbqlog-wx-miniprogram-1.80.3.tar.gz` | 18,716 B | 微信小程序游客端源码包，根目录 `wx_miniprogram/`，AppID 为占位 `touristappid` |

发布地址：

- GitHub：https://github.com/liujitong/GBQlog/releases/tag/v1.80.3
- Gitee：https://gitee.com/liujitong/gbqlog/releases/tag/v1.80.3

### Android 签名状态

- 包名：`xyz.mlxkj.gbqlog.admin`。
- 正式 Release APK 已使用仓库外正式 release keystore 签名并通过 `apksigner verify` 校验。
- 校验结果：APK Signature Scheme v2 通过；证书 DN 为 `CN=GBQlog, OU=LIUJITONG, O=LIUJITONG, L=Harbin, ST=Heilongjiang, C=CN`；SHA-256 证书指纹为 `88:A9:C3:B0:FB:2D:D7:CD:5E:D9:23:64:6E:65:D9:E5:E9:A5:FF:1B:02:90:48:85:0C:AA:E5:C0:8F:BE:21:43`。
- keystore、口令和 `keystore.properties` 全部保存在仓库外，不随源码发布。
- 当前签名配置支持 `GBQLOG_ANDROID_KEYSTORE_PROPERTIES` 指向仓库外 properties 文件，`storeFile` 的相对路径按 properties 文件所在目录解析。

## 2. 整体运行状态

| 环境 | 当前部署版本 | 状态 |
| --- | --- | --- |
| 公网生产环境 | 1.78.0 | 1.80.3 尚未部署，等待管理员通过系统更新或部署 Agent 上线 |
| 内网环境 | — | 测试宿主机近期不可达，部署前需要先探测连通性 |
| 本地开发环境 | 1.80.3 源码 | 后端可使用 H2 文件库直接启动；前端依赖可重新安装构建 |

部署后需要重点核对：

1. 管理后台「系统管理 → 系统更新」或部署流程是否正确拉取 1.80.3 的 jar 与前端 dist。
2. `GET /api/meta/config` 返回的 `data.version` 是否更新为 `1.80.3`。
3. 后端启动日志是否确认 Flyway 迁移停留在 V47，且无新增失败迁移。
4. 前端浏览器强刷后是否加载新的静态资源 hash，避免旧缓存覆盖结果。
5. 如需启用小程序码，部署环境是否正确注入微信小程序 AppID 与 AppSecret；未配置时系统应自动回退网页二维码。

## 3. 各端当前能力状态

### 3.1 后端服务

- 技术栈：Spring Boot 3.3.5、Java 21、Spring Security 6、MyBatis-Plus 3.5.9、Flyway 10、MySQL 8（生产）/ H2（开发）。
- 账号与权限：注册/登录、JWT 双令牌续期、BCrypt 密码、RSA 传输加密、邮箱验证码、API Token、系统管理员与普通用户角色。
- 呼号与日志簿：呼号由系统管理员登记；日志簿按执照呼号建立；一个日志簿下可有多个台站与操作员，支持 OWNER / OPERATOR / VIEWER 权限和软删除。
- QSO 日志：完整 ADIF 字段、分页筛选、批量导入导出；ADIF 支持全量导出、按预设导出和按字段勾选导出，核心字段始终保留。
- DXCC 与地区：内置 346 个 DXCC 实体标准中文名与英文名；支持中国 31 个省级行政区、日本 10 个呼号区；公开接口与桌面/手机列表均可返回旗帜、DXCC 实体、下一级地区与 ADIF STATE。
- QSL 收发：寄卡与收卡双向状态流、卡片号与卡片图片库、卡片签收链接、关联多 QSO 的卡片展示；收卡支持不关联 QSO 的独立来卡；独立来卡由后端按收件呼号解析 DXCC 与地区。
- 电子 QSL：卡片 PNG 渲染并作为邮件附件发送，邮件正文使用附件说明模板，不再内嵌卡片图片。
- LoTW：导入 `.p12` 证书、服务端签名上传 ARRL、自动/手动拉取确认结果、逐条台站匹配与不一致巡检。
- 对外确认与公开日志：公开日志簿免登录浏览；公开确认页与卡片签收页免登录使用；公开日志接口不返回邮箱、备注、地址、精确坐标等隐私字段。
- 第三方集成：`POST /api/v1/qso` 推送接口；Wavelog 兼容 API（`/index.php/api` v1、`/api/v2`）；OpenAPI 3 文档。
- 运维与更新：审计日志、系统更新检查与下载进度接口、更新器替换 jar/dist、备份与迁移向导。

### 3.2 Web 管理端

- 技术栈：Vue 3.5、Vite 6、Element Plus、Pinia、vue-i18n、ECharts、three.js、Leaflet。
- 响应式：桌面端表格与手机端卡片流均已实现；QSO 日志、QSL 寄卡/收卡、公开日志在手机宽度下使用卡片布局。
- 呼号徽标：手机端 QSO 日志卡片、QSL 寄卡/收卡卡片、公开日志卡片、公开确认页、卡片签收页均在呼号右侧展示旗帜、DXCC 实体和下一级地区；长名称截断，不挤压时间与状态标签。
- 公开日志：桌面表格与手机卡片流并存；桌面 DXCC 列同步显示下一级地区。
- 系统更新：系统管理页面提供更新进度弹窗，展示阶段、百分比、已下载/总字节、速度、剩余时间、步骤条与日志。
- 地图与地球视角：地图页使用免 key 高德瓦片（可切换天地图或关闭底图），支持网格覆盖、DXCC/省级完成度与本台台站标记；地球视角按波段显示通联弧线与 DXCC 桌面筛选。
- 公开页面：公开日志、公开确认页、卡片签收页均带多语言切换与移动端适配。

### 3.3 微信小程序（`wx_miniprogram/`）

- 定位：游客端，**不含登录和后台管理**，只调用 `/api/public/**` 公开接口。
- 页面：公开日志 `pages/index/index`、扫码 `pages/scan/scan`、小程序码入口 `pages/gateway/gateway`、通联确认 `pages/confirm/confirm`、卡片签收 `pages/card-sign/card-sign`。
- 呼号徽标：公开日志卡片、通联确认页、卡片签收页均在呼号右侧显示旗帜、DXCC 实体与下一级地区。
- 配置状态：仓库内 `project.config.json` 的 AppID 已恢复为占位 `touristappid`；正式 AppID 与 AppSecret 不写入仓库，由部署 Agent 在本机配置或部署环境注入。
- 入口配置：`config.js` 的 `apiBase` 为可修改的 HTTPS 站点地址；其他部署者需同时替换为自己的 `apiBase` 与小程序 AppID。
- 测试状态：8 项 Node 单元测试通过，覆盖链接解析、查询参数清洗、时间与 QSL 文案、呼号徽标文案、工程结构校验。

### 3.4 Android 管理端（`android/`）

- 定位：原生 Kotlin + Jetpack Compose 后台管理客户端，登录页手动填写任意自建 GBQlog 服务器地址，不内置作者服务器地址。
- 技术栈：AGP 9.3.2、Gradle Wrapper 9.5.0、compileSdk/targetSdk 37、minSdk 24、jvmTarget 17。
- 页面与功能：概览、通联日志检索/新增/编辑/删除、QSL 寄卡/收卡、日志簿公开状态切换、我的/应用更新。
- 呼号徽标：概览最近通联、QSO 日志卡片、QSL 寄卡与收卡卡片均在呼号右侧展示旗帜、DXCC 与地区；独立来卡显示后端解析出的 DXCC 与地区。
- 应用更新：从当前登录服务器 `GET /api/meta/update?force=true` 获取 Release APK，流式下载并显示阶段、百分比、已下载/总字节、速度、剩余时间与当前操作；下载后校验大小、包名与签名证书摘要，再通过 FileProvider 调起系统安装器。
- 当前构建状态：Debug 与 Release 均构建通过；Release 使用正式 keystore 签名并校验通过。
- 测试状态：10 项单元测试通过，覆盖 URL 规范化、时间与模型映射、呼号地区标签、更新信息解析与格式化。

## 4. 测试与构建基线

以下为当前源码的实测结果：

| 检查项 | 结果 | 说明 |
| --- | --- | --- |
| 后端全量单元测试 | **146 项通过** | `backend` 下执行 Maven 测试，H2 + Flyway V1–V47 全部启动成功 |
| 后端打包 | 通过 | 产出 `backend/target/gbqlog-server.jar` |
| 前端构建 | 通过 | `npm run build`，Vite 生产构建成功 |
| 前端静态测试 | **22 项通过** | `npm run test:smoke` |
| 微信小程序测试 | **8 项通过** | `node --test wx_miniprogram/tests/miniprogram.test.mjs` |
| Android 单元测试 | **10 项通过** | `testDebugUnitTest` |
| Android Debug/Release 构建 | 通过 | `assembleDebug assembleRelease` |
| Android 正式签名校验 | 通过 | `apksigner verify` v2 签名通过，包名、版本与证书指纹核对一致 |

当前验证覆盖了后端、Web 构建与静态断言、小程序纯函数测试、Android 单测与签名构建；**尚未完成** Android 真机/模拟器界面运行时验收、微信开发者工具运行时验收以及浏览器端到端截图验收。

## 5. 关键配置与开源边界状态

- **仓库内不保存凭据**：AppID、AppSecret、Android keystore、签名口令、GitHub/Gitee 发布令牌均只在仓库外或部署环境变量中维护。
- **小程序通用构建**：源码包中 `project.config.json` 为占位 `touristappid`，任何部署者都可以替换为自己的 AppID；后端小程序码配置未启用时回退网页二维码。
- **Android 通用构建**：源码无默认服务器地址；任何部署者使用自己的服务器与自己的正式 keystore 重新构建即可。
- **数据库迁移约束**：已发布迁移 V1–V47 不可修改；后续涉及表结构变更需新增 V48 及以后脚本。
- **公开日志隐私边界**：公开日志接口仅返回呼号、时间、波段、模式、RST、网格、DXCC、地区与公开状态字段，不返回邮箱、备注、QTH 详细地址、精确坐标。
- **小程序真实配置状态**：微信公众平台的上传、审核与发布，以及正式 AppID/AppSecret 注入到部署环境，当前仍由部署 Agent 处理，仓库内只保留字段说明和占位值。

## 6. 待办与未完成项

| 项目 | 当前状态 | 下一步 |
| --- | --- | --- |
| 公网部署 1.80.3 | 未部署，线上仍为 1.78.0 | 管理员通过系统更新或部署 Agent 上线，并核对 `/api/meta/config` 的版本号 |
| 内网环境验证 | 宿主机近期不可达，未验证 | 网络恢复后先探测连通性，再验证 Docker 与数据库迁移 |
| 微信小程序线上版本 | 未在本次任务中上传/审核 | 部署 Agent 使用本机真实 AppID 配置上传并发布；仓库内保持占位配置 |
| 微信开发者工具运行验收 | 未执行 | 导入 `wx_miniprogram/`，检查公开日志、确认页、签收页的呼号徽标与页面跳转 |
| Android 真机/模拟器验收 | 未执行 | 安装 `gbqlog-android-1.80.3.apk`，检查登录、QSO/QSL 列表呼号徽标与应用更新流程 |
| 下一数据库迁移 | 尚无 V48 需求 | 后续若新增表结构，按 `V48__*.sql` 新建，不改历史脚本 |

## 7. 维护入口

- 开发与发布约定、模块说明、测试命令：[AGENTS.md](AGENTS.md)
- 历史版本变更：[CHANGELOG.md](CHANGELOG.md)
- 多端客户端与接口：[docs/技术/多端客户端.md](docs/技术/多端客户端.md)
- 多端部署与签名：[docs/维护/多端部署与签名.md](docs/维护/多端部署与签名.md)
- 部署运维与升级：[docs/维护/部署运维.md](docs/维护/部署运维.md)
- 微信小程序说明：[wx_miniprogram/README.md](wx_miniprogram/README.md)
- Android 管理端说明：[android/README.md](android/README.md)

本地开发与构建命令保持以下入口：

```bash
# 后端（默认 dev profile，H2 文件库）
cd backend
mvn spring-boot:run

# 前端
cd frontend
npm install
npm run dev
npm run build
npm run test:smoke

# 微信小程序测试
node --test wx_miniprogram/tests/miniprogram.test.mjs

# Android 单测与构建
cd android
./gradlew testDebugUnitTest
./gradlew assembleDebug assembleRelease
```

*状态核对日期：2026-12-29；对应版本 1.80.3（commit `0f8647d`，tag `v1.80.3`）。*