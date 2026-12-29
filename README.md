# GBQlog · 业余无线电通联日志管理系统

> 业余无线电通联日志管理系统（hamlogbook 重构版）：Spring Boot 3 + Vue 3 + MySQL 8，
> 支持多操作员协作、ADIF 3.1.4 互通、Docker 一键部署，并可**直接迁移老版本数据库**。

![Java](https://img.shields.io/badge/Java-21-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.5-brightgreen)
![Vue](https://img.shields.io/badge/Vue-3.5-42b883)
![MySQL](https://img.shields.io/badge/MySQL-8.x-00758f)
![License](https://img.shields.io/badge/License-MIT-blue)

---

## 1. 它是什么

GBQlog 面向个人 / 团队业余无线电台站，用于记录与管理通联（QSO）日志、QSL 卡片往来，
并提供统计分析与对外确认能力。相比老版本，核心变化是把「用户」与「呼号 / 台站 / 日志簿」解耦：

```
用户 user ──┬── 呼号 callsign ── 台站 station ── 日志簿 logbook ── 成员(角色) ── QSO
            └── 个人资料 / 地址 / 令牌 / 偏好
```

一次「多操作员」场景举例：N0CALL 与 BG5IOW 共同使用同一台站设备参加比赛，
两人都可以向同一本日志簿写入 QSO，每条记录都会标记 `operator_user_id` 与 `operator_callsign`，
统计页可按操作员分组。

## 2. 功能一览

| 模块 | 能力 |
| --- | --- |
| 账号与权限 | 注册/登录、JWT 双令牌自动续期、BCrypt 密码、RSA 传输加密、邮箱验证码、接口令牌（`X-API-Token`）、系统管理员 |
| 呼号管理 | 系统管理员事先登记呼号（执照呼号本体），登记者即视为该呼号的所有者，不再走申请/审批 |
| 台站管理 | 多台站、梅登海德网格定位、经纬度、DXCC / CQ / ITU 自动识别；每台站可配**呼号前缀 / 后缀**，实际使用呼号由「本体 + 前后缀」派生 |
| 日志簿 | **一个执照呼号一本**（日志簿是执照的管理单位）；台站是簿下的「地址 + 操作呼号（/5、/P）」，多台站共用一本，QSO 逐条记录所用台站；OWNER / OPERATOR / VIEWER 三级协作权限；软删除 |
| 通联日志 | 完整 ADIF 3.1.4 字段、分页检索（呼号/波段/模式/日期/QSL 状态/关键字）、批量导入导出 |
| DXCC | **346 个实体全部使用标准中文名**（中国 / 中国香港 / 中国澳门 / 中国台湾 / 黄岩岛 / 东沙群岛 / 南沙群岛 …），编号按 ADIF 3.1.4 官方枚举；接口同时给 `countryZh` / `countryEn`，ADIF 与 CSV 双语导出；细分到**中国 31 个省级行政区**、**日本 10 个呼号区**，列表把地区**并入 DXCC 单元格**显示（`中国 · 江西省` / `日本 · 关东`） |
| QSL | 卡片双向状态机（寄出：待寄出→已排期→已寄出→已签收；来卡：等待→已索卡→已收到→签收）；邮寄方式（直邮·中国邮政平信/挂号信、直邮·其他方式寄递、卡片局、面交）与单号校验；**QSL 卡片图片库按编号管理**；收发往来账自动记录、只读可搜索 |
| 统计 | 单本日志簿 + **跨日志簿全盘统计**两级，波段 / 模式 / DXCC / 年度月份分布、操作员贡献、QSL 与 LoTW 完成率，ECharts 可视化 |
| 地图 | **独立地图页**：高德免 key 瓦片（Leaflet）；Maidenhead 4/6 位网格覆盖（颜色=通联次数）、DXCC 与省份完成度、本台台站红色钉子 |
| 地球视角 | **三维地球 + 通联弧线**：一条 QSO 一道光束，按波段着色、按确认状态区分；悬停看呼号/实体/波段/时间，右侧 DXCC 桌面按总体/波段/模式分组，底部按数量/台站/波段/模式筛选 |
| LoTW | 导入 `.p12` 证书 → 服务端 `SHA1withRSA` 签名 → 直传 ARRL（**无需安装 TQSL**）；可拉取已确认结果回写 |
| 对外确认 | 签名链接让「对方台」无需注册即可**确认通联**或**签收卡片** —— 两件事独立，各自有独立时间戳与来源；同一页面还能请台站把**通信地址发到自己邮箱**；配置微信小程序后后台可生成/切换小程序码 |
| 公开日志簿 | 日志簿可设为公开，访客免登录浏览 `/public/log`：呼号 / 时间 / 波段 / 模式 / RST / 网格 / 确认状态；**不暴露**邮箱、备注、地址、精确经纬度 |
| 多端客户端（1.80） | `wx_miniprogram/` 微信小程序游客端（公开日志、扫码/链接、通联确认、卡片签收）；`android/` 原生 Kotlin + Compose 管理端（登录任意自建服务器、概览、QSO 增删改查、QSL 收发、日志簿公开开关）；支持后台生成小程序码并回退网页二维码 |
| ADIF | 导出含标准字段 `MY_ANTENNA`（本方天馈）/ `ANTENNA`（对方天馈），确认与签收走 `APP_GBQLOG_*` 自定义扩展 |
| 集成 | `POST /api/v1/qso` 供 N1MM / Logger32 / 自研脚本推送；**Wavelog 兼容 API**（`/index.php/api` v1 + `/api/v2`），WLGate / WSJT-X / N1MM 填上地址与密钥即可导入导出；OpenAPI 3 文档（Swagger UI） |
| 运维 | Flyway 版本化建库、迁移运行记录、全量操作审计、Docker Compose 编排、容器健康检查；**系统管理 → 数据迁移**可直接导入新 schema 数据脚本或老版本 hamlogbook 整库 |

### 地球视角

以本台站为原点，把每条 QSO 画成一道弧线：颜色对应波段，带脉冲光束的方向感；
按住拖动旋转、滚轮缩放、悬停查看详情。右侧 DXCC 桌面可切「总体 / 波段 / 模式」，
底部可按数量、台站、波段、模式与确认状态筛选 —— 筛选在浏览器里完成，改一下不用等后端。

> 想快速看效果，可把 `tools/globe_demo.adi`（40 条覆盖全球的演示记录）导进任意日志簿，
> **看完记得删掉**，别留在真实日志里。

## 3. 技术栈

| 层 | 选型 | 说明 |
| --- | --- | --- |
| 运行时 | JDK 21 | LTS，使用 record / switch pattern / text block |
| 后端 | Spring Boot 3.3.5、Spring Security 6、MyBatis-Plus 3.5.9、Flyway 10、Apache Commons CSV | 无状态 JWT，方法级 `@PreAuthorize`；CSV 解析/导出不手写 |
| 数据库 | MySQL 8（生产）/ H2 文件库（开发） | 双 profile，Schema 由 Flyway 管理 |
| 前端 | Vue 3.5、Vite 6、Element Plus、Pinia、vue-i18n、ECharts | 中英双语，响应式布局 |
| 三维 | three.js（仅地球页按需加载） | 陆地轮廓用 Natural Earth 110m 数据在浏览器里现画贴图，不依赖任何外部图片/CDN，内网可用 |
| 部署 | Docker / Docker Compose + Nginx | 三容器：mysql / backend / frontend |

## 3. 用你自己的呼号运行

本项目不内置任何个人数据。首次启动会进入安装向导：

1. 设置你自己的管理员用户名和密码（或通过 `GBQLOG_ADMIN_USER` / `GBQLOG_ADMIN_PASSWORD` 指定）；
2. 在「台站与资源 → 呼号」登记你的执照呼号，再建台站（QTH、网格/坐标）；
3. 日志簿按执照呼号自动建立，在「第三方数据管理 → 导入/导出」导入你自己的 ADIF 或老版本数据库；
4. 需要公开日志、LoTW、Wavelog API 时，在「个人中心 / LoTW 同步」里配置你自己的证书与令牌；
5. 多端客户端：`wx_miniprogram/` 构建前修改 `config.js` 的 `apiBase` 与 `project.config.json` 的 `appid`；`android/` 登录页填写任意自建服务器地址，release 签名通过仓库外 `keystore.properties` 或 `GBQLOG_ANDROID_KEYSTORE_PROPERTIES` 配置，详见 [docs/维护/多端部署与签名.md](docs/维护/多端部署与签名.md)。

示例呼号 `N0CALL`、示例台站与示例地址仅用于文档演示，可全部替换。

## 4. 快速开始

### 4.1 本地开发

```bash
# 后端（默认 dev profile，使用 H2 文件库，无需安装 MySQL）
cd backend
mvn spring-boot:run          # http://localhost:8080

# 前端
cd frontend
npm install
npm run dev                  # http://localhost:5173
```

默认管理员：`admin / admin123`（首次启动自动创建，请及时修改）。
H2 控制台：<http://localhost:8080/h2-console>（JDBC URL 见 `application-dev.yml`）。

### 4.2 Docker 部署

```bash
cd docker
cp .env.example .env         # 至少改 GBQLOG_PUBLIC_URL、数据库密码、JWT/令牌密钥
docker compose up -d --build
# 访问 http://<服务器IP>:8088 ，首次打开会进入安装向导
```

首次启动分五步：**环境自检 → 管理员账号 → 账户模式（单管理员 / 多操作员）→ 数据（导入老库或空库开始）→ DXCC**。
不用手工建库、不用改 SQL；老版本 `mysqldump` 与交付数据包都能直接在向导里上传。

底图默认使用**高德免 key 瓦片**（Leaflet 渲染）；要换天地图在 `.env` 里设
`GBQLOG_MAP_PROVIDER=tianditu` + `GBQLOG_TIANDITU_KEY=...`，不想加载任何底图设 `none`。
高德/腾讯瓦片是 GCJ-02 坐标，前端会自动转换，点位不会偏移。

```bash
# 升级：改 .env 里的 GBQLOG_VERSION 后重建镜像，Flyway 自动迁移，数据卷不动
docker compose up -d --build
# 备份：一条命令导出 SQL（见 docs/维护/部署运维.md）
docker compose exec mysql sh -c 'mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction gbqlog' > backup.sql
```

详见 [docs/维护/部署运维.md](docs/维护/部署运维.md)。

### 4.3 导入历史数据

两条路，都**不修改**老数据：

- **数据库导入**：把老版本 `hamlogbook` 库转成新版本可用的 SQL，直接
  `mysql --default-character-set=utf8mb4 <数据.sql` 恢复。字段映射、时间口径（北京时间 −8h）、
  港澳台与南海实体名归一，见 [docs/维护/迁移指南.md](docs/维护/迁移指南.md)。
- **老版本整库**：登录后进「系统管理 → 数据迁移 → 老版本 logbook 整库」，
  直接上传老的 `logbook_*.sql`（`log / station / card / mail / confirm …`），
  填一个已登记的本台呼号即可；一个事务完成，`/5` 台站可指定。
  字段口径见 [docs/维护/迁移指南.md](docs/维护/迁移指南.md)。
- **QLog 桌面版**：桌面版 QLog 的 `qlog.db`（Windows 下 `%LOCALAPPDATA%\hamradio\QLog\qlog.db`）
  在「日志簿 → 导入 ADIF / QLog」直接上传，幂等去重。见 [docs/技术/QLog导入.md](docs/技术/QLog导入.md)。


> **暴露面**：Docker 只发布前端 8088，MySQL/后端不映射端口；nginx 对外只放行
> SPA、`/api`（本站前端同源调用）与 Wavelog 兼容 API，Swagger/H2/Actuator 一律 403。

## 5. 目录结构

```
gbqlog/
├── backend/                 # Spring Boot 服务
│   ├── src/main/java/xyz/mlxkj/gbqlog/
│   │   ├── common/          # 统一响应、异常、分页
│   │   ├── config/          # Security / MyBatis-Plus / OpenAPI / 启动初始化
│   │   ├── controller/      # REST 接口
│   │   ├── domain/entity/   # 表实体
│   │   ├── dto/             # 请求 / 响应 record
│   │   ├── mapper/          # MyBatis-Plus Mapper
│   │   ├── security/        # JWT、API Token、当前用户
│   │   ├── service/         # 业务逻辑（含 ADIF、DXCC、迁移）
│   │   └── util/            # 领域工具（网格、ADIF、DXCC 等）
│   ├── src/main/resources/
│   │   ├── db/migration/    # Flyway V1 建表、V2 参考数据
│   │   ├── cty.txt          # DXCC 前缀库
│   │   └── application*.yml
│   └── Dockerfile
├── frontend/                # Vue 3 单页应用
│   ├── src/{api,components,layouts,router,store,styles,utils,views}
│   ├── nginx.conf
│   └── Dockerfile
├── wx_miniprogram/          # 微信小程序游客端（无登录，公开日志 + 确认/签收）
├── android/                 # Android 管理端（Kotlin + Compose，可配置任意自建服务器）
├── docker/                  # compose 编排与环境变量模板
├── docs/                    # 设计 / 迁移 / 部署 / API / 多端 / 对照文档
└── tools/                   # 辅助脚本
```

## 6. 文档索引

| 文档 | 内容 |
| --- | --- |
| [01-系统概览](docs/技术/系统架构.md) | 目标、角色模型、领域模型、权限矩阵、与 Wavelog / QLog 的设计取舍 |
| [02-数据库设计](docs/技术/数据库设计.md) | 表结构、索引策略、ADIF 字段映射、优化说明 |
| [03-迁移指南](docs/维护/迁移指南.md) | 数据库导入（老库表 → 新库表映射、时间口径、实体名归一）与回滚 |
| [04-部署运维](docs/维护/部署运维.md) | Docker 编排、环境变量、备份恢复、升级、排错 |
| [05-API接口](docs/技术/API与集成.md) | 认证、核心接口、第三方推送、公开确认、错误码 |
| [06-新旧功能对照](docs/README.md) | 老版本功能逐项对照与增强点 |
| [08-Wavelog兼容API](docs/技术/Wavelog兼容API.md) | 兼容层端点、请求/响应示例、WLGate / WSJT-X / N1MM 配置、与 Wavelog 的差异 |
| [09-多端客户端](docs/技术/多端客户端.md) | 微信小程序游客端、Android 管理端、小程序码接口与通用构建说明 |
| [10-多端部署与签名](docs/维护/多端部署与签名.md) | 微信 AppID/AppSecret 配置、Android release keystore 签名与部署 Agent 提示词 |
| [09-功能覆盖核对](docs/README.md) | 按老版本源码逐项核对：已实现 / 已补齐 / 形态改变 / 主动放弃 |
| [10-QLog导入](docs/技术/QLog导入.md) | `qlog.db` 表结构、字段映射、UTC 换算、常见问题 |
| [11-测试报告](docs/README.md) | 127 项自动化、120 项 API 全链路、13 个页面巡检、Docker 部署与真实 882 条日志验收 |
| [CHANGELOG](CHANGELOG.md) | 版本变更记录 |

## 7. 设计参考

本项目在领域建模与交互上参考了三个成熟开源项目，并针对中文台站场景做了裁剪：

- [Wavelog](https://github.com/wavelog/wavelog)：多操作员 / 多台站 / 日志簿权限模型、QSL 业务流
- [QLog](https://github.com/foldynl/QLog)：桌面端交互与 `contacts` 表字段组织（本项目 `qso` 表与其高度对齐，便于 ADIF 与工具互通）
- [TX-5DR](https://gitee.com/boybook/tx-5dr)：1.10.0 细分地区的呼号解析与区名参考（中国省级、日本呼号区；日本写作关西 / 中国地方 / 九州·冲绳，不带区号）

## 8. 许可

[MIT](LICENSE) © 2026 GBQlog contributors
