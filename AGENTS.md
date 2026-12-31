# GBQlog · Agent 开发指南（AGENTS.md）

> 本文件面向在本仓库内协作的 AI Agent 与开发者，是**项目结构与开发约定的单一入口**。先读本页，再按任务跳转到对应章节或 `docs/`；不要一上来全量读取 `docs/`、`CHANGELOG.md` 和整个源码。
>
> - 适用版本：**1.83.0**（2026-12-31 核对）
> - 仓库：`gbqlog`（Git，公开）
> - 本文件为**公开版**：不含任何凭据、主机地址、本机路径或运维敏感信息。本机环境、账号凭据、线上状态等只保存在仓库外的本地 Agent 文档中，**不得写入本文件或其它入库文件**。

---

## 0. 30 秒速览

| 项 | 结论 |
| --- | --- |
| 项目 | GBQlog 业余无线电通联日志（QSO 日志、QSL 卡片、LoTW、eQSL、统计、公开页、Wavelog API 兼容） |
| 后端 | **Spring Boot 3.3.5 + Java 21 + MyBatis-Plus 3.5.9 + Flyway + MySQL 8.4 / H2**，包根 `xyz.mlxkj.gbqlog` |
| 前端 | **Vue 3.5 + Vite 6 + Element Plus 2.9 + Pinia + Vue Router + vue-i18n + ECharts 5 + Leaflet + three.js** |
| 多端（1.80） | `wx_miniprogram/` 微信小程序游客端（原生 WXML/WXSS/JS，无依赖）；`android/` 原生 Kotlin + Jetpack Compose 管理端（任意自建服务器地址） |
| 后端构建 | `backend/mvn test` / `mvn -DskipTests package` → `backend/target/gbqlog-server.jar` |
| 前端构建 | `frontend/npm run build` → `frontend/dist/`；smoke：`npm run test:smoke` |
| 小程序测试 | `cd wx_miniprogram && node --test tests/miniprogram.test.mjs` |
| Android 构建 | `cd android && ./gradlew testDebugUnitTest assembleDebug`（Release 签名见 `docs/维护/多端部署与签名.md`） |
| 数据库迁移 | 只能新增 `backend/src/main/resources/db/migration/V{n}__*.sql`，**已发布脚本严禁修改**；当前最新 **V48（audit_actor_client）**，下一条 **V49** |
| API 包格式 | `ApiResponse{code,message,data,timestamp}`；业务错误为 **HTTP 200 + body.code=400/403/404**（不要只看 HTTP 状态） |
| 时间 | 库 / ADIF / API 统一 **UTC**；只有前端展示用 `utcToLocal` 或后端 `util/Times` |
| 权限 | 一律走 `service/AccessService`；系统管理员等同 OWNER |
| 发布 | 改版本 → 测试 → CHANGELOG → commit/tag → 推送 GitHub/Gitee，上传 jar / dist / src + APK + 小程序源码包；自 1.80.2 起 Android/Web 更新默认执行；Web 系统更新与 Android 端内更新均显示下载详细进度（阶段/百分比/字节/速度/ETA/当前操作）；详见 §9 |
| 当前测试基线 | 后端 **150** 项、前端 smoke **24** 项、小程序 **9** 项、Android **15** 项单测（1.83.0 时实测） |

**最容易踩的坑（详见 §7）**：

1. `Qso.band` 是 OGNL 关键字，必须保留 `@TableField(insertStrategy=ALWAYS, updateStrategy=ALWAYS)`，属性名不能改。
2. 修改已发布 `V*.sql` 会让所有环境 Flyway checksum 启动失败；只能新建迁移。
3. `QslCardQso` 无单主键 `@TableId`（复合主键），MyBatis-Plus 会警告，**不要调用 `selectById/deleteById`**，用 `Wrappers` 按 cardId/qsoId 操作。
4. `qsl_card` 仍有 `qso_id`（首个 QSO，兼容旧逻辑），多 QSO 的真实关联在 `qsl_card_qso`；两者要同步。
5. 卡面规则：实体卡 `image_code` 必填且来自 `qsl_image`；电子卡 `image_code=NULL` 且 `image_url=eqsl_template.background_url`；**任何新写入都不允许两者全空**。
6. `qsl_image.code` 从 1.78.0 起由系统生成（`IMG`+时间+随机），名称 `name` 用户自定义；编号不可编辑；旧编号保留兼容。
7. LoTW 自动下载后**不能**用旧 `LotwAccount` 对象 `updateById` 整行回写，会覆盖 `last_download`；只更新自动任务字段。
8. 前端 `npm run build` 后必须让用户强刷/清缓存；旧 `index-*.js` 会表现为“部署了但界面没变”。
9. 审计保留 5 天 / 最多 1000 条；自动任务无 JWT 时操作人记 `System`（`actor_type=SYSTEM`、`client_type=SYSTEM`）；第三方 API 令牌 / Wavelog 兼容接口统一 `username=OUT`、`actor_type=EXTERNAL`，真实账号在 `actor_account`；`client_type` 区分 `WEB / ANDROID / MINIPROGRAM / API / WAVELOG / SYSTEM / UNKNOWN`，官方三端必须随请求发送 `X-GBQ-Client` 与 `X-GBQ-Client-Version`。
10. 不要把 GitHub/Gitee/SSH/MySQL 凭据写进本文件或任何会提交的文件。

---

## 1. 仓库结构

```
gbqlog/
├─ backend/                  Spring Boot 3：src/main、src/test、pom.xml、Dockerfile、entrypoint.sh
├─ frontend/                 Vue 3 + Vite：src/、public/、tests/、package.json、vite.config.js、nginx.conf、Dockerfile
├─ wx_miniprogram/           微信小程序游客端：公开日志 / 扫码 / 网关 / 确认 / 卡片签收；config.js 改 apiBase
├─ android/                  Android 管理端：Kotlin + Compose；登录页任意服务器地址；keystore 仓库外
├─ docker/                   compose、环境模板、mysql 初始化、windows 本地栈
├─ deploy/                   release.sh、prebuilt 容器、运行卷迁移脚本
├─ docs/                     架构 / 数据库 / API / 权限 / 迁移 / 运维 / 多端 / 响应式等（索引见 docs/README.md）
├─ AGENTS.md                 本文件（公开 Agent 指南，随仓库提交）
├─ CHANGELOG.md              每版变更；改代码前先读顶部 50~100 行
├─ README.md / README.en.md / LICENSE
└─ .gitignore                已忽略 target、dist、node_modules、*.log、docker/.env、本地库文件等
```

- 文件统一 UTF-8；源码注释与界面文案以中文为主。
- 构建产物与本地运行数据（`backend/target`、`backend/data`、`frontend/dist`、`frontend/node_modules`）不入库，可随时删除重建。
- 不修改历史迁移、不删生产数据、不把临时脚本或凭据提交入仓库。

---

## 2. 技术栈与架构

### 后端

- `backend/pom.xml`：Spring Boot **3.3.5**、Java **21**、MyBatis-Plus **3.5.9**、Flyway Core/MySQL、MySQL Connector、H2（测试/dev）、Apache Commons CSV、jjwt、BouncyCastle/TQSL 签名相关库。
- 分层：`controller → service → mapper (MyBatis-Plus) → MySQL`；DTO 在 `dto/`；实体在 `domain/entity`；工具在 `util/`。
- 安全：`security/JwtAuthFilter`、`JwtService`；`AccessService` 角色 `OWNER / OPERATOR / VIEWER` + admin；`SecurityUtils.requireUser()`；`AsyncJobService` 在后台线程把 `AuthUser` 注入 `SecurityContext`。
- 启动：`GbqlogApplication`；`StartupInitializer` 首次建管理员/初始化数据；Flyway 自动迁移；`application-dev.yml` 用 H2 文件库（`backend/data`），`application-prod.yml` 用 MySQL。
- 定时任务：`LotwAutoUploadJob`（自动上传/下载）；`AsyncJobService`（耗时接口排队，job 审计 + 进度）；`AuditService.trim()`。
- 公开接口：`PublicController`、`PublicQslImageController`、`PublicCardService`、`PublicLogService`；公开链接由后端 `gbqlog.public-base-url` 拼完整地址。
- 兼容接口：`WavelogApiController`、`WavelogV2Controller`、`WavelogAuthService`、`WavelogService`；nginx 显式反代 `/index.php/`、`/wavelog/`、`/api/v2/`；CORS 由 `config/CorsOrigins` 控制（Wavelog 路径允许第三方来源，如 `https://wrapped.ham.moe`）。
- 数据导入导出：`DataMigrationService`（完整 JSON 迁移包）；`AdifService`（ADIF/CSV，已移除 QLog SQLite 导入）；`LegacyDumpService`（老 mysqldump 兼容）。
- ADIF 按字段导出（1.79）：`GET /api/logbooks/{id}/adif/export-fields` 返回字段目录（10 组 67 字段 + 6 预设：`all/lotw/wavelog/awards/contest/minimal`）；`GET /api/logbooks/{id}/adif/export` 增加可选 `preset`、`fields`（逗号分隔 ADIF 标签；未知字段/预设返回 400；都不传 = 全量）。`AdifService.REQUIRED_EXPORT_FIELDS`（`CALL`/`QSO_DATE`/`TIME_ON`）始终写入。**修改 `adifRecord` 输出字段时必须同步 `EXPORT_GROUP_FIELDS` 目录，测试 `AdifExportFieldIntegrationTest` 会校验全量标签都在目录内**。前端 `ImportExportView`（`/import-export`，第三方数据管理 → 导入/导出）按预设/分组勾选；ADIF 导入与 CSV 导出同页。
- 通联实验室（1.79）：`GET /api/stats/lab`（`StatService.labStats`）返回 365 天活动热力图、连续天数、12 项成就、DXCC 首通时间线、10 项奖项、波段×UTC 时段、各波段 DXCC；全部实时聚合现有表，**不新增表/迁移**。
- 性能约定（1.79）：`AppSettingService.get` 有 60 秒进程内缓存，写/删自动失效；QSL 关联 QSO 与首条 QSO 摘要（`QslCard.qso`）用批量 `in`/`selectBatchIds` 查询；统计确认数用单条 `SUM(CASE)`；前端 Element Plus 图标在 `src/icons.js` 按需注册（新增图标必须先补这里），Leaflet 在 `StatsView` 内懒加载，Vite `manualChunks` 拆分依赖。
- 更新（1.80.2）：`UpdateService` / `UpdateApplyService` 检查 GitHub/Gitee Release，下载 jar + dist 写入运行卷 `/app/runtime/app.jar`；`GET /api/admin/update/progress` 返回细粒度进度（`stage/phase/percent/assetName/downloadedBytes/totalBytes/speedBps/etaSeconds/error/logs`），前端系统管理弹窗实时显示；`GET /api/meta/update?force=true` 额外返回 `apkUrl/apkName/apkSize/serverName/distName` 供 Android 端更新（从 Release 的 `gbqlog-android-*.apk` 资产提取）；见 `docs/维护/软件更新.md`。
- 多端（1.80 / 1.83）：`WechatMiniProgramClient`（微信 access_token / 不限量小程序码 / URL Link 接口）、`MiniProgramCodeService`（短码 `mp_link`、解析 scene、缓存 token 与重试、测试生码、`wechatEntryUrl` URL Link 24 小时缓存与配置版本失效）、`MiniProgramSettingsService`（`app_setting` 的 `wxmp.enabled/appId/appSecret/page/envVersion/width/wechatRedirect` 运行时配置，未配置回落环境变量 `GBQLOG_WX_MP_APP_ID/SECRET/PAGE/ENV_VERSION`，AppSecret 不回显且审计不记录）、`MpLink` / `MpLinkMapper`；接口 `POST /api/qso/{id}/miniprogram-code`、`POST /api/qsl/{id}/miniprogram-code`、`GET /api/public/mp/resolve?scene=`、`GET/PUT /api/admin/miniprogram-settings`、`POST /api/admin/miniprogram-settings/test`、`GET /api/public/qso/{token}/wechat-entry?mode=`、`GET /api/public/card/{token}/wechat-entry`；`/api/meta/config` 返回 `miniprogramEnabled`（启用且配置）与 `miniprogramWechatRedirect`；缺省或生成失败均回退网页二维码/网页版；审计 `QSO_MP_CODE_GENERATE` / `QSL_MP_CODE_GENERATE` / `MINIPROGRAM_SETTINGS_SAVE` / `MINIPROGRAM_SETTINGS_TEST`。
- 小程序（`wx_miniprogram/`）：游客专用，无登录、只调 `/api/public/**`；`config.js` 的 `apiBase` 与 `project.config.json` 的 `appid` 由各部署者修改（源码占位 `touristappid`）；`tests/miniprogram.test.mjs` 可在 Node 下运行。
- Android（`android/`）：包名 `xyz.mlxkj.gbqlog.admin`，版本 1.83.0（versionCode 18300），`minSdk 24 / targetSdk 37`，AGP 9.3.2 + Gradle 9.5.0 Wrapper；`data/` 负责动态 `serverUrl`、Token 刷新、Gson 解包、`SettingsStore`（主题模式/主题色/默认功率/自动同步/按波段频率）、`OfflineStore`（草稿、待同步队列、日志簿/台站/最近通联缓存与 `OfflineSync`）、`QuickQsoLogic` 与 `AppUpdate`（检查 `/meta/update`、流式下载、包名/签名校验、FileProvider 安装）；`ApiClient` 所有请求携带 `X-GBQ-Client: android`、`X-GBQ-Client-Version: BuildConfig.VERSION_NAME` 与 `User-Agent: GBQlog-Android/<版本>`；`ui/` 五个底部页签（活动/概览/日志/QSL/我的）：活动页为参考 N1MM/Wavelog 的快速 QSO 录入（自动聚焦呼号、波段/模式/频率/RST、预校验/本地查重、草稿与离线队列），「我的」内含日志簿管理、系统设置（深色模式/6 种主题色/默认功率/自动同步/离线队列）与应用更新（阶段/百分比/字节/速度/ETA/当前操作）；release 签名只从 `GBQLOG_ANDROID_KEYSTORE_PROPERTIES` 或 `android/keystore.properties` / `android/app/keystore.properties` 读取，缺失输出未签名包；详细字段与部署 Agent 提示词在 `android/README.md`、`docs/维护/多端部署与签名.md`。
- 手机端呼号徽标（1.80.3）：小程序公开日志 / 确认 / 签收、Web 手机端 QSO / QSL / 公开日志 / 确认 / 卡片签收，以及 Android 概览 / QSO / QSL，均在呼号右侧统一展示「旗帜 + DXCC 实体 + 下一级地区」；后端公开日志与公开 QSO / 卡片接口提供 `flag / flagIso2 / country / countryZh / countryEn / subdivision / subdivisionEn / state`，无 QSO 独立来卡按收件呼号解析 DXCC；长文本截断，不挤压时间与状态，港澳台同值不重复显示。

### 前端

- Vue 3 `<script setup>`、Pinia（`store/app.js`、`store/auth.js`）、Vue Router（`router/index.js`）、Element Plus、`@element-plus/icons-vue`、i18n `zh/en`、ECharts 封装 `components/ChartBox.vue`；三球 `GlobeView` 懒加载 three.js。无 TypeScript、无 axe 等额外测试依赖。
- 入口：`src/main.js`，布局 `layouts/AppLayout.vue`，页面在 `src/views/`：
  `QsoListView`、`QslView`、`QslEmailView`、`LotwView`、`StatsView`、`LabView`、`DashboardView`、`ResourcesView`、`LogbooksView`、`ImportExportView`、`AdminView`、`MapView`、`GlobeView`、`HomeView`、`PublicLogView`、`PublicQsoView`、`PublicCardView`、`LoginView`、`SetupView`、`ProfileView`、`WavelogView`。
- `src/api/index.js`：axios 实例；**响应拦截器已经解包 `data`**，组件里 `await api.get()` 得到的是业务对象，不是 `{code,data}`；401 自动 refresh 一次；token 存 `localStorage`：`gbq_access_token` / `gbq_refresh_token` / `gbq_user`。
- 小程序码接入（1.80 / 1.82 / 1.83）：`src/utils/miniprogram.js` 读取 `/meta/config` 的 `miniprogramEnabled` 并静默申请小程序码，另提供 `isWechatBrowser()` 与 `fetchWechatMiniProgramEntry()`；`QsoListView` 确认链接弹窗与 `QslView` 签收确认弹窗新增「小程序码 / 网页二维码」切换（启用时默认小程序码，失败回退网页二维码，复制链接保留）；1.82 起打印改用页面根下的独立打印区域 `.qr-print-sheet`（按当前选择输出小程序码或网页二维码，未配置小程序时回退网页二维码），按钮文案随选择显示「打印小程序码 / 打印网页二维码」，QSL 签收弹窗也提供打印；1.83 管理端「系统管理 → 微信小程序」页签可修改运行时配置并测试生码，`PublicQsoView` / `PublicCardView` 在微信内置浏览器自动请求 URL Link 跳转小程序并显示遮罩与「留在网页版」（`?web=1` 阻止再次跳转）。
- 响应式（1.70）：桌面侧栏、平板折叠、手机抽屉 + 底部导航；QSO 手机卡片流；表格/弹窗/抽屉适配 360–1920。新增页面必须测 390 / 1440 宽度无横向溢出。
- 响应式（1.79）：QSO 手机卡片统一高度、筛选面板在 ≤640 默认折叠为「筛选条件」条；QSL 寄卡/收卡在 ≤640 使用卡片流，桌面表自 1.79.2 起改为 QSO 日志同款表格（时间/呼号/波段·模式/RST/台站/DXCC/QTH + 卡片号/状态/卡面缩略图 + 固定右侧圆形图标操作列），1440 宽单屏完整显示、不再隐藏次要列或用「主操作 + 更多」；统计概览/仪表盘/通联实验室卡片统一等高（桌面 4/6/5 列、手机 2 列）。
- 构建：Vite 6；`npm run dev`（5173，代理 `/api`→8080）；`npm run build`；`npm run preview`（8088，代理同 Docker 入口，用于本地/内网验收）。
- 测试：Node 原生 `node:test` 静态断言 `frontend/tests/*.test.mjs`，`npm run test:smoke`。

### 数据库 / 核心表

- `qso`：主日志；唯一约束 `dup_key`（去重）；`band` 字段 OGNL；逻辑删除 `deleted`；`my_grid`、`my_lat/my_lon`（本台操作网格/坐标快照），`grid/lat/lon`（对方）；QSL/LoTW/eQSL 状态字段。
- `logbook`：一本执照呼号一本（`uk_logbook_callsign`）；成员在 `logbook_operator`。
- `callsign → station → logbook`：台站属于呼号；`station.archived`；`station.grid` 与 `qso.my_grid` 用于一致性检查。
- `qsl_card`：`qsl_no`、`direction (OUT/IN)`、`status`、`qso_id`（首条旧关联）、`image_code`、`image_url`、`eqsl_template_id`（V45）、`mail_way`、`qsl_via`、`email_to/email_sent_at`、`note` 等；旧迁移 `V43` 增加关联表。
- `qsl_card_qso(card_id, qso_id)`：一卡多 QSO 关联（仅同对方呼号；`qsl_card.qso_id` 为第一关联）。
- `qsl_image`：卡面图片库：`code` 唯一、`name` 自定义、`image_url`、`note`。新编号系统生成，旧编号保留。**不要直接 SQL 手填新 code**（用服务/接口）。
- `eqsl_template`：电子 QSL 邮件模板；`owner_user_id`、`name`、`background_url`、`config_json`（canvas 版式）。
- `lotw_account`：`last_download`（增量游标，失败不能推进）、`auto_*`；`lotw_cert`；`lotw_run_log`；`lotw_station_mismatch`（处理成功删除）。
- `audit_log`：`username`、`action`、`entity`、`entity_id`、`detail`、`ip`、`ip_location`（V42）、`created_at`；只保留 5 天 / 最多 1000 条；IP 归属地用 GeoIpService（ip-api 主、IPinfo 备，局域网→局域网）。
- `app_setting`：站点设置（如 `homeStats`）、SMTP、地图、公开站配置；`homeStats` 历史 `vucc` 会在读取时映射为 `grids4`。
- `mp_link`（V47）：微信小程序码 10 位短码 → `target_type`（`QSO_CONFIRM`/`QSO_CARD`/`CARD_SIGN`）+ `target_token`，带 `expires_at` 索引；目标令牌仍由 `QsoTokenService` 验签与过期控制。
- 其他：`callsign`、`device`、`card_exchange`、`api_token`、`spot`、参考表（`ref_band/mode/pota/satellite`）、`dxcc_prefix`、`app_user`、`user_setting`。

---

## 3. 常用命令

### 3.1 后端

```powershell
# 需 JDK 21；本机若默认 java 指向旧版本，先设置 JAVA_HOME 再执行
cd backend
mvn -B -q -DskipTests compile                    # 快速编译
mvn -B test                                      # 全量（H2 内存 + 真实 Flyway；约 1 分钟）
mvn -B -q -DskipTests package                    # 生成 target/gbqlog-server.jar
mvn -B -q "-Dtest=QslFaceIntegrationTest" test   # 定向测试（PowerShell 下 -Dtest=... 要加引号）
```

- 本地 dev 启动（H2 文件库，端口 8080）：
  `java -jar target\gbqlog-server.jar --spring.profiles.active=dev`
- 初始管理员 `admin / admin123`：仅当库中没有任何用户时自动创建；忘记密码用 `GBQLOG_ADMIN_RESET_PASSWORD=true` 重启一次再改回。
- 本地 dev 数据在 `backend/data/`；改表结构后如有 Flyway 校验问题需删该目录重建（**仅本地/dev，不删生产**）。
- 打包前如遇 jar 锁：先结束占用该 jar 的 JDK 21 java 进程。
- 全量测试 144 项是当前基线；测试会启动多个 Spring 上下文，约 1 分钟；定向测试足够时不要重复全量。

### 3.2 前端

```powershell
cd frontend
npm install                                      # 首次或 node_modules 被清理后
npm run build
npm run test:smoke
npm run preview -- --host 127.0.0.1              # 8088，代理 /api→8080；测试完记得结束
```

- 浏览器验收可用本机 Edge + puppeteer-core（临时脚本放仓库外，不入库）；Edge 默认安装路径一般为 `C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe`。
- 验收前先 `npm run build`；vite preview 会读新 dist。
- 已登录浏览器 localStorage 可注入 `gbq_access_token`；页面路由：`/stats`、`/qso`、`/qsl`、`/lotw`、`/qsl-email`、`/admin`。
- 浏览器强刷/清 cache 才能看到新 `index-*.js`；不要误判“后端没生效”。

### 3.3 Docker / 生产

```bash
cd /opt/gbqlog/docker   # 生产服务器（部署机）
docker compose ps
docker compose logs -f backend
docker compose up -d --build
# 注意：不要 docker compose down -v（会删数据库/前端/运行 jar 的命名卷）
```

- 生产三容器：`gbqlog-mysql` / `gbqlog-backend` / `gbqlog-web`；入口 **8088**（前置 443 反代公网）；后端只 expose 8080、MySQL 只 expose 3306。
- 运行 jar 走 `/app/runtime/app.jar`（命名卷 `gbqlog-app-runtime`）；前端走 `gbqlog-web-data` 卷；`docker cp ...:/app/app.jar` 是历史手动部署方式（仅在没有 runtime 种子/临时验证时用；优先系统内置更新或运行卷）。
- 升级后检查 `GET /api/meta/config` 的 `data.version`；CDN/浏览器缓存是常见“版本没变”的假象。
- 公网部署由管理员通过系统内置更新完成；部署机连接状态、账号凭据等只写在仓库外的本地运维文档中，不要假设任何主机恒在线。

### 3.4 多端客户端（1.80 起）

```powershell
# 微信小程序：纯 Node 逻辑测试（无需微信开发者工具）
cd wx_miniprogram
node --test tests/miniprogram.test.mjs

# Android：JDK 17+（本机 JDK 21）与 Android SDK 37；Windows 用 gradlew.bat
cd android
./gradlew testDebugUnitTest
./gradlew assembleDebug
./gradlew assembleRelease   # 签名由仓库外 keystore.properties / GBQLOG_ANDROID_KEYSTORE_PROPERTIES 提供
```

- Android 签名、小程序 AppID/AppSecret 与环境变量字段见 `android/README.md`、`docs/维护/多端部署与签名.md`；源码不带真实凭据。
- Windows 仓库路径含中文/括号时，Gradle 单测可能因 argfile 路径编码报 `ClassNotFoundException`；可把项目放纯 ASCII 路径或用 `--init-script` 把 `layout.buildDirectory` 指到 ASCII 目录再测（APK 构建不受影响）。
- 小程序 `config.js` 默认地址只是占位默认值，部署者必须改成自己的 HTTPS 站点；不要向页面加登录/后台管理入口。

---

## 4. 领域模型与关键业务约定

### 4.1 QSO

- 创建/编辑走 `QsoService` + `QsoController`；DTO `QsoDtos.QsoRequest/QsoView/QsoFilter`。
- 一条 QSO 的 `stationId` 决定 `stationCallsign/operatorCallsign/myGrid/myLat/myLon`；换台站会跟随更新，设备保持不变。
- **编辑历史 QSO**：当前台站/设备已折叠时仍显示名称、不可改选、可保留保存；新增时不能选折叠的。后端 `QsoService.validateDevice(..., currentDeviceId)` 对“保留原折叠设备”放行。
- 折叠提示文案：`该台站已被折叠，请前往台站与资源页面解除折叠再试` / 设备同理；点击只读框才提示。
- 一 QSO 的 `qslSent/qslRcvd/lotw*/eqsl*` 与卡片状态、签收独立：`confirmed_at/confirm_*` 是通联确认；`qsl_card.signed_at` 是纸质卡签收；互不混写（除 LoTW/外来确认语义）。
- **QSO 列表**过滤已有 `hideCardSent=true`（`qsl_sent != Y`），供关联 QSO 复选框使用；参数来自 `QsoFilter`。QSL 新建/编辑弹窗“仅显示未发送卡片的通联记录”默认勾选。
- QSO 详情（`QsoView`）已暴露/可编辑的扩展字段：`submode/freqRxMhz/rxPower/state/cnty/wwffRef/contestId/srx/stx/email/qslVia/qslSentVia/qslRcvdVia/lotwRcvd/eqslRcvd` 等；系统只读：`myGrid/myLat/myLon/confirmSource/confirmedAt/confirmNote/signedAt/qslSentDate/qslRcvdDate/cardNeed/lotwSentAt/pfx/distanceKm`。改字段要同步 `blankForm/openEdit/save payload/toViews` 四处。
- 距离：`util/GeoMath` Haversine（R=6371.0088）；优先 `my_grid`/`grid`，缺时回退 lat/lon；`QsoView.distanceKm`；统计 `StatService.putDistanceStats` 给出 `totalKm/equatorMultiple/moonMultiple/avgKm/maxKm/minKm/maxCallsign/minCallsign/lightSeconds/qsoCount`，统计页可选显示。赤道常数 40075.017 km、地月 384400 km、光速 299792.458 km/s。
- 统计页/首页不再展示 VUCC：改为「网格统计」`grids4`/`grids6`（全部波段 4/6 位网格）；`vucc` 字段仍可能保留在 API/后台兼容，但 UI 不再出现。`homeStats` 旧 `vucc` 自动映射 `grids4`。
- QTH 列（1.76.3）：`网格 · 距离`，不显示经纬度；两项全空只显示 `—`；列宽 160；移动端同。选择器 label 优先自定义名称。
- 列表行 `qso.grid`/`lat`/`lon` 与 `qso.my_grid` 不同：`my_grid` 是本台操作网格，`grid` 是对方；台站一致性检查比较 `my_grid` 与 `station.grid`。
- `QsoService` CSV 导出固定 **43 列**（`QSO_CSV_HEADER`），ADIF 标签含 LAT/LON/MY_LAT/MY_LON/MY_GRIDSQUARE fallback；改动要更新 `SubdivisionIntegrationTest`。
- 业务时间：前端 `utcToLocal`；后端 `Times.now()/today()`；不要混本地时间。`qso_time_utc` 无时区后缀按 UTC。

### 4.2 台站 / 呼号 / 权限

- `AccessService.role/requireRead/requireWrite/canManage/requireLotwManager` 是唯一权限入口；不要在 Controller 另写角色判断。
- LoTW 管理入口用 `accessService.requireLotwManager(user)`。
- 台站一致性：`GET /api/lotw/station-grid-consistency`（管理员）、`/export`、`/fix`；`my_grid` 与 `station.grid` 前缀一致（`OL78VR` vs `OL78VR`、`PN47` vs `PN47LR` 视为一致），否则列为不一致；`gridCheck = MATCH / MISMATCH / NO_MY_GRID / NO_STATION_GRID`；修正写审计 `LOTW_STATION_FIX`。
- 台站不符确认（LoTW）：`GET /api/lotw/mismatches` 返回 `myGrid,currentStationId,currentStationName,currentStationCall,recommendedStationId,candidates,gridCheck` 等；`POST /api/lotw/mismatches/fix` 新格式 `{items:[{id,stationId,basis,gridMismatchAck}]}`，旧 `{ids,stationId}` 必须 `confirmLegacy=true`；网格不一致必须 `gridMismatchAck=true`，后端 400；每 QSO 一条审计 `LOTW_STATION_FIX`（旧/新台站 id、呼号、名称、my_grid、stationGrid、gridCheck、依据、时间）。
- 推荐规则：按 `my_grid` 与 `station.grid` 前缀/包含匹配；**唯一推荐**才给 `recommendedStationId`；多候选/无匹配不默认；前端不得拿列表第一个或上次选择兜底。旧批量 UI 已移除，只保留带确认的“把所选 N 条全部设为某台站”。
- 呼号/台站/日志簿：`callsign → station`；建台站自动复用/新建该呼号 logbook；一个呼号一本日志簿；不要按台站拆簿。
- 台站/设备归档：`archived` 布尔；归档台站不能新建 QSO；保留历史编辑。

### 4.3 QSL 卡片（1.75~1.79 重点，易回归）

**一卡多 QSO**（V43）：`qsl_card_qso(card_id,qso_id)`；`QslService.resolveQsoIds/linkCardQso/qsoIdsOf/enrichQsoLinks`。创建/编辑可多选同呼号 QSO；只允许同一对方呼号；`qsl_card.qso_id` 保留首条；寄卡签收/收到/公开签收同步所有关联 QSO 的 `qsl_sent/qsl_rcvd`。`QslCard.qsoIds/qsoCount` 为 transient。

**卡面合法规则**（1.77）：
- 实体卡（`cardType=PHYSICAL`）：`imageCode` 必填，来自 `qsl_image.code`；`image_url` 由图片库解析；写入前 `QslImageService.validateUrlForWrite` 校验（本站 `/api/public/qsl-image/<32hex>.(png|jpg|jpeg|webp|gif|img)` 必须文件存在；或 https 图片可达且 content-type=image/*，拒绝 javascript:/data:/http）。
- 电子卡（`cardType=ELECTRONIC`）：`imageCode=NULL`，`imageUrl=eqsl_template.background_url`（模板需背景图，否则 400“请先到「电子 QSL → 图片模板」上传背景照片”），记录 `eqsl_template_id`。编辑已有电子卡可保留快照 URL；模板允许为空时保存但发送/建卡会拒绝。
- 新建/编辑默认 `cardType` 可在请求省略时推断：`imageCode` 非空→实体；`eqslTemplateId/imageUrl/qslVia=E/note 含“电子 QSL”`→电子；否则实体。**前端必须显式传 cardType**。
- `QslService.enrichFaces` 在列表/创建/操作/巡检返回 `faceKind (PHYSICAL/ELECTRONIC)`、`faceState (OK/MISSING/INVALID)`、`faceIssue`；`imageName` 为卡面库名称。`QslImageService.faceIssue(url)` 检查本地文件/https 图片（5 分钟缓存）。
- 实体卡无图 → 400 `实体卡必须选择卡片图片库中的卡面`；`qsl_images` 写入也校验 URL；`/api/qsl-images` 现在是系统自动编号（1.78）。
- 电子卡发送 `QslEmailService.send`：发送前锁定模板（`resolveSendTemplate`：显式 templateId 或当前用户最近有背景图模板），校验背景，**先校验再发信**；成功后 `image_code=NULL`、`image_url=template.background_url`、`eqsl_template_id=template.id`；邮件用 `MailService.sendHtmlWithAttachment` 把 canvas 渲染图作为**图片附件**发送（`QSL_<qslNo>_<对方呼号>.png`，记录只存背景 URL，不存渲染图），响应含 `attachment`。**邮件正文不再内嵌卡片图/不用 `cid:qslcard`**。模板无背景图 → 400，不会发空卡。`eqsl` 邮件默认模板为中英双语附件说明版式，占位符 `{{qslFileName}}`；`MailTemplateService.value` 检测到旧保存正文含 `cid:qslcard` 自动回退新版默认模板。
- 前端 QSL `QslView`：1.79.2 起寄卡/收卡桌面表为 `.qsl-desktop-table`（QSO 日志同款：时间、呼号、波段/模式、RST、台站、DXCC、QTH + 卡片号/状态/卡面，固定右侧 `.row-actions` 圆形图标按钮；寄卡为主操作/编辑/签收确认链接/删除，收卡为编辑/标记收到或撤销收到/删除，双击行打开编辑）。卡面列：OK→缩略图（点击预览，title 优先 `imageName || imageCode`）；无 code 有有效 URL→缩略图；MISSING/INVALID→短标签+tooltip。卡面选择器 label 优先 `name`，再 code；失效项禁用。
- `QslView` 新建/编辑（含收卡 dialog）有「卡片来源」实体/电子；实体必选卡面；电子选模板；图片库管理新增/编辑只填名称（必填）+图片，编号系统生成只读；`QslView` 收卡弹窗也要求卡面，不再允许无卡面入库。
- 旧数据迁移：
  - `V45__qsl_face_unify.sql`：加 `qsl_card.eqsl_template_id`；空串归一 NULL；`note LIKE '%电子 QSL%'` 且空卡面用最新模板背景回填；已有模板图回填模板 id。实体卡空卡面不猜，留巡检。
  - `V46__qsl_image_auto_code.sql`：旧 `qsl_image.code`/`qsl_card.image_code` 保持原样；名称为空用 code 回填。
  - 旧外链 `https://ham.mlxkj.xyz/pic/*.png`：`QslImageService.migrateLegacyExternalImages()`（启动时自动 + `POST /api/admin/qsl-face/migrate-legacy` 手动）先找 `uploads/pic|uploads|uploads/qsl` 原名文件，再尝试 GET；只接受 image/*；成功写本地 `/api/public/qsl-image/<uuid>.<ext>` 并更新 `qsl_image` 与 `qsl_card`；失败保留并由巡检标 INVALID（如 241101）。重传用 `POST /api/qsl/{id}/face/upload`：实体卡有 code 时更新/补齐该 `qsl_image`（同 code 全部卡片跟随），无 code 则 `createAuto` 新系统编号；电子卡则写上传 URL。
  - 卡面巡检：`GET /api/qsl/face-issues`（可读日志簿范围）、`POST /api/qsl/{id}/face`（`{cardType,imageCode|eqslTemplateId|imageUrl}`）、`POST /api/qsl/{id}/face/upload`（multipart `file`）、`POST /api/admin/qsl-face/migrate-legacy`（管理员）。QslView 管理员 tab「卡面巡检」可按 MISSING/INVALID 过滤、逐条选图库/模板修复、实体卡“重新上传”、手动迁移遗留外链；写 `QSL_FACE_REPAIR` / `QSL_FACE_MIGRATE` 审计。
- 图片库 `/api/qsl-images`：`create` 忽略 code 自行生成 `IMGyyMMddHHmmssRR`，name 必填；`update` 忽略 code（只改 name/imageUrl/note）；`createWithCode` 仅迁移/补图保留旧 code 用；`createAuto` 用于补图新编号。`saveUpload` 保存 `uploads/qsl/<uuid>.<ext>` 返回 `/api/public/qsl-image/...`。
- 电子 QSL 模板 `/api/qsl-email/templates`：非空 backgroundUrl 保存时也会校验 URL；`/api/qsl-email/upload` 返回本地 URL；`/api/qsl-email/send` body `{qsoId,to,templateId,lang,imageBase64}`（`imageBase64` 支持 `data:image/png|jpeg|webp;base64,...` 或纯 base64，默认 png）。
- 收卡管理：QSO 收卡与无 QSO 来卡服务端合并分页；`receivedPage` 用 `QsoService.toViews` 批量补充 RST、台站、DXCC（countryZh/En/flagIso2/subdivision）、QTH(grid/state)、pfx 等字段；无 QSO 来卡字段为 `contactCallsign/note/imageCode/imageUrl/eqslTemplateId`，其余显示占位。
- 寄卡列表 QSO 摘要：`QslCard.qso`（transient `QsoView`）在 `QslService.page()` 的 `enrichQsoSummary` 中按首条关联 QSO 批量带出；用于寄卡表显示 RST、台站、DXCC、QTH、波段/模式、时间和卡面缩略图。

### 4.4 LoTW

- 下载只回写已匹配 QSO 的确认字段（`lotw_rcvd/confirm_source/confirmed_at` 等），**不自动改 station_id**；`matchQso` 先按呼号/波段/时间/台站呼号等匹配，找不到的写入 `lotw_station_mismatch`（`saveMismatch`）。
- `LotwAccount.lastDownload` 是增量游标：`since = lastDownload.toLocalDate()-1`；无历史默认最近 30 天；手工 `sinceDays` 只影响当次，不改游标；失败**不能**推进游标。`LotwAutoUploadJob` 只能用 lambdaUpdate 更新 `lastAutoUploadAt/Status` 与 `lastAutoDownloadAt/Status`，绝不能用旧 `acc` 整行 `updateById`（1.74 根因）。
- 定时任务构造 `AuthUser` 但无 SecurityContext → 审计 `System / local 本机`；手工后台任务 `AsyncJobService` 注入用户；`QSO_IMPORT` 若经过 API Token 无 JWT 也可能记 System。
- `GET /api/lotw/mismatches`、`/mismatches/fix`、`/station-grid-consistency*` 见 §4.2；`LotwService.fixMismatches` 更新 QSO stationId/stationCallsign/operatorCallsign/myGrid/myLat/myLon + LoTW 确认字段；每条写审计。若 `my_grid` 非空但与所选 station.grid 不前缀匹配，必须 `gridMismatchAck=true`，审计写 `gridCheck=MISMATCH`。
- 旧 `LotwStationMismatch` 表只有 `grid`（报告 GRIDSQUARE），myGrid 从 QSO 动态取。
- `LOTW_STATION_FIX` 审计 entity 现在为 `qso`（entityId=qso id）；旧处理可能 entity=`lotw`。`LOTW_STATION_FIX` 也用于一致性检查修复（`来源=CONSISTENCY_CHECK`）。

### 4.5 审计

- 字段（V48）：`actor_type`（`USER` 登录用户 / `EXTERNAL` 第三方接口 / `SYSTEM` 后台任务 / `PUBLIC` 公开页游客）、`actor_account`（第三方操作人显示 `OUT` 时保留真实账号）、`client_type`（`WEB / ANDROID / MINIPROGRAM / API / WAVELOG / SYSTEM / UNKNOWN`）、`client_version`。
- 操作人：普通会话为 `username`；API Token 与 Wavelog 兼容接口为 `username=OUT`、`actor_type=EXTERNAL`、`actor_account=<真实账号>`；公开确认/签收为 `username=PUBLIC`、`actor_type=PUBLIC`；定时任务/看门狗无请求时为 `System`、`actor_type=SYSTEM`。
- 使用端识别 (`security/AuditRequestContext`)：优先 `X-GBQ-Client`（Web=`web`、Android=`android`、小程序=`miniprogram`）与 `X-GBQ-Client-Version`；缺失时按 User-Agent（`GBQlog-Android/`、`miniProgram`、`Mozilla/`）与路径（`/index.php/api/**`、`/wavelog/api/**`、`/api/v2/**` → `WAVELOG`；`/api/public/**` → 公开页）回退；`AsyncJobService` 把触发客户端存入 Job 并通过 `AuditRequestContext` 的线程上下文传入后台线程与任务审计。
- 无请求 IP → `ip=local`、`ip_location=本机`；请求 IP 存在时保留 IP + GeoIP；`title` 悬停完整 IP，CSS `.ip-cell` 省略。
- 查询/导出：`GET /api/admin/audit?action=&clientType=&actorType=&page=&size=`；`GET /api/admin/audit/export?format=txt|json&limit=N&days=N&clientType=&actorType=`；TXT 末尾追加 `client_type[ 版本]`、`actor_type`、`actor_account`；保留 5 天/1000 条。
- `AsyncJobService` 设 SecurityContext 还原；手工后台任务显示用户与实际触发端，看门狗/定时无 JWT 显示 System。
- 不记录敏感数据；detail 长度上限 900（`log` 截断）。

### 4.6 其他重要历史

- 1.71.1：完整数据迁移包（`/api/admin/migration/export|import`），单事务、跳过生成列、失败回滚；配置迁移旧接口已移除。生产验证过 52.8MB / 29 表。
- 1.72：Wavelog CORS（`/index.php/api/**`、`/wavelog/api/**` 允许第三方来源，不带 Cookie；普通 `/api/**` 仍严格）；审计 IP GeoIP（ip-api 主、IPinfo 备）。
- 1.71：移除 QLog SQLite 导入；只保留 ADIF/CSV；审计保留策略；SMTP/模板分离；运行状态纯文本；地图台站聚合；登录失败限流。
- 1.70：全平台响应式；此后的页面/弹窗都要求 390/1440 检查。
- 数据迁移/结构：V1 建表、V2 参考数据、V41 eQSL、V42 audit IP、V43 一卡多 QSO、V44 audit System 回填、V45 QSL 卡面统一、V46 图片编号、V47 微信小程序短码 `mp_link`、V48 审计操作人类型/真实账号/使用端。**下一个新迁移是 V49**。
- V45/V46 在 1.78.0 应用；V47 在 1.80.0 应用（`mp_link`，MySQL 8 与 H2 均验证）；V48 在 1.82.0 应用（`audit_log` 新增 `actor_type / actor_account / client_type / client_version`，历史 `System` 回填为 `SYSTEM`，其余回填 `USER`、使用端 `UNKNOWN`）。
- 1.80.0：新增 `wx_miniprogram/` 游客端与 `android/` 管理端；后端新增小程序码生成/短码解析；Web 端 QSO 确认与 QSL 签收弹窗支持切换小程序码（未配置时回退网页二维码）。
- 1.80.1：手机端 Web 通联日志卡片在呼号旁展示国旗与 DXCC 实体名，过长名称截断且不挤压时间；Android 版本同步至 1.80.1（versionCode 18001）。
- 1.80.2：Web 系统更新弹窗实时显示阶段、百分比、已下载/总字节、速度、剩余时间、步骤条与日志；Android「我的 → 应用更新」通过当前服务器 `/api/meta/update?force=true` 获取 Git Release APK，流式下载并显示详细进度，校验大小/包名/签名后经 FileProvider 安装（不绑定作者服务器）；微信小程序与 Android 版本同步至 1.80.2（versionCode 18002）。
- 1.80.3：手机端所有呼号右侧统一展示旗帜、DXCC 与下一级地区（中国省份 / 日本呼号区 / 其他回落 ADIF STATE）；公开日志与公开确认/签收接口补齐地区与旗帜字段，独立来卡按收件呼号解析 DXCC；Web 公开日志新增手机卡片流；微信小程序与 Android 版本同步至 1.80.3（versionCode 18003）。
- 1.81.0：Android 新增「活动/快速 QSO」页与离线草稿/待同步队列/自动与手动同步，底部导航改为活动/概览/日志/QSL/我的，日志簿迁入「我的」并新增主题模式/主题色/默认功率/自动同步等系统设置，QSL 寄卡/收卡详情与呼号 DXCC 徽标补齐；后端新增需登录的 `GET /api/logbooks/{id}/qso/precheck` 预校验接口，收敛公开元数据白名单（`/api/meta/update` 需登录）、安装状态隐藏管理员名、初始化后 `setup/checks` 仅管理员、邮箱验证码限流、H2 控制台按配置放行；全端品牌图标替换为蓝色电台塔图标；微信小程序与 Android 版本同步至 1.81.0（versionCode 18100）。
- 1.82.0：操作审计升级（V48）：第三方 API 令牌 / Wavelog 接口操作人统一显示 `OUT`（`actor_type=EXTERNAL`）并在 `actor_account` 保留真实账号；新增 `client_type / client_version` 区分 Web、Android、微信小程序、第三方 API、Wavelog、后台任务与未识别，管理端审计列表新增使用端标签与筛选，导出同步；Web/Android/小程序请求统一携带 `X-GBQ-Client` 与 `X-GBQ-Client-Version`，异步任务沿用触发端；公开确认/签收记为 `PUBLIC`。二维码打印改为页面根下独立打印区域，QSO 确认弹窗与 QSL 签收弹窗在配置小程序后可直接打印小程序码（默认按当前选择，失败/未配置回退网页二维码），按钮文案随选择切换。

---

## 5. 编码约定（新功能照此做）

### 后端

1. 先找现有 Controller/Service/Mapper/DTO 风格，不另造框架；DTO record 加字段要考虑 JSON 缺省兼容（新字段缺省 null 不破坏旧客户端）。
2. Controller 薄：参数校验 + `SecurityUtils.requireUser()` + 调用 Service；权限判断放 Service/AccessService。业务异常抛 `BizException(400/403/404, "中文可读消息")`，由 `GlobalExceptionHandler` 统一返回 `ApiResponse`（HTTP 200）。
3. 写操作加 `@Transactional`；涉及多表/审计时用同一事务（审计写入放在业务之后）。
4. 实体：`@TableId(type=IdType.AUTO)`；审计时间 `@TableField(fill=INSERT/INSERT_UPDATE)`；逻辑删除依赖全局 `deleted`；transient 展示字段用 `@TableField(exist=false)`。
5. SQL：只新增迁移文件，不修改旧的；MySQL 8 与 H2（MySQL 模式）都要可执行；迁移后跑 `mvn test` 验证 Flyway。H2 不支持 MySQL 特有语法时要写跨库 SQL（V45/V46 已通过）。
6. 时间用 `Times.now()`/`Times.today()`；不要使用 `LocalDateTime.now()` 写业务时间（除少数启动时间）。
7. 审计：业务操作后 `auditService.log(action, entity, entityId, detail)`；改变台站/卡面等关键字段在 detail 写旧值/新值/依据。
8. URL/图片：写库前 `QslImageService.validateUrlForWrite`；卡面/模板/图片库不可绕过；列表显示前用 `faceIssue` 校验并缓存。
9. 不要改 LoTW 下载的匹配/回写语义；不要在 LoTW 下载时自动改 station_id。
10. 引入新版本字段时更新：`DomainDtos` / `QsoDtos` / `QslCard` / `QslService` / `QslEmailService` / 前端表单 / tests；搜索所有构造记录位置。

### 前端

1. `api.get()` 返回值已解包；错误统一 catch `e.message`（已通知的避免重复弹 `_notified`）。
2. 新弹窗/表单项要注意小屏；`ElMessage` 文案中文、可读、明确下一步（如“请到电子 QSL → 图片模板上传”）。
3. 涉及编号/名称：显示优先用户自定义名称（`name`），编号小字辅助；不要将系统编号作为主要编辑字段。
4. 修改字段要同步 `blankForm/openEdit/save`、列表/移动卡片/详情、后端 `QsoView` 和 `toViews`。
5. 添加静态测试 `frontend/tests/admin-tabs-static.test.mjs` 或新 `.test.mjs`；`npm run test:smoke`。
6. 不修改 `frontend/dist`（构建产物，gitignore）；不提交 `node_modules`。
7. 新页面/弹窗截图验收用仓库外的临时 puppeteer 脚本；测试临时数据要清理。

### 多端（小程序 / Android）

1. 小程序只面向游客：不要加登录、管理页或后台写接口；仅使用 `/api/public/**`；新增公开字段先确认不泄露邮箱/地址/精确坐标。
2. 小程序码链路：`MiniProgramCodeService.generate/resolve` 短码存 `mp_link`（10 位），scene 参数传给 `/api/public/mp/resolve`；修改目标类型或页面对应关系时同步 `WechatMiniProgramClient`、`wx_miniprogram/utils/link.js`、`wx_miniprogram/pages/gateway` 与前端弹窗。
3. 未配置微信 AppID/AppSecret 必须走可读业务错误（400）并让 Web 端回退网页二维码，不要抛 500 或让前端空白。
4. Android 通用性：不得硬编码服务器地址或作者域名；所有请求走 `ApiClient` 动态 `serverUrl`；`UrlUtils.normalizeServerUrl` 保持 http/https、IP、端口、子路径与 `/api` 去除规则。
5. Android QSO 编辑必须合并 `Qso.toRequestMap()`，避免未展示字段（LoTW/eQSL/坐标/确认来源等）被清空；QSO 时间本地选择后经 `TimeUtils.pickerToUtc` 转 UTC。
6. 签名材料只在仓库外：`android/keystore.properties`、`android/app/keystore.properties`、`*.jks/keystore` 均已 gitignore；环境变量 `GBQLOG_ANDROID_KEYSTORE_PROPERTIES` 优先。缺失密钥时 release 只能产出未签名包。
7. 小程序 `config.js` 与 `project.config.json` 只放占位/可改配置；真实 AppID/AppSecret 由部署环境变量注入，不写进仓库。
8. 更新体验（1.80.2）：凡下载/安装更新的界面必须展示详细进度——阶段或当前操作、百分比、已下载/总字节、速度、剩余时间（ETA）；Web 系统更新走后端 `/api/admin/update/progress` 轮询，Android 端内更新走当前服务器 `/api/meta/update?force=true` + 流式下载。不得硬编码作者 Git 地址，其他部署者通过自己的服务器与 Release 提供更新。

### 变更检查清单

- [ ] 读 `CHANGELOG.md` 顶部 + 相关 `docs/` 与本指南章节
- [ ] 数据库需要迁移吗？新 `V48__*.sql`；不改老文件
- [ ] 权限是否只走 AccessService；管理员判定是否符合“管理员入口”
- [ ] 时间/URL/审计/错误码是否符合约定
- [ ] 前后端契约字段同步；老 body 兼容（如 LoTW 旧批量）
- [ ] 如涉及多端：小程序仅公开接口；Android 动态服务器地址与编辑保留字段；微信/签名配置仍为仓库外注入
- [ ] 定向测试 → 全量 `mvn test`；`npm run build` + `npm run test:smoke`；小程序 `node --test`；Android `testDebugUnitTest` + `assembleDebug/Release`
- [ ] 390 / 1440 UI 无横向溢出、无 console error；验证 `data.version`
- [ ] CHANGELOG + 版本号（`backend/pom.xml`、`frontend/package.json`、`frontend/package-lock.json`、`docker/.env.example`、`docker-compose.yml`、`android/app/build.gradle.kts`）
- [ ] 清理临时数据/任务/本地 java/preview；提交/标记/发布

---

## 6. 测试与验收

| 层 | 命令 | 覆盖/注意 |
| --- | --- | --- |
| 后端全量 | `mvn -B test` | H2 内存 + 真实 Flyway；当前 **150** 通过；多个 Spring 上下文启动 |
| 定向 | `mvn -B -q "-Dtest=QslFaceIntegrationTest,LotwMismatchFixTest" test` | PowerShell 必须引号 |
| 前端静态 | `npm run test:smoke` | `tests/*.test.mjs` 静态断言，当前 **24** 通过 |
| 小程序 | `node --test wx_miniprogram/tests/miniprogram.test.mjs` | 纯 Node 静态逻辑测试，当前 **8** 通过 |
| Android 单测 | `cd android && ./gradlew testDebugUnitTest` | `UrlUtilsTest` / `TimeAndModelsTest` / `UpdateTest` / `QuickQsoLogicTest`，当前 **15** 通过；Windows 中文路径注意事项见 §3.4 |
| 构建 | `mvn -B -q -DskipTests package`；`npm run build`；`./gradlew assembleDebug/Release` | 产物：jar / dist / APK |
| 浏览器 | puppeteer-core + Edge（临时脚本放仓库外） | 需先本地启动 preview；390/1440 宽度；验证版本、无 console error |

关键测试类：
- `QslFaceIntegrationTest`：实体卡无图 400、模板无背景图 400、电子卡自动带模板背景、发送电子卡 DB 校验、巡检 MISSING/INVALID、逐条补图、旧外链本地迁移、`hideCardSent` 过滤、系统编号/名称自定义（1.78 扩展）。
- `LotwMismatchFixTest`：逐条不同台站、网格警告/ack、旧批量 confirmLegacy、callsign 不符、无 my_grid、一致性检查 `OL78VO→象湖`。
- `QsoStationSelectionTest`：换台站字段跟随、折叠台站/设备保留编辑。
- `PublicCardSignTest` / `PublicLogApiTest`：公开卡片签收、脱敏；创建卡片现在需卡面（测试已造本地 qsl_image + upload 文件）。
- `GeoMathTest`：Haversine、网格匹配/边界。
- `SubdivisionIntegrationTest`：CSV 43 列、ADIF 等。
- `DashboardOverviewTest`：系统资源断言偶尔在机器资源指标异常时抖动；非本次改动失败时先单独重跑。
- `MiniProgramCodeApiTest`（1.80）：未配置拒绝、QSO 确认码、QSO 卡片签收码、独立 QSL 卡签收码、短码解析、无效/过期短码。\n- `MiniProgramSettingsApiTest`（1.83）：默认配置视图不泄露 AppSecret、格式校验、保存与审计不含密钥、公开 meta 开关、QSO/独立卡片 URL Link 生成缓存与无效令牌、停用拒绝、测试生码、清除数据库密钥回落环境变量。

测试数据约定：
- 临时呼号使用唯一值（历史用过 `BG2TST/BG2ARC/BG2UID/BG2MIS/BG2FACE`），结束后 SQL 删 `qso/logbook/logbook_operator/station/device/callsign/qsl_card/qsl_card_qso/lotw_station_mismatch` 等；不要删真实数据。
- 本机 `MailService` 在 `QslFaceIntegrationTest` 用 `@MockBean`，避免实际 SMTP；公开/集成测试上传目录用 `gbqlog.upload-dir=target/test-uploads-*`。
- 生产验收需使用管理员账号，测试完清理并确认 `lotw_station_mismatch=0` / 临时呼号不存在（管理员账号与主机信息只在仓库外本地文档中）。
- 生产库为 MySQL 8，SQL 输出中文可能乱码（终端 charset），断言用 ASCII 字段或用 API JSON。

---

## 7. 已知问题/坑（历史教训）

- **Flyway checksum**：`V*.sql` 已发布不可改；H2 dev 改表后删 `backend/data`（或迁移库）重建；迁移失败会导致启动失败。
- **`band` OGNL**：`Qso.band` 的 `@TableField(insertStrategy=ALWAYS, updateStrategy=ALWAYS)` 与字段名必须保留；不要用 `LambdaUpdate` 以外方式随意删改。
- **MyBatis-Plus composite**：`QslCardQso` 无 `@TableId` → 启动 warning、无 `xxById`；用 `Wrappers` 查询/删除；不要调用 `selectById`。
- **LoTW last_download**：1.74 前定时任务旧 `acc.updateById` 覆盖成 2026-12-06，导致每天重扫；重写自动任务时只能 set 自动字段。
- **空卡面**：1.77 前任何入口可留空（3 张电子卡 + 2 张实体卡）；实体卡不猜图，巡检补；电子卡模板无 bg 不得发送。
- **241101 外链失效**：旧 URL 返回首页 HTML；迁移或巡检必须检测 content-type/本地文件，不能只看 HTTP 200；原图缺失保留 INVALID，管理员重传（同 code 会更新全库引用）。
- **卡面 URL 白名单**：只允许本站 `/api/public/qsl-image/<uuid>.<ext>` 或 https 图片；禁止 `javascript:`/`data:`/`http:`；外链校验 5 分钟缓存。
- **`QslService.action` 的 image 参数**：不要再用旧 `if imageCode != null else imageUrl` 逻辑；应走 `applyFace`。旧客户端不带卡面字段的状态流转必须保留原卡面，不被清空。
- **LoTW mismatch 旧批量**：不可默默套单台站；新 `items` 必须逐条；`confirmLegacy=true` 才兼容旧 body；`gridMismatchAck=true` 才允许网格不一致；不改变 LoTW 下载只回写确认的语义。
- **网格口径**：`my_grid` 前缀匹配 `station.grid`；`OL78VO` 与 `OL78WO` 不匹配；`PN47`/`PN47LR` 匹配。VUCC UI 已移除，不要恢复。
- **导出**：CSV 必须 43 列且每行 43；ADIF 标签长度必须等于字节长度（UTF-8）；坐标 ADIF 格式 `N 29 12.500`。
- **QTH 显示**：1.76.3 后仅 `网格 · 距离`，不含经纬度；空值为 `—`；列宽 160；不要把经纬度加回去。
- **日志/审计**：自动任务 `System / actor_type=SYSTEM / client_type=SYSTEM`；第三方 API/Wavelog 操作人 `OUT / actor_type=EXTERNAL`，真实账号写 `actor_account`；不要恢复空白操作人；IP 列表 `title` 悬停完整；审计查询/导出支持 `clientType`、`actorType` 参数。
- **前端缓存**：构建成功不等于用户看到新 UI；强刷新/确认 `index-*.js` hash，检查 `/api/meta/config` version。
- **发布配额**：Gitee 免费额度小；发布前删除旧 release 再上传，上传失败重试（连接 reset）；发布凭据只在仓库外保存，不要写进仓库。
- **外链/主机不稳**：部署机可能离线；公网可访问但管理员凭据不在此文件；不要伪造“已部署”，先探测网络 / `/api/meta/config`。
- **QLog 导入已移除**（1.71）：不要恢复；导入只接受 ADIF/CSV。
- **数据迁移**：`V44` 审计 System 回填、`V45` 卡面、`V46` 图片名称、`V47` 小程序短码、`V48` 审计操作人/使用端已发布/已落地；新增迁移从 V49 起。
- **小程序码与运行时配置**：`mp_link` 短码仅做 scene 映射，不替代公开令牌验签；`app_setting` 的 `wxmp.*` 覆盖环境变量，`/api/admin/miniprogram-settings` 仅 `SYSTEM_ADMIN` 可访问，AppSecret 不回显且不写审计，公开 `wechat-entry` 先校验公开令牌再请求微信 URL Link；未配置或停用时返回业务 400，公开页在微信内跳转失败自动留在网页版；Docker 部署已通过 compose 透传 `GBQLOG_WX_MP_APP_ID/SECRET/PAGE/ENV_VERSION` 作为回落。
- **Android 签名**：keystore/properties 放仓库外，`android/.gitignore` 已忽略；不要提交 APK/keystore；发布资产必须是使用正式 release keystore 签名并通过 `apksigner verify` 的 APK。自 1.80.2 起，正式 Release 的 APK 必须使用部署 Agent 预先写入仓库外的正式 keystore 签名；禁止用 debug 签名、临时签名或未签名包替代，缺少正式 key 时应暂停发布并告知用户。
- **Android 通用性**：不写死服务器地址；登录页支持 http/https、IP/端口/子路径/局域网 http；`ApiClient` 只为空 token 的 login/refresh 走公开请求，其他 401 自动刷新重试一次。
- **测试 flake**：`DashboardOverviewTest` 系统 CPU 指标可能环境抖动；先单跑确认；另有前端测试断言必须转义 `/`。
- **Java 进程/端口**：`mvn package` 前若 java 锁 jar 先结束对应 jdk-21 进程；preview 残留 8088 会占用；完成后清理。

---

## 8. 文档索引（按需读，别全读）

| 需求 | 读什么 |
| --- | --- |
| 总体架构/模块 | `docs/技术/系统架构.md`、`docs/技术/数据库设计.md` |
| API/兼容 | `docs/技术/API与集成.md`、`docs/技术/Wavelog兼容API.md` |
| 权限 | `docs/技术/权限模型.md` |
| 迁移/升级 | `docs/维护/迁移指南.md`、`docs/维护/软件更新.md` |
| 部署运维 | `docs/维护/部署运维.md` |
| 多端客户端/接口 | `docs/技术/多端客户端.md`、`wx_miniprogram/README.md`、`android/README.md` |
| 多端部署/签名/提示词 | `docs/维护/多端部署与签名.md` |
| 响应式 | `docs/技术/响应式与全平台设计-2026-12.md` |
| 历史变更 | `CHANGELOG.md` 顶部 ~100 行；`git log --oneline -20` |
| QSO 台站质量审计 | `docs/技术/QSO台站选择与质量审计-2026-12-11.md` |
| LoTW 中国省份/分区 | `docs/技术/LoTW中国省份与分区.md` |

---

## 9. 发布流程

1. 改版本号：`backend/pom.xml`、`frontend/package.json`、`frontend/package-lock.json`、`docker/.env.example`、`docker/docker-compose.yml`、`android/app/build.gradle.kts`、`wx_miniprogram/config.js`（`clientVersion`）；更新 `CHANGELOG.md` 顶部（日期/版本）与相关文档。
2. 测试/构建：
   ```powershell
   cd backend; mvn -B test; mvn -B -q -DskipTests package
   cd ../frontend; npm install; npm run build; npm run test:smoke
   cd ../wx_miniprogram; node --test tests/miniprogram.test.mjs
   cd ../android; ./gradlew testDebugUnitTest; ./gradlew assembleDebug; ./gradlew assembleRelease
   ```
3. 组装发布资产（1.80.0 起）：
   - `gbqlog-server-<版本>.jar` ← `backend/target/gbqlog-server.jar`
   - `gbqlog-dist-<版本>.tar.gz` ← `frontend/dist/` 打包（根目录含 `index.html`）
   - `gbqlog-src-<版本>.tar.gz` ← 源码树（排除 target/node_modules/dist/build/keystore/keystore.properties）
   - `gbqlog-android-<版本>.apk` ← 必须为正式签名包：使用部署 Agent 写入仓库外的正式 release keystore 构建 `app-release.apk`，上传前用 `apksigner verify` 校验包名、versionName 与证书指纹；禁止 debug 签名、临时签名或未签名包，缺少正式 key 时暂停并告知用户
   - `gbqlog-wx-miniprogram-<版本>.tar.gz` ← `wx_miniprogram/`（不含真实 AppID/AppSecret）
   - 资产临时放仓库外目录，勿提交。
4. 提交：`git add -A; git commit -m "feat(x.y.z): 中文摘要"`；`git tag -a v<版本> -m "<版本>"`；推送 `master` + tag 到 GitHub 与 Gitee。自 1.80.2 起，凡涉及 Android 或 Web 的更新，统一按本流程通过 Git（commit → tag → 双远端推送 → Release）交付，不通过本地私发 APK、手工拷贝构建产物或未入库文件交付。
5. 发布 Release：
   - GitHub：`https://github.com/liujitong/GBQlog/releases/tag/v<版本>`；上传全部资产（jar / dist / src / APK / 小程序源码包）。
   - Gitee：`https://gitee.com/liujitong/gbqlog/releases/tag/v<版本>`；先查旧 release 删除（免费配额 15 个），再上传全部资产。
   - 访问令牌只存本机仓库外，禁止写入仓库或回复正文。
6. 部署：
   - 公网站点：管理员在系统管理→系统更新；更新器下载 Release 的 jar+dist 写入运行卷；检查 `/api/meta/config` version。
   - 内网/自建部署：优先自动更新/运行卷方案；手动可写 `/app/runtime/app.jar` 或 `docker cp` 后 restart，dist 解到 nginx 静态目录后 reload；不要 `down -v`。
7. 生产验证：登录、`meta/config` 版本、关键 API、浏览器强刷、临时数据清理；数据库迁移 Vxx 成功日志。
8. 发布流程汇报（1.80.2 起，Android/Web 更新默认提供）：按阶段向用户报告详细进度与结果——① 改动文件与文档更新；② 测试与构建（后端/前端/小程序/Android 测试数量、构建结果、APK 包名/versionName/签名证书校验）；③ Git 提交 hash、tag、GitHub/Gitee 推送结果；④ Release 链接与各资产上传/校验结果；⑤ 线上部署状态与未完成项。只写实际验证过的结果，失败或阻塞如实列出并说明下一步。**注意：应用内「详细更新进度」指下载/更新界面展示的阶段、进度条、字节、速度、ETA 与当前操作，不要只做发布文字汇报。**

> 发布/部署范围约定：自 1.80.2 起，涉及 Android 或 Web 的更新默认按本节经 Git 提交、双远端推送并发布 Release，同时汇报详细进度，无需再次确认；纯后端或纯文档变更仍先确认是否需要发布。部署账号、主机地址与当前线上状态保存在仓库外的运维/本机文档中。

---

## 10. Token 使用约定（给后续 Agent 省 token）

**原则：先定位、再读、最后改；能读一小段就别读整个文件；能跑定向测试就别重复全量。**

1. **启动只读**：本文件 §0（30 秒速览）→ 对应任务章节（如 QSL §4.3 / LoTW §4.4）→ 相关文件。除非排障，不读 `docs/` 全文、`CHANGELOG.md` 全文；用 `Select-String`/grep 定位行号再按偏移读取。
2. **禁止无脑全量输出**：命令输出用 `Select-Object -Last 10` / `Select-String -Pattern`；不 `cat` 大文件、不打印全部测试栈；`mvn -q` 只取摘要；失败再看 surefire report。
3. **先搜索**：`git grep -n "关键词" -- path` / `rg`；改多文件前先列出命中；不要凭记忆猜函数名。
4. **改前确认**：已有约定优先；不要顺手重构无关模块；不要改已发布迁移/已有测试契约（除非用户要求）。
5. **测试预算**：改完先定向 `-Dtest=...`；最终最多一次全量 `mvn -B test`；前端 build + `test:smoke` 各一次。不要每次小改都跑全量。
6. **浏览器验收**：先检查服务/版本，再写短脚本验证关键文字/宽度/错误；不做无目的全站截图。测试完清理临时数据与后台任务（java / preview）。
7. **发布预算**：自 1.80.2 起，涉及 Android/Web 的更新默认走 §9 的 Git 发布流程并汇报详细进度；纯后端/文档改动仍先确认是否需要发布。Gitee 上传失败先查配额、删旧 release；不要在每次提交都重复上传资产。Android release 必须用正式 keystore 签名，禁止 debug/临时/未签名包。
8. **上下文交接**：完成任务回复只写结果/验证/部署状态/遗留；把新学到的事实补进本文件相关小节，不要依赖聊天记录。
9. **子 Agent**：独立且大块的任务才分派；给子 Agent 的 prompt 必须含：目标、验收、范围、禁止项、验证命令、输出格式；避免让其重读全仓库。
10. **安全**：凭据不写入本文件；不要在公开文档、commit、curl 日志或回复中输出完整 token。

### 给下一位 Agent 的启动提示词（可直接复用）

```text
你是 GBQlog 的维护 Agent（Spring Boot 3.3.5 + Java 21 + Vue 3 + MySQL 8）。
先读仓库内 gbqlog/AGENTS.md 的 §0 与对应任务章节；如在本机工作区，再读仓库外 Agents/AGENT.MD 的本机环境/凭据/发布状态。
代码在当前仓库（1.83.0，tag v1.83.0）。

我的目标：<写具体需求>
验收：<逐条 AC>
约束：不改已发布迁移、只走 AccessService、时间 UTC、业务错误 HTTP200+code、不提交凭据、不改无关模块。
先定位相关文件与现有约定；给最小改动；跑定向测试 + 全量 mvn test + npm run build + npm run test:smoke；
需要浏览器/生产验证时先检查服务版本并清理临时数据；最后报告改动、验证证据、部署状态和未完成项。
注意省 token：读指南后只读相关片段，不 dump 大文件；输出用摘要。
```

---

## 11. 文档维护规则

- 本文件 = 仓库内开发入口；每次重要版本/新硬约束/踩坑后更新对应章节（至少 §0 当前版本、§9 当前状态、§6 测试基线）。
- 本文件是**公开版**（无凭据、无主机地址、无本机路径，随仓库提交）。
- 本机环境、凭据、线上部署状态等敏感信息只写在仓库外的本地 Agent 文档中；修改本文件的结构性内容后，如需同步本地版，只同步结构性章节，**不要把凭据复制进仓库**。
- 发现文档与代码冲突时，以代码 + `CHANGELOG.md` + 本文件为准，并在本文件注明。
- 更新本文件不需要发版；若与代码一同提交，commit 可用 `docs: 更新 AGENTS.md`。

---

*最后核对：2026-12-31；版本 1.83.0（GitHub/Gitee）；后端 150 测试 / 前端 24 项 smoke / 小程序 9 项 / Android 15 项单测；公网部署状态以仓库外运维文档为准。*
