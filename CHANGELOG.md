# CHANGELOG

本项目遵循 [语义化版本](https://semver.org/lang/zh-CN/)。

## [1.28.0] - 2026-12-02

- QSL 卡片图片：新增本地图片上传（`POST /api/qsl-images/upload`）与本地文件访问；
  上传文件保存在 `GBQLOG_UPLOAD_DIR`（Docker 默认 `/app/uploads`，挂载独立数据卷，重建容器不丢）。
- QSL 页面工具栏新增「卡片图片」管理窗口入口；图片编辑对话框增加「选择本地图片」，
  上传后自动填入地址，可继续修改编号/名称/备注。
- 移除界面中残留的技术实现说明（密码传输/摘要、私钥加密、Docker/MySQL、迁移版本号、
  网关/签名/落库等措辞），只保留用户操作所需信息。

## [1.27.1] - 2026-12-02

- 导入 ADIF/QLog 时，`QSL_RCVD=Y` 或 `LOTW_QSL_RCVD=Y` 的记录会补写确认时间
  （优先 QSLRDATE，缺失用通联时间）与确认来源；LoTW 已确认同时标记 `lotw_sent=Y`，
  导入后即显示「已确认」，也不会再次进入待上传队列。

## [1.27.0] - 2026-12-02

一句话：**修复陕西/吉林填色、LoTW 已确认视为已上传、自动定时上传、精简 LoTW 页面。**

### 地图

- 陕西/吉林填色异常：ECharts `visualMap` 对这两个省的数据返回了透明色，
  改为在 `series.data` 上直接写 `itemStyle.areaColor`，不再依赖 visualMap；
  同时色阶图例保留。这样所有省份的填色完全由数据项决定，避免个别省变透明。

### LoTW

- **已确认即视为已上传**：`lotw_rcvd=Y` 或 `confirm_source=LOTW` 的 QSO，
  迁移时统一补 `lotw_sent=Y`；ADIF/QLog 导入时也直接标记。
- 待上传查询排除已确认记录，避免重复上传。
- 上传/跳过/分组结果写入服务端日志。
- **新增定时自动上传**：
  - 每个 LoTW 账号可单独开启，间隔 6/12/24/48/72 小时；
  - 后台每 5 分钟检查一次是否到期，到点按现有分组/证书规则上传；
  - 页面显示上次自动上传时间与结果。
- 移除「工作原理」标签页及多段原理解释文字，页面只保留上传、证书、下载、自动上传等功能。

## [1.26.0] - 2026-12-01

一句话：**统计页补齐确认/网格数据，移除重复地图入口，地球图标修复。**

### 统计

- 修复「按日志簿」口径下 `已确认 / 确认率 / LoTW 已同步 / 已确认` 显示 `—`：
  单簿统计现在与全盘统计共用同一套确认、LoTW、eQSL、网格计算。
- 新增**已通联网格**统计：4 位 / 6 位分别去重，统计卡片直接显示「4 位 / 6 位」。
- 修复国家/地区 Top 20、网格 Top 20 无数据：统计页重新加载 `/stats/geo`。
- 删除统计页「地图与完成度」入口卡片（地图已是独立页面）。

### 地球

- Element Plus 图标库没有 `Globe`，侧栏与地球页标题此前渲染为空标签；
  改用 `Compass`，侧栏「地球视角」和页面标题都有图标。

## [1.25.0] - 2026-12-01

一句话：**地图修复 + 开源化清理**：DXCC 世界涂色恢复、中国省份地图换用稳定数据、
全仓移除个人呼号/姓名/邮箱/地址与示例截图，并补充自建/个性化文档。

### 地图

- DXCC 世界图恢复涂色：移除 `nameMap`（它会让 series.data 与 GeoJSON 名称错位），
  改由标签 formatter 显示中文；实测中国/美国/日本/澳大利亚均能正常着色。
- 中国省份地图改用 ECharts 官方稳定 GeoJSON（34 省）并补入九段线要素；
  省份数据用短名映射，陕西、吉林等此前异常的区域正常渲染。
- 世界图中文名 231 条继续保留（老版本 194 + 小岛屿补齐）。

### 开源化 / 隐私

- 全仓移除个人呼号、姓名、邮箱、电话、地址、示例台站名与截图；
  示例一律使用 `N0CALL` / `示例台站` / `maintainer@example.com`。
- `LICENSE` 版权统一为 **GBQlog contributors**（MIT）；
  pom/package/页脚不再包含个人署名。
- 删除含个人数据的 `docs/images` 截图、`docs/workflow` 内部记录。
- 新增 `docs/13-自建与个性化.md`：安装、登记自己的呼号/台站、导入数据、改品牌/默认值、合规与隐私说明。
- README 增加「用你自己的呼号运行」章节；不再内置/推荐任何个人交付数据包。

## [1.24.0] - 2026-12-01

一句话：**QSL 只做纸质追踪：邮寄方式按「直邮 / 卡片局 / 面交」归类，图片只保留编号选图并可编辑；
账号收敛为 N0CALL 并更新收件地址。**

### QSL 邮寄方式

- 去掉「电子（EQSL/LoTW）」——QSL 卡片管理只负责纸质卡片的寄递追踪。
- 按语义归类：
  - **直邮 · 中国邮政平信**（无单号）
  - **直邮 · 中国邮政挂号信**（必填邮件号）
  - **直邮 · 其他方式寄递**（原「其他快递」，必填运单号）
  - **卡片局**（无单号）
  - **面交**（无单号）
- 历史数据里的 `DIRECT`/`ELECTRONIC` 仍可显示为「直邮（未细分）/电子（历史）」，但不再作为新选项。
- 批量操作使用同一套方式列表。

### 卡片图片

- 表单只保留一个「卡片图片」按编号选择，移除单独的「图片地址（可选）」输入。
- 选中编号后可直接点「编辑图片」修改该图片的名称/地址/备注，或点「管理图片」进图片库。

### 账号与地址

- 安装向导创建的管理员账号由部署者自行设置，不再内置任何个人账号。
- QSL 收件地址更新为：
  维护者，13800000000，黑龙江省示例市示例区示例路 1 号示例大学，100000。
- 变更前已备份数据库到服务器 `/opt/gbqlog-backup/gbqlog-before-user-rename.sql`。

## [1.23.0] - 2026-12-01

一句话：**地图视觉向老版本靠拢**：黄→红色阶、世界地图中文名、省份标签/旗帜、地球图标。

### 地图

- 色阶改回老版本仪表板的黄→红（`#ffeb3b` → `#f44336`），并保留 6 档明暗差，
  既像老版本又比单色渐变清楚。
- **世界地图中文名**：把老版本 `worldNameMap` 的 194 个译名搬过来并补齐小岛屿/属地，
  共 231 个；地图标签和 tooltip 都显示中文。
- **中国地图省份标签**：关闭自动隐藏重叠标签（`hideOverlap:false`），
  陕西、吉林等标签不再被邻省挤掉；省份列表左侧加中国国旗。
- 地图/侧栏改成浅描边卡片、降低阴影，和旧版 Element 风格更接近。
- DXCC 世界图 tooltip 增加实体旗帜。
- 地球视角标题加地球图标。

### 说明

- 中国地图仍使用含台湾、港澳、南海诸岛及九段线的 GeoJSON；底图仅高德/腾讯/天地图，
  正式发布前按《地图管理条例》送审并标注审图号。

## [1.22.0] - 2026-12-01

一句话：**补齐老版本 QSL 批量发卡/收卡/改状态；输出新旧版本数据迁移与功能对照。**

### 新增

- QSL 批量操作：
  - 表格支持勾选，工具栏「批量操作（N）」；
  - 支持批量标记寄出、标记收到、无需寄出、仅更新邮寄方式/单号/卡片图片；
  - 后端逐张走现有状态机与单号校验，单张失败不影响其余，返回成功/失败数与前 10 条错误。
- 新增 `docs/12-新旧版本对照.md`：
  - 老库 12 张表 → 新库表的迁移情况（含 station 坐标、QSO 经纬度、mail/qsl/confirm/addr）；
  - 老版本页面/功能 → 新版本对应入口；
  - 明确未自动迁移的 `user`、`callsignlink`、`callsignapply` 及原因（老 log 无 userid，无法可靠拆分多用户数据）；
  - 列出需人工处理的账号/地址/其他呼号。

### 说明

- 老用户密码为无盐 SHA-256；新版本登录已兼容并在首次成功登录后升级 BCrypt，
  但导入器不自动建账号，避免带入长期不用/弱密码账号。

## [1.21.0] - 2026-12-01

一句话：**地图修复与合规化：显示全部不再空白、底图可在设置切换、暖色高对比、
DXCC 世界涂色与中国省份涂色；地球跨半球弧线修复；邮件号/运单号合并。**

### 地图

- **「显示全部」不再变成空白**：高德 z1/z2 瓦片本身是空白图，之前 fitBounds 会缩到
  z1，看起来像地图没了。现在地图 `minZoom=3`，fit 后低于 3 一律回到 3；
  初始视野改为「回到台站」（中国境内，z4），并提供单独的「回到台站」按钮。
- **底图切换进入设置**：个人中心 → 偏好设置新增「地图底图」：
  高德街道 / 高德卫星 / 腾讯街道 / 天地图（需管理员配 key），保存在当前浏览器，
  地图页按 `?provider=` 请求对应瓦片配置。
- **高对比暖色**：网格/省份/DXCC 统一改为黄→橙→红→深红色阶，
  并改成分段（1、2、3–4、5–9、10–19、20+），和蓝灰底图区分明显。
- **DXCC 世界涂色 / 中国省份涂色**：新增两种地图模式（网格 / DXCC 世界 / 中国省份），
  用 ECharts 世界地图与中国地图按通联次数着色；港澳台按中国实体处理，
  中国地图使用含台湾、港澳、南海诸岛及九段线的标准 GeoJSON。
- 地图页底部与文档增加**地图合规提示**：底图来自高德/天地图；正式对外发布前
  须按《地图管理条例》《地图审核管理规定》送审并标注审图号。

### 地球视角

- 跨半球（南北美洲）弧线改用**大圆 slerp 插值**生成，不再用二次贝塞尔：
  后者在接近对跖点时控制点会被归一化成零向量，整条弧线塌进地心而消失。
  实测弧线顶点 133,596、无 NaN。

### QSL 单号

- **邮件号 / 运单号合并为一个字段**（本质是同一个寄件单号）：
  界面只保留一个「邮件号 / 运单号」输入，按邮寄方式切换标签；
  数据统一存 `mail_no`，V23 把历史 `tracking_no` 并入并清空。
- 平信/卡片局/电子/面交仍不填单号；挂号信/快递必填。

## [1.20.0] - 2026-12-01

一句话：**台站经纬度回填 + 网格/经纬度/定位三件套可复用**。

### 老版本台站坐标

- 老库 `station.location` 存的是「纬度, 经度」文本；导入器本来有解析，但历史交付包里
  台站 `latitude/longitude` 是 NULL（只剩网格）。本轮：
  - 修正/确认导入逻辑，优先取 `location` 的精确坐标，解析失败才用网格中心兜底；
  - 把线上 10 个台站中 8 个有旧坐标的按名称回填（如示例台站 A 28.718820, 115.820660，
    示例台站 B 47.737351, 128.927264）；象湖/示例台站 J旧库本身没坐标，继续用网格中心。

### 网格 / 经纬度 / 定位

- 后端新增 `GET /api/geo/convert`：
  - `?grid=OL78VR` → 网格中心经纬度；
  - `?lat=28.7&lon=115.8` → 6 位网格与该格中心；
  - 带格式与范围校验（网格 A–R、纬度 ±90、经度 ±180）。
- 前端新增 `utils/geo.js`：`gridToLatLon` / `latLonToGrid` / `gridBounds` / `locateCurrent`，
  与后端同一套 6 位算法；地图方格边界也改为复用 `gridBounds`。
- 新增可复用组件 `GridCoordInput`：网格、经纬度三个输入框 +
  「网格 → 坐标」「坐标 → 网格」「使用当前位置」三个按钮。
  - 台站表单启用定位（浏览器授权后自动填经纬度与网格）；
  - QSO 表单用于对方网格/坐标，不显示定位按钮，避免误填本台位置。
- `GridUtil` 补了边界校验（经纬度越界、网格首字母非法直接返回 null）。

## [1.19.0] - 2026-12-01

一句话：**QSL 卡片管理按老版本口径重做** —— 可读邮寄方式、卡片图片库、单号校验、
收发往来账自动记录，以及表格操作列统一排版。

### 邮寄方式（不再显示 D/B 单字母）

- 统一为可读枚举：中国邮政平信、中国邮政挂号信、卡片局、其他快递、直邮（其他方式）、
  电子（EQSL/LoTW）、面交；界面显示中文，历史数据里的 `B/D/E/M` 自动映射。
- **单号校验**：挂号信必须有邮件号；其他快递必须有运单号；平信/卡片局/电子/面交一律不填，
  后端保存时清空，前端按方式显示对应输入框。
- V21 迁移把老库导入的 197 张卡从错误的 `B` 纠正为「中国邮政平信」（原 mail 表绝大多数是平信），
  并清空平信单号；同时修正老数据导入映射（平信/挂号/快递/卡片局/电子/直邮分别识别）。

### QSL 卡片图片库（老版本「QSL 卡片管理」）

- 新增 `qsl_image` 表与 `/api/qsl-images` 接口：编号（唯一）+ 名称 + 图片地址 + 备注。
- 历史卡片按 `legacy_qsl_no` 与图床链接自动回填图片库（本次 5 张）；
  卡片新增 `image_code`，寄卡/收卡时可**按编号选图**，自动带出图片地址。
- QSL 页新增「管理图片」入口：列表预览、搜索、新增/编辑/删除（管理员）。

### 收发往来账自动记录

- 卡片创建、寄出、签收、收到、删除时，后端按该呼号下的卡片状态自动重算
  `receive / send / cardCount`，不再提供手工「记录/更新」。
- 往来账改为只读表格，支持按呼号搜索，显示最后更新时间；口径对齐老版本 card 表。

### 其他

- QSO 关联下拉按 id 去重，编辑时自动带出当前关联 QSO，避免重复项。
- 表格操作列统一：按钮不换行、右侧操作区浅底色（全局样式），QSL 操作列加宽。
- 版本与文档同步；新增图片库/邮寄方式/往来账相关校验。

## [1.18.0] - 2026-12-01

一句话：**地球弧线修复 + 独立「地图」页（Maidenhead 4/6 位网格覆盖、DXCC/省份完成度、台站红钉）**。

### 地球视角

- **弧线恢复**：导入数据的台站常常只有 `GRIDSQUARE`、没有经纬度，后端现在用网格中心补全
  台站坐标，`buildArcs` 不再把所有点过滤掉；实测场景内 97,416 个弧线顶点、908 个点、10 个台站。
- **标题去重**：左上角不再把 `N0CALL` 按台站重复十遍，改为「执照呼号 · N 个台站」；
  台站下拉改为「台站名 · 呼号」，同呼号多台站也能区分。

### 新「地图」页（独立路由 `/map`）

- Maidenhead **4 位 / 6 位方格切换**，按通联次数分 6 档颜色覆盖（1 / 2 / 3–4 / 5–9 / 10–19 / 20+），
  GridTracker 式半透明色块；点击方格显示该格通联/确认条数。
- **DXCC 完成度**：已通联 / 346，按实体列出旗帜、中文名与次数条。
- **省份完成度（仅中国，含港澳台、黄岩岛）**：35 个省级行政区固定分母，按次数着色；
  非中国实体不计入。
- **本台台站用红色钉子**标注（含 QTH 标签），点击可看台站信息。
- 后端新增 `GET /api/stats/gridmap`：4/6 位网格聚合、DXCC、省份、台站坐标；
  只有 4 位网格或没写网格时，用 QSO 坐标反算 6 位，6 位视图不会空掉。
- 统计页原来的内嵌地图改为「打开地图」入口，避免两套地图重复维护。

## [1.17.0] - 2026-12-01

一句话：**日志簿回归「一个执照呼号一本」，台站回归「簿下的 QTH/操作呼号」**。

### 领域模型纠正

- **日志簿 = 执照呼号的管理单位**：`N0CALL` 只有一本日志簿，`N0CALL/5`、`N0CALL/P`
  等操作呼号不再各拆一本；一个呼号一本，便于执照级管理、导出与公开链接。
- **台站 = 该呼号下的「地址 + 操作呼号」集合**：一台站对应一个 QTH/网格/CQ/ITU，
  多台站共用同一本日志簿；QSO 仍逐条记录 `station_id` 与 `station_callsign`，
  LoTW 继续按台站/QTH 分组签名。
- 数据库 V20：去掉 `uk_logbook_station` 与台站级联外键；启动时
  `LogbookConsolidator` 把同一呼号下多余的簿合并（QSO、QSL 卡、往来账、成员），
  再按呼号补建缺失的簿，幂等可重跑。
- 新增 QSO 时可显式选台站（`stationId`）；不传则取该呼号下最早的台站，兼容旧客户端。
  ADIF/Wavelog 导入会校验台站是否属于目标日志簿的呼号。
- 旧库升级：启动自动把现有 10 本按台站拆出的簿合并成 1 本 N0CALL 簿，
  10 个台站原样保留，QSO 的 `station_id` 不变。

### 交付数据

- 交付 SQL 重新生成：**1 本 N0CALL 日志簿 + 10 个台站**，958 条 QSO 全部指向这本簿，
  `station_id` 区分具体 QTH；197 张卡、196 条往来账不变。

### 界面

- 日志簿页：显示「N 个台站」，说明改为「按执照呼号一本」；
- 新增/编辑 QSO：增加「台站（本台）」选择，默认该呼号下的第一个台站。

## [1.16.2] - 2026-12-01

一句话：**版权人更正 + 从零安装/导入复验**。

### 版权

- 版权声明统一为 **GBQlog contributors**（MIT）：`LICENSE`、README 中英版、
  `package.json`、`pom.xml`（developers/license）、登录页页脚同步。
- 旧项目名（hamlogbook）只作为来源说明保留，不再作为版权主体。

### 验证

- 在**全新数据卷**上从零走一遍：安装向导 → 创建管理员 → 导入
  核对 958 QSO / 10 台站 / 197 卡 / 196 往来账，页面与地图正常。

## [1.16.1] - 2026-12-01

一句话：**收紧对外接口暴露面** —— 除 Wavelog 兼容 API 外，普通 REST 接口只服务本站
SPA 的同源调用；后端/MySQL 不发布端口，文档与调试端点一律挡在 nginx 之外。

### 安全

- nginx 对 `/swagger-ui*`、`/v3/api-docs*`、`/h2-console*`、`/actuator*` 直接返回 **403**，
  不再反代到后端；`prod` 环境同时关闭 springdoc（OpenAPI / Swagger UI）。
- `docker-compose.yml` 明确：`backend` 仅 `expose 8080`、`mysql` 仅 `expose 3306`，
  都不映射宿主机端口；唯一对外发布的是 `HTTP_PORT`（默认 8088）。
- 对外流量只有三类：SPA 静态资源、`/api/*`（本站前端同源、JWT 鉴权）、
  `/index.php/*` 与 `/wavelog/*`、`/api/v2/*`（Wavelog 兼容 API，令牌鉴权）。
- `docs/04` 增加「对外暴露面」小节与三条自检命令；README 同步说明。

> 说明：SPA 是浏览器端应用，`/api/*` 必须经 nginx 同源访问；本次收紧的是
> 「后端端口/文档/调试端点不对外」，普通接口仍然只接受登录态调用，
> 第三方集成请使用 Wavelog 兼容 API。

## [1.16.0] - 2026-12-01

一句话：**地图底图与台站维度重做 + LoTW 增量同步 + 只按 N0CALL 的交付数据包**。

### 地图（免 key 底图 + 台站维度）

- 二维地图从腾讯 JS SDK 换成 **Leaflet + 栅格瓦片**，默认 **高德免 key 瓦片**
  （`webrd0{s}.is.autonavi.com`），并提供卫星图；高德/腾讯是 GCJ-02 坐标，
  前端做 WGS84 → GCJ-02 转换后再叠加，避免约 500 m 的整体偏移。
- 新增 `GBQLOG_MAP_PROVIDER=gaode | tencent | tianditu | none` 与
  `GBQLOG_TIANDITU_KEY`：天地图走 WMTS + key（WGS84，无需转换）；
  `none` 时只显示矢量统计，不加载任何第三方瓦片。
- `/api/stats/map-config` 按 provider 返回瓦片模板、子域、最大层级、坐标系与 attribution；
  密钥只对登录用户下发。
- `/api/stats/geo` 重做：
  - 新增 `stations[]`（本机呼号 / QTH / 网格 / 坐标 / 该台站 QSO 数）；
  - 点位坐标优先取 `lat/lon`，缺失时用 **ADIF GRIDSQUARE 的网格中心**现算
    （6 位网格约 5–10 km 精度）；
  - 按呼号聚合，气泡大小 = 通联次数；支持 `stationId` 只看某个台站；
  - 点与台站都带 `flag` / `flagIso2` / `countryZh`。
- 统计页新增台站筛选条与台站标记：同一执照呼号在多地点设台时，
  地图上能分清每本日志簿的 QTH 与通联分布。

### 旗帜与中文实体名（全站补齐）

- 新增 `CountryTag` 组件（SVG 旗帜 + 标准中文名），统一用在通联列表、仪表盘、
  统计分析、台站资源、公开日志、公开确认页、地球悬停与地图弹窗。
- 仪表盘/统计的 DXCC Top 榜增加「旗帜 + 中文名 + 次数」chips；
  `/stats/byCountry`、`/stats/geo`、`/stats/globe`、公开日志与公开确认接口
  全部补 `flagIso2`（Windows 下 emoji 旗帜会退化成字母，改走 SVG）。

### LoTW

- **增量同步**：`POST /api/lotw/download` 不传 `sinceDays` 时，从**上一次成功下载的日期
  −1 天**开始（重叠一天防边界漏单）；首次下载仍默认最近 30 天。
- **按台站上传**：待上传 QSO 的分组键从「呼号」改为「呼号 + 台站」，
  同一呼号在两个 QTH 的记录分别用各自台站的网格/分区签名，不再混用第一个台站。
- **缺证书只跳过本组**：`N0CALL/5` 没有对应证书时，该组不签名、不上传并明确报错，
  其余组照常；主呼号证书绝不会拿去签 `/5` 的记录。
- **全匹配**：下载确认记录的匹配改为「对方呼号 + 我方台站呼号 + 波段 + 模式 +
  UTC 时间（精确到秒）」，不再用 ±60 秒容差。

### 交付数据

  **10 个台站（含 N0CALL/5）**、958 条 QSO、197 张寄出卡、196 条往来账、
  8 台设备、46 个频率预设；每个台站有独立 QTH/网格，日志簿一台站一本，
  QSO 的 `station_id/logbook_id` 已按台站呼号重新对齐。
  附 `导入说明.md`、`核对.sql` 与可复跑的 `工具/gen_delivery.py`。

## [1.15.0] - 2026-12-01

一句话：**DXCC 实体全面中文化 + 老版本整库直导** —— 346 个实体改用标准中文名
（中国 / 中国香港 / 中国澳门 / 中国台湾 / 黄岩岛 / 东沙群岛 / 南沙群岛），
按 ADIF 3.1.4 官方枚举修正 18 个错误编号；新增老版 logbook `mysqldump` 整库导入，
并用真实 `.p12` 跑通 LoTW 上传与确认下载。

### DXCC 实体与中文名

- 新增 `backend/src/main/resources/dxcc/entity-names-zh.tsv`：**346 个实体**的
  标准中文名，口径为「中国 / 中国香港 / 中国澳门 / 中国台湾」，
  南海诸岛用中文正名（黄岩岛 / 东沙群岛 / 南沙群岛），
  其余按《DXCC 国家（地区）中文名称对照表》翻译。
- `entity-codes.csv` 按 ADIF 3.1.4 的 DXCC Entity Code Enumeration 重新核对，
  修正 18 个错误/重复编号（典型：Cocos (Keeling) 189→38、Juan Fernandez 112→125、
  San Felix 112→217、Rotuma 176→460、Glorioso 227→99、Kerguelen 227→131、
  St. Peter & St. Paul 56→253、ITU HQ 2→117、UN HQ 2→289、UK Base Areas 64→283）。
  已删除实体（西西里、非洲意大利、熊岛、设得兰、维也纳国际中心）沿用继承实体编号，
  只作历史别名，不新增 DXCC 计数。
- 接口新增字段（全部只读派生）：`QsoView.countryZh` / `countryEn`、
  `Station.countryZh` / `countryEn`、统计 `byCountry[].nameZh/nameEn`、
  公开页 `countryZh/countryEn`、地图与地球点位的 `countryZh`。
  `country` 保持库内原值，不破坏既有客户端。
- 导出：ADIF 的 `COUNTRY` 统一写英文（LoTW / Wavelog / 第三方软件都认），
  另加 `APP_GBQLOG_COUNTRY_ZH` 中文名；CSV 的 `COUNTRY` 改为中文，并新增 `COUNTRY_EN` 列。
- 界面：通联列表、详情、统计、地球、公开日志、公开确认页、台站资源页统一显示标准中文名
  （英文界面回落 `countryEn`）。

### 老版本整库导入（新能力）

- 新增 `POST /api/setup/import-legacy`：直接上传老版 hamlogbook 的 `mysqldump`
  （`log / station / card / mail / confirm / device / freq / addr / qsl` 九张表），
  一个事务内完成清空与重建。
- 映射规则：老 `log` → `qso`（北京时间 −8h 转 UTC、频率字段支持数字/预设名/卫星名、
  `qsl_send/qsl_receive` 编码换算、`confirm` 回填确认）；`mail` + `qsl` → 寄出卡与卡片图片；
  `card` → 卡片往来账；`station` → 台站 + 日志簿；`device` / `freq` → 设备与频率预设；
  `addr` → 管理员通信地址。
- 老库没有「本台呼号」列，导入时必须指定一个已登记到当前管理员名下的呼号；
  老系统里 `/5` 操作的台站 id（默认 1、16）可用 `suffixStations` 覆盖。
- 管理端新增「系统管理 → 数据迁移」页：既能传新 schema 数据脚本，也能传老版本整库。

### 验证（真实数据）

- **LoTW 真实证书**：导入 `N0CALL.p12`（无密码，有效期 2026-07-08 ~ 2029-07-07）→
  签名导出 tq8（含 `SIGN_LOTW_V`）→ **真实上传 3 条到 ARRL 成功** →
  **下载 597 条确认记录，按呼号/波段/模式/时间命中并回写**（`lotw_rcvd=Y`、
  `confirmed_at`、`confirm_source=LOTW`，不动 `qsl_rcvd`）。
- **QLog 真实库**：`qlog.db` 662 条，导入 662 条、0 失败，`STATION_CALLSIGN`
  （N0CALL / N0CALL/5 各半）与 `MY_GRIDSQUARE` 逐条保留。
- **老版本 mysqldump**：768 条通联、10 台站/日志簿、8 设备、46 频率预设、
  197 寄出卡、196 往来账，1.0 s 导入完成。
- **QSL 全生命周期**：寄出卡 PENDING→SENT→SIGNED、来卡 EXPECTED→RECEIVED、
  公开链接确认（只写确认）与签收（只写 signed_at + 寄出卡状态）、往来账 upsert。
- 后端自动化测试仍全绿（新增实体名与导入相关用例）。

## [1.14.0] - 2026-12-01

一句话：**完整验收 + 导入保真修正** —— 用 882 条真实 TX-5DR 日志跑通
「导入 → 检索 → 统计 → 导出 → 公开确认 → 写卡 → LoTW → Wavelog」全链路，
修掉逐条呼号 / 网格被台站默认值覆盖、台站 DXCC 不回填、H2 环境自检误报阻塞项，
并把 Docker 构建、界面细节与验收文档补齐。

### 修正（数据正确性）

- **导入保真**：此前 `insertBatchItem` 无条件用台站呼号覆盖每条 QSO 的
  `station_callsign`，`MY_GRIDSQUARE` 也从不读取 —— 一份含 `N0CALL/5` 操作记录的真实日志，
  导入后 8 条 `/5` 通联全被并进本台呼号，LoTW 会按错证书签名、导出的 ADIF 也不再是原始记录。
  现在：`STATION_CALLSIGN` / `MY_GRIDSQUARE` **逐条保留**，导入界面给的默认值**只补空**。
- **台站 DXCC**：建台 / 改台时只回填国家名，`station.dxcc` 一直为空；现在按完整呼号
  （含 `/5` 等后缀）解析出 DXCC 编号一并落库。
- **安装向导自检**：数据库检查写死 `SELECT VERSION()`，H2（dev / 单机）会报
  `Function "version" not found` 并被标成**阻塞项**，好库也过不了自检；改为读 JDBC 元数据 +
  `SELECT 1` 探活，MySQL / H2 一致。

### 界面

- 侧栏版本号旁的呼号改为**当前日志簿的台站呼号**（此前写死 `N0CALL`）。
- 新增 SVG favicon（`frontend/public/favicon.svg`），登录页不再 404。
- **手机竖屏适配**：390px 宽度下顶栏不再溢出（窄屏收起日志簿下拉、标题省略号），
  个人中心五个 tab 改为横向滚动、网格子项允许收缩；11 个页面实测无横向滚动条。
- `npm run preview` 恢复使用 `vite.config.js` 的 8088 端口（此前脚本参数覆盖成 4173，
  与文档 / Docker 入口不一致）。

### 部署

- 后端 / 前端 Dockerfile 支持可选构建参数 `MAVEN_MIRROR` / `NPM_REGISTRY`
  （compose 从 `.env` 读取，默认留空走官方源），国内网络下 `docker compose build`
  不再卡在 Maven Central。
- `.env.example` 补充这两个变量与说明。

### 测试与文档

- 新增 `ImportFidelityTest`：导入保真（`/5` 呼号、`MY_GRIDSQUARE`、默认值只补空）与台站 DXCC。
- 新增 `tools/e2e_full.py`（API 全链路验收，120 项断言）、
  `tools/ui_check.js`（13 个页面巡检 + 截图）、`tools/ui_flow.js`（表单登录 / 公开确认 / 404）。
- 新增 `docs/11-测试报告.md`：环境、用例矩阵、真实数据结果、性能与已知边界。
- README 重写功能与界面截图章节；README.en 同步到 1.14 的模型与能力。

### 兼容性

- **无数据库结构变更**，老库升级不需要手工迁移。
- 导入行为变化只影响「文件里写了 `STATION_CALLSIGN` / `MY_GRIDSQUARE`」的记录：
  以前被台站值覆盖，现在保留文件值；文件没写的记录仍回落到台站，与之前一致。

## [1.13.0] - 2026-11-07

一句话：**日志簿改成一个台站一本，LoTW 上升为账号级** —— 呼号只是簿上的标签，
不再限制一本；LoTW 一次覆盖账号下全部日志簿，按每条通联的台站呼号自动选证书。

### 模型

- **一个台站一本日志簿**（V19）：`logbook.station_id` 改为唯一，`logbook.callsign`
  允许重复。建台站时自动建簿（名字取台站名），不再按呼号合并多台站。
- 历史数据随迁移自动重排：没有簿的台站各建一本，`qso.logbook_id` 重指到其台站
  对应的簿，`qsl_card` 跟着 QSO 走，成员与 `qso_count` 一并重算。旧簿保留不删。
- Wavelog 兼容：`station_profile_id` 与日志簿严格 1:1。

### LoTW

- 上传 / 导出 tq8 / 状态查询全部改为**账号级**，不再要求选日志簿；`logbookId`
  仅作兼容参数保留，传了也忽略。
- 按 `qso.station_callsign` 分组，每组用精确匹配的证书签名；缺证书的组只失败本组。
- 回写只改 `lotw_sent/ lotw_rcvd / confirmed_at / confirm_source`，不动纸质卡状态。

### 统计

- 统计页增加「全局 / 按日志簿」切换，选择会记住；无通联时显示空状态。

### 交付数据

- 新增 `示例数据包/`：合并老系统 MySQL 转储与本机 QLog 主库，
  11 个台站、11 本日志簿、839 条 QSO、196 条卡片往来账，可直接在安装向导里导入。

## [1.12.0] - 2026-11-07

一句话：**LoTW 多证书与确认语义修正** —— 证书呼号改取 LoTW 私有 OID、按台站呼号分组签名上传、
LoTW 确认不再冒充「纸质卡收到」；导入后自动回填 DXCC 地区；日志簿只填名字。

### 修正

- **证书呼号解析**：此前只读证书 Subject 的 CN，而 LoTW 把呼号放在私有 OID
  `1.3.6.1.4.1.12348.1.1`，CN 是持证人姓名，导致证书按姓名入库、上传时永远找不到对应证书。
  现在优先取该 OID（兼容 RFC2253 的 `#hex` DER 写法），CN 只在形如呼号时兜底。
- **多证书分组上传**：按每条 QSO 的 `station_callsign` 分组（为空时依次回退该 QSO 的台站、
  日志簿台站、账号唯一证书），每组用**精确匹配**的证书单独生成 tq8、单独上传。
  找不到证书的组只失败本组并报出呼号，不再借用别的证书冒签。HTTP 调用移出数据库事务。
- **LoTW 确认语义**：下载命中只写 `lotw_rcvd=Y`、`confirmed_at`、`confirm_source=LOTW`，
  **不再修改 `qsl_rcvd` / `qsl_rcvd_date`**——「纸质 QSL 收到」只由人工或纸质卡流程置位；
  卡片或 LoTW 任一确认即可视为「已确认」。匹配时增加我方呼号校验，非管理员不能跨用户命中。
- **超时**：前端上传/下载超时 60s → 300s，后端 HTTP 120s → 240s，界面提示预计耗时。

### 导入

- **导入后同步回填地区**：SQL 导入提交并完成呼号/所有者/计数自愈后，立即执行一次
  `subdivision` 回填（幂等，失败不影响导入），中国省级行政区与日本呼号区不再大片空白。
- 导入结果新增「地区回填 N 条」。

### 界面

- **日志簿只填名字**：新建/编辑去掉「所属台站」与「描述」，只留名称与可见性；
  后端在未传台站时自动取该账号的第一个台站，没有台站才提示先建台站。
- 日志簿列表不再展示台站/网格。
- LoTW 证书列表明确显示每张证书的呼号、有效期与最近上传状态，空列表提示「每个呼号单独导入一张证书」。
- 上传结果按呼号分组展示条数、成功数与错误；收发往来账切换 tab 时必定重新加载并区分「没有记录」与「加载失败」。

### 隐私

- 文档、代码注释、测试固定装置与工具脚本中的真实呼号、姓名、地址、邮箱统一替换为
  `N0CALL` / 示例地址 / `example.com`；LICENSE 版权人改为项目名。
- 例外：已发布的 Flyway `V14` / `V15` 迁移脚本含有历史示例注释，按「已发布迁移不得修改」
  的约定保留原样（改注释会改变 checksum，导致老库升级失败）。

## [1.11.0] - 2026-11-07

一句话：**首次安装向导重做** —— 环境自检、自定义管理员、账户模式询问（单管理员 / 多个操作员）、
1.8.0 数据包与老版本 mysqldump 直接导入，部署完即可用。

### 变更

- **向导五步**：环境检测 → 管理员 → 账户 → 数据 → DXCC。
  - 环境检测（`GET /api/setup/checks`）：数据库连通与版本、Flyway 迁移版本、服务端时区、
    数据目录剩余空间、对外访问地址是否仍是 localhost、初始化状态；数据库连不上是唯一阻塞项。
  - 管理员：用户名 / 密码 / 确认密码 / 昵称 / 邮箱，创建后自动登录进入下一步。
  - 账户模式：单选项「只需要这一个管理员账户」/「还要创建若干实际操作员账户」，
    选后者可动态增删操作员行（用户名 / 密码 / 昵称），提交到 `POST /api/setup/operators`。
    操作员是 `role=USER`，进不了系统管理，之后在「日志簿 → 成员」里分配 OPERATOR 权限。
  - 数据：选「导入 1.8.0 历史数据」或「全新开始（空库）」，导入不再是必经步骤。
- **支持老版本完整 mysqldump**：上传带 `CREATE TABLE` 的 mysqldump 时自动清洗，
  只保留 callsign / station / logbook / logbook_operator / qso / qsl_card / card_exchange /
  device / frequency_preset / user_address 的 INSERT，丢弃建表、锁表、`app_user`、`flyway`
  与审计表；导入前清空业务表，导入后把所有旧 `user_id` 统一挂到当前管理员，并按日志簿
  重建一行 OWNER 成员。mysqldump 默认写不带列名的 `INSERT INTO 表 VALUES`，导入时按它
  自己的 `CREATE TABLE` 补出列清单，新版本多出来的列交给默认值。
- **1.8.0 数据包仍原样支持**：识别到 `SET @admin` 的仅数据脚本走原路径，不做清洗。
- 导入接口返回格式（`mysql-dump` / `delivery-package`）、语句数与导入后 QSO 总数，
  向导直接显示，例如「导入完成（老版本 mysqldump，通联 842 条；补归属呼号 …）」。
- 密码仍走 RSA 加密传输；操作员批量创建逐条校验，单个失败不影响其余，失败原因回传界面。

### 兼容性

- 数据库结构不变，无新迁移脚本；旧库直接升级即可。
- 向导只在「没有用户或管理员仍用出厂密码」时出现；`.env` 配好 `GBQLOG_ADMIN_PASSWORD` 的部署不受影响。

## [1.10.0] - 2026-10-24

一句话：**DXCC 细分地区落地** —— `qso` 新增 `subdivision` / `subdivision_en` 两列，
中国 31 个省级行政区与日本 10 个呼号区按呼号派生入库，列表把地区**并入 DXCC 单元格**显示
（`中国 · 江西省` / `日本 · 关东`），ADIF / CSV 可导出；顺带修掉 `ChinaProvinces` 丢弃
`/数字` 后缀的老缺陷。
`state` 的语义与对外契约保持不变（唯一例外是下面 R4 那条，属修复的直接后果）。

### 变更

- **细化到「地区」而不是「实体」**：DXCC 实体（`country`）只说「哪个国家/地区」，
  中国大陆全境都算 `China`，日本的 10 个呼号区也只落成 `Japan`。
  本版在 `qso` 上新增两列派生字段，把粒度下沉一级：

  | 列 | 类型 | 可空 | 含义 |
  | --- | --- | --- | --- |
  | `subdivision` | `VARCHAR(64)` | 是 | 中文地区名，如 `江西省`、`关东` |
  | `subdivision_en` | `VARCHAR(64)` | 是 | 英文地区名，如 `Jiangxi`、`Kanto` |

  写入 QSO 时由呼号派生并落库（不依赖查询时实时解析），解析不出、未覆盖的实体、
  以及港澳台一律存 `NULL`（**不用空串、不写「未知」**）。本版不加索引 —— 没有按地区查询、
  也没有地区维度的统计。
- **中国 31 个省级行政区**：22 省 + 5 自治区 + 4 直辖市，规则仍走 `util/ChinaProvinces`
  （单一事实源，不复制一份到数据文件）。`BG5IOW` → `江西省` / `Jiangxi`。
- **跨区操作只回到「区」这一级（R4 纠正）**：`N0CALL/5`、`B4/N0CALL` 这类写法只说明
  「在 5 区 / 4 区发射」。一个区里有多个省（5 区 = 浙江/江西/福建，4 区 = 上海/山东/江苏），
  凭执照发号段（`N0CALL` 的 `G` 是黑龙江的段）硬指到某个省是错的 —— 上一版曾把
  `N0CALL/5` 判成「浙江省」，本次纠正为：
  - 操作区与执照区相同（`N0CALL/2`）→ 仍判到省（黑龙江省）；
  - 跨区操作（`N0CALL/5`、`B4/N0CALL`）→ 地区显示 **「5 区」/「4 区」**（英文 `Zone 5`）；
  - `/P`、`/M`、`/QRP` 等非纯数字后缀不影响判定；
  - `state`（ADIF STATE）**始终写执照所在省**，不写区标记。
  字段 `subdivision` 因此是「省」或「区」两种粒度，界面上都能直接读。
- **日本只到呼号区（1~9、0）**，不到都道府县，值就是区名本身（**不带区号**）：
  1 关东 / Kanto、2 东海 / Tokai、3 **关西** / Kansai、4 **中国地方** / Chugoku、5 四国 / Shikoku、
  6 **九州/冲绳** / Kyushu/Okinawa、7 东北 / Tohoku、8 北海道 / Hokkaido、9 北陆 / Hokuriku、
  0 信越 / Shinetsu。**解析规则与命名参考 TX-5DR（gitee.com/boybook/tx-5dr）**：
  4 区写「中国地方」（不能只写「中国」，会与国家名混淆），3 区按 TX-5DR 写「关西」，
  6 区把「九州」与「冲绳」并作一条；英文一律 ASCII（不写 `Kantō` / `Tōkai`），
  避免字体与搜索匹配问题。
  两条容易记错的规则按 JARL 口径落死：**0 区是信越（长野/新潟）、9 区是北陆（石川/福井/富山）**，
  **`7K`~`7N` 不论后面跟什么数字一律 1 区**；区号取呼号**第 3 位字符**
  （所以 `8J1ABC`、`8N1ABC`、`7J1ABC` 都是 1 区，不是「第一个数字」）。
  另外带 `/数字` 后缀时按操作地覆盖区号（`JA1ABC/3` → `关西`）。
  规则数据放在新增的 `backend/src/main/resources/dxcc/subdivisions.tsv`（DXCC 编号 +
  匹配式 + 中英名称 + 依据注释），加载方式与 `DxccEntityCodes` 一致；改规则需重启，不做热更新。
- **港澳台留空（不重复渲染）**：Hong Kong（321）/ Macao（152）/ Taiwan（386）本身就是 DXCC
  实体，地区再写一遍就会出现「中国香港 · 中国香港」。所以 `subdivision` 一律 `NULL`，
  `state` 仍按原双写口径存「中国香港 / 中国澳门 / 中国台湾」。
- **历史数据当天可见**：新增 `V18__qso_subdivision.sql`，先按 `state` 兜底回填中国行
  （`state` 命中 31 省中文全称或英文名，大小写不敏感）；`state` 是 2 字母码（`JX`）、
  为 `NULL`、或港澳台的行的留给第二次判定。其余由**启动幂等回填**补齐：
  `StartupInitializer` 在 `dxccService.reload()` 之后执行，开关
  `gbqlog.subdivision.backfill.enabled`（默认 `true`，环境变量
  `GBQLOG_SUBDIVISION_BACKFILL_ENABLED=false` 可关闭），500 行一批、单批独立事务，
  单次上限 `gbqlog.subdivision.backfill.max-rows`（默认 50000）。只处理
  `subdivision IS NULL`，第二次启动 `updated = 0`；单行解析失败只计入 `skipped`，
  **不阻断启动**；回填**不写 `updated_at`**（不污染业务时间戳）。
- **ADIF 导出加自定义字段**：追加 `<APP_GBQLOG_SUBDIVISION:n>中文值`（`江西省`、`关东`，沿用
  `APP_GBQLOG_` 前缀约定，第三方软件忽略未知 `APP_` 字段），**不写回 `STATE`** ——
  `STATE` 仍写 `qso.state`，口径与 1.9.2 完全一致。导入时只在自动判定为空时用文件里的
  `APP_GBQLOG_SUBDIVISION` 兜底，自动判定有值则以判定为准（不被文件覆盖）。
- **CSV 新增「地区」列**：在 `DXCC` 之后插入第 13 列 `SUBDIVISION`（中文值），
  24 列 → 25 列，其余列序不变，UTF-8 BOM 照旧。
- **界面：地区并入 DXCC 单元格，不加列**：QSO 列表的 DXCC 列在国名之后追加 ` · 地区`
  （中文界面取 `subdivision`，英文界面取 `subdivisionEn`），显示成 `China · 江西省` /
  `Japan · Kanto`；`subdivision` 为空时**回落显示 `state`**（美国州这类本版未覆盖的实体
  仍能看到 ADIF 原值），两者都为空则只显示国名、不追加分隔符。
  原来那段独立的 ` · {{ row.state }}` 拼接已并进这一处，所以不会再出现
  「中国 · 江西省 · 江西省」这类重复渲染；DXCC 列 `min-width` 由 150 调到 170，
  避免「中国 · 新疆维吾尔自治区」被截断。
  编辑抽屉顶部信息区补一行**只读**「地区」（不加输入控件、不改保存 payload，该字段刻意
  不提供手填入口）；公开 QSO 页在「DXCC」行之后加一行「地区」，空值显示 `—`。
  中英文案都已补（`qso.subdivision`）。
- **`state` 零变化**：语义、内容、ADIF `STATE`、Wavelog v1/v2 的 `state` 全部不动；
  中国的省在 `state` 与 `subdivision` 里同值（`江西省` 两边都是 `江西省`）。
  不清洗、不归一历史 `state`；编辑跨实体改呼号后 `state` 残留旧值的已知边界本版不处理。
- **边界：跨区操作推不出省**：`/5` 只带区号，省内具体位置不在呼号里，因此跨区呼号的
  地区只到「区」。这决定了同一行 `state`（执照省）与 `subdivision`（操作区）可能不同值，
  例如 `N0CALL/5` → `state=黑龙江省`、`subdivision=5 区`，是刻意设计、不是 bug。
  `subdivision` 仍是派生只读字段，不提供人工覆盖；回滚只能回退代码（没有开关），
  历史行不回改。
- **明确不做**：美国州、俄罗斯联邦主体（呼号推不出州，需 FCC ULS / ZIP 库，俄联邦主体还有
  飞地例外，另立项）；县（county）粒度与 `cnty` 字段的任何读写；`bySubdivision` 统计维度
  与仪表盘地区图表；QSO 列表按地区筛选（`QsoFilter` 不加参数）；Wavelog v1/v2 响应体扩展；
  `station` 表加地区、`subdivision` 手工编辑入口、规则文件在线热更新；
  南沙群岛（DXCC 247）纳入中国家族（会把它标成中国台湾）；其余页面（仪表盘、公开日志簿、
  地球视角）的地区展示。

### 接口

- `QsoView` 新增 `subdivision`、`subdivisionEn` 两个字段（只读派生值，`QsoRequest`
  **不接收**，body 里带同名键会被忽略）
- `GET /api/public/qso/{token}` 的响应新增 `subdivision` / `subdivisionEn`
- 新增 `POST /api/admin/subdivision/backfill`（`SYSTEM_ADMIN`，普通账号 403）：
  body 可选 `{"maxRows": n, "force": false}`（`force` 默认 `false` 只补 `NULL`；
  `true` 时按呼号重算非空行），返回 `{scanned, updated, skipped, elapsedMs}`，
  幂等可重跑
- ADIF 导出新增 `<APP_GBQLOG_SUBDIVISION>`；CSV 新增第 13 列 `SUBDIVISION`
- 新增配置 `gbqlog.subdivision.backfill.enabled` / `gbqlog.subdivision.backfill.max-rows`
- 错误码表不动：解析失败一律 fail-soft（记 `WARN`、返回空、不让 QSO 写入失败），
  业务异常仍是 HTTP 200 + `code≠200`

### 测试

- `mvn -o test`：**125 / 125 通过**（1.9.2 的 111 条一条未删，新增 14 条）：
  - `ChinaProvincesTest`（4 → 6 条）：31 省中英文逐条、分区+字母区间、`/数字` 与 `/P`、`/QRP` 组合、
    港澳台 `of()` 出实体名而 `ofTerritory()` 返回空；
  - `DxccSubdivisionsTest`（新，7 条）：1~0 十区、`0=信越 / 9=北陆` 分别断言、`7K`~`7N` 例外、
    取第 3 位（`8J1`/`8N1`/`7J1`）、`/数字` 覆盖、`JD1` 判空；
  - `SubdivisionIntegrationTest`（新，7 条）：写入落库（`BG5IOW` → 江西省、`N0CALL/5` → 5 区、`JA9ABC` → 北陆、港澳台留空）、
    ADIF 导入兜底与导出、CSV 第 13 列、管理端回填幂等、V18 的 state 兜底可重放。
- 门禁：前端 `npm run build` 通过；迁移只在 V18 新增，V1~V17 未改。

## [1.9.2] - 2026-10-24

一句话：**公开签收语义纠偏 + 历史数据订正 + 权限与链接收口**。
修掉 1.9.1 及更早版本「对方签收我寄出的卡」被写成「我收到了对方的卡」这条链路（含
V17 一次性订正历史脏数据），把导入/建站留下的孤儿日志簿改成平台自愈，
并让 API 令牌 scope、公开链接 TTL、生产密钥自检真正生效；同时恢复老版本
`callsignlink.update` 的呼号换绑能力。

### 变更

- **公开签收只落寄出卡（P0-1）**：`POST /api/public/qso/{token}/sign` 此前会把
  `qso.qsl_rcvd / qsl_rcvd_date / qsl_rcvd_via` 一并写成「已收到」，还把
  `direction='IN'` 的来卡置为 `SIGNED`——后者是状态机非法态，人工接口从来不允许。
  现在只写 `qso.signed_at`；卡片层面只动 `direction='OUT'` 的寄出卡
  （未 `SIGNED` 的寄出卡一律置 `SIGNED`，缺寄出时间则补上）。
  「我收到对方的卡」仍由 QSL 卡片页人工登记，两条路径互不牵连。
- **V17 数据订正**：新增 `V17__fix_public_sign_semantics.sql`，只订正「可强判定」的两类行——
  ① `direction='IN' AND status='SIGNED'` 退回 `RECEIVED`（与 V10 同口径，
  收到时间沿用原签收时间）；② 同时满足 `qsl_rcvd='Y'` + `signed_at` 非空 +
  存在 SIGNED 来卡 + 不存在 RECEIVED 来卡的 QSO，`qsl_rcvd` 回退 `N` 并清空日期/方式。
  被订正的行先落 `v17_sign_fix_backup`（可反向 UPDATE 还原），首句
  `DROP TABLE IF EXISTS` 保证可重放；H2 与 MySQL 8 双跑通过。
- **导入 / 建站自愈**：整库 SQL 交付脚本直接插表会留下两类残局——
  `logbook.callsign` 为空、`logbook_operator` 一行都没有，数据在库里但界面上谁都看不见。
  现在：
  - 建台站按呼号找簿，没有才建（`LogbookService.ensureForCallsign`），成员为空时
    用**呼号归属账号**补 OWNER；
  - ADIF / QLog 导入前走 `healForImport`：按台站补回 `callsign`、成员为空则补 OWNER；
  - 首次安装向导整段导入 SQL 后补呼号、补所有者、重算计数各一次；
  - 呼号查不到归属账号时**一条成员行都不写**，留在孤儿列表等管理员绑定——
    宁可显示成孤儿簿，也不写一个错的所有者（不回落到导入者）。
- **`qso_count` 按实际行数重算**：导入、绑定归属、整库 SQL 导入后统一用
  `COUNT(qso)` 覆盖写，不再「加 imported 条」，重复导入与历史漂移一次纠回。
- **导入单事务**：ADIF 导入（含建簿、补成员、回写计数）在同一个事务里，
  中途失败整批回滚，不再出现「前 N 条已提交、计数永久漂移」。
  配套新增仅测试用的故障注入 `gbqlog.import.fail-after=N`（生产默认 0 = 关闭，
  不要写进配置文件）。
- **导入参数填错不再报「服务器内部错误」**：`txPower` 这类数字参数传了非数字（例如
  「100W」）时，以前被兜底成 `code=500 服务器内部错误：MethodArgumentTypeMismatchException`，
  用户既不知道错在哪也以为是服务挂了。现在框架级参数错误（类型不匹配 / 缺必填参数 /
  媒体类型不支持 / 方法不支持）返回真实 4xx 并点名参数与原值：
  `参数 txPower 的值「100W」格式不正确，应为数字`。导入弹窗的「功率 (W)」同时改成数字输入框，
  从源头避免多打单位。
- **API 令牌 scope 真正生效（P0-3）**：`api_token.scopes` 以前只存不判，只读令牌照样能删
  QSO。现在 `AuthUser` 增独立 `scopes` 字段（不塞进 `role`），`JwtAuthFilter`
  按 HTTP 方法统一拦一次写操作：只读令牌执行写操作返回
  **HTTP 403 + `{"code":403,"message":"该 API 令牌只有读取权限，不能执行写操作"}`**；
  Bearer 会话优先、不受 scope 约束；Wavelog 兼容层、登录与公开路径豁免。
  存量令牌 `scopes` 为 NULL/空串按**只读**处理（建表即 `NOT NULL DEFAULT 'qso:write'`，
  空值只可能来自历史数据或人工改库，来源不明就按最弱权限），启动时只打一条 WARN。
- **公开链接令牌 v2 + TTL（P0-4）**：令牌由 `base64url("<qsoId>.<hmac>")` 改为
  `base64url("v2.<qsoId>.<签发秒>.<hmac>")`，默认 30 天有效
  （`GBQLOG_QSO_TOKEN_TTL_SECONDS`）。先验签再信时间戳，改 qsoId / 改时间戳一律 400，
  超期提示「链接已过期，请向对方索取新的链接」。
  旧格式 v1 不带时间因子、永久有效，只有显式配置 `GBQLOG_QSO_TOKEN_LEGACY_SECRET`
  （且 `GBQLOG_QSO_TOKEN_LEGACY_ENABLED` 未关闭）时才用**旧密钥**验签，
  未配置即视为停用——升级不会默默保留一条永久后门。
- **生产默认密钥 fail-fast（P0-4）**：`profile=prod` 且 `gbqlog.qso-token-secret` 仍是
  仓库默认值 / `change-me` / 空 / compose 示例值时，启动直接抛
  `FAIL-FAST: 生产环境（profile=prod）仍在使用默认的 gbqlog.qso-token-secret…`，
  进程以非 0 退出，不允许带着公开密钥对外签发公开链接。
- **DXCC 前缀库缺则补（P1-8）**：`DxccService.reload()` 由「仅空表才导入」改为
  「缺则补、多则不删」——解析内置 `cty.txt` 后做差集插入，幂等可重复执行；
  离线环境也能把 `dxcc_prefix` 补到 2.3 万条以上。
- **公开链接由后端拼（P1-9）**：`GET /api/logbooks` 新增 `publicUrl`（由
  `gbqlog.public-base-url` 拼好，容器/内网部署下不会复制出 localhost）；前端删掉
  `location.origin` 兜底，字段缺失时按钮置灰并提示。同一接口新增 `operatorCount`，
  管理端一眼看出「有数据但没有成员」的孤儿簿。
- **公开页 401 不跳登录（P1-6）**：已登录且 access token 过期时打开公开确认/签收页，
  不再被踢到 `/login`，签名表单照常可提交。
- **导出不再假成功（P1-7）**：`downloadFile` 改走统一请求层，按 `content-type` 识别后端
  返回的错误 JSON；失败时提示错误、不落盘，401 续期后重试一次。
- **错误文案显示后端原文（P1-11）**：公开页统一按
  `e.message → response.data.message → 默认文案` 取文案，呼号不匹配时显示
  「呼号与记录不匹配」，且只弹一条 toast。
- **呼号所有权转移（P1-10，老版本 `callsignlink.update` 回归）**：一个事务里
  ① 改 `callsign.user_id`；② 该呼号下所有台站 `owner_user_id` 改到新账号；
  ③ `logbook_operator` 新账号 OWNER、原账号**若原本是 OWNER** 降为 OPERATOR
  （成员行与令牌都不删）；④ 写审计 `CALLSIGN_TRANSFER`。
  旧账号的令牌与成员行都保留：原账号降为 `OPERATOR`，仍可读写，管理类操作按
  `requireManage` 拒绝（`code=403`）。要彻底收回权限需移除成员或停用账号。

### 接口

- 新增 `PUT /api/callsigns/{id}/transfer`（`SYSTEM_ADMIN`）：`{userId}`，
  不能转给自己、目标账号须 `ACTIVE`
- 新增 `GET /api/admin/logbooks/orphans`（`SYSTEM_ADMIN`）：成员表为空但确有 QSO 的日志簿，
  含 `qsoCount`（实际行数）与 `declaredQsoCount`（`logbook.qso_count` 旧值）
- 新增 `POST /api/admin/logbooks/{id}/owner`（`SYSTEM_ADMIN`）：`{userId}` 写成 OWNER，
  并按实际行数重算计数
- `GET /api/logbooks` 新增返回字段 `publicUrl`、`operatorCount`
- 新审计动作：`CALLSIGN_TRANSFER`、`LOGBOOK_OWNER_BIND`、`LOGBOOK_OWNER_HEAL`、
  `LOGBOOK_CALLSIGN_BACKFILL`

### 测试

- `mvn -o test`（JDK 21）：**104 / 104 通过**（开工基线 87 条 + 本次新增 17 条，
  既有用例一条未删；记录见 `docs/workflow/03-execution.md`）。新增覆盖：公开签收语义、
  V17 订正与备份表、令牌 v2/TTL/篡改、prod 默认密钥 fail-fast、令牌 scope、
  导入自愈、导入原子性、孤儿簿管理端、呼号转移、DXCC 补齐。
- 前端 `npm run build` 随 AC-16 收尾门禁验证（本次未改构建配置）。
- 新增 `docker/docker-compose.8092.yml` + `docker/.env.8092.example`：独立 compose 项目
  `gbqlog-8092`、库 `gbqlog_8092`、前端端口 8092、镜像 tag `1.9.2-rc`，
  用于真机验收，不占用也不改动 8088 / 8090 / 8091。

## [1.9.1] - 2026-10-23

三件事：**确认通联与卡片签收拆成两个独立链接**、**发送链接放进本系统**
（QSO 列表二维码弹窗 + QSL 卡片管理）、**SMTP 邮件可配置**
（系统管理界面或 docker 环境变量）。

### 变更

- **公开页一拆为二**：此前一个链接塞了三个表单。现在
  - 确认链接 `/public/qso/{token}`：只有**通联确认**（+「索取通信地址」，
    它不改通联状态）；
  - 签收链接 `/public/qso/{token}/card`：只有**卡片签收**；
  - 两页互相提供跳转入口。旧的三合一链接**保持有效**（打开落到确认页），
    老版本印出去的 `/public/sign/{token}` 二维码直接进签收页。
- **发送链接进本系统**：
  - QSO 列表的二维码弹窗同时显示两个链接，可复制，也可填对方邮箱
    直接发送「确认链接」或「签收链接」；
  - QSL 卡片管理在卡片**已寄出**后出现「发签收链接」按钮
    （对方邮箱自动带入 QSO 上记过的邮箱，可加附言）；
  - 链接一律由后端用 `GBQLOG_PUBLIC_URL` 拼完整地址，避免复制出 localhost；
    同一条通联同一类链接一小时最多发 6 封，审计记 `QSO_LINK_SEND`。
- **SMTP 邮件可配置**：优先级为「系统管理 → SMTP 邮件」（存 `app_setting`，
  改完即生效，含**发送测试邮件**）→ 环境变量
  `GBQLOG_SMTP_HOST / PORT / USERNAME / PASSWORD / FROM / SSL`
  （docker-compose 已透传）→ 都没配则视为未开通邮件：
  验证码退回日志打印，发链接 / 索取地址返回 503 并给出配置指引。
  密码在管理界面只显示「已设置」，绝不回明文。

### 接口

- `GET /api/qso/{id}/public-links`、`POST /api/qso/{id}/send-link`
- `GET/PUT /api/admin/mail-settings`、`POST /api/admin/mail-settings/test`
- 新审计动作：`QSO_LINK_SEND`、`MAIL_SETTINGS_SAVE`、`MAIL_SETTINGS_TEST`

### 测试

- `mvn -o test`（JDK 21）：**87 / 87 通过**，新增 `QsoLinkFlowTest`
  （链接拼装、SMTP 未配置 503 / 坏配置 500、密码不回显、配置清除）。

## [1.9.0] - 2026-10-23

五件事：**一个呼号一本日志簿**（前后缀改挂台站）、**下线呼号审批**、
**导入 QSO 时可指定台站与设备**、**旗帜从 emoji 换成 SVG**、
**审计补齐**。含 Flyway V14 / V15 / V16 迁移，升级前请先备份数据库。

### 变更

- **日志簿按执照呼号本体归一**：日志簿不再跟着台站建。台站改为存
  「执照呼号本体 + 前缀 + 后缀」，实际使用的完整呼号（`N0CALL/5`）由这三者派生；
  一个呼号本体只对应一本日志簿（唯一索引 `uk_logbook_callsign`），
  建台站时自动复用已有的一本，没有才新建。
  单呼号独立使用时日志簿名就是呼号本体，不再带前后缀。
  配套迁移 V14：把历史多本（按本体）合成保留 `id` 最小的那本，
  QSO / QSL 卡 / 日志簿成员一并迁过去。
- **呼叫号表只收本体**：配套迁移 V15，清理 `callsign` 表里 `N0CALL/5`
  这类带后缀的历史行——先把挂在上面的台站改指本体行，再删重复的，
  本体不存在的直接改名。新校验规则收紧为 `[A-Z0-9]{3,20}`。
- **下线呼号审批**：系统管理员就是这个呼号的所有者，事先配置即可。
  删除 `CallsignApplication` 实体 / Mapper / 审批端点与 `callsign_application` 表；
  改为 `POST /api/callsigns`（`SYSTEM_ADMIN`）直接登记、`DELETE /{id}` 注销。
  管理端「待审核呼号」改为「已配置呼号」。

### 新增

- **导入时可指定台站与设备**：ADIF / QLog 导入新增
  `stationId / deviceId / stationCallsign / operatorCallsign / antenna / txPower`；
  文件里已有取值的不覆盖，缺失的才由这些默认值补齐。
  导入抽屉补六个字段，打开时懒加载台站与设备列表——
  历史 ADIF 里通常没有 `<station_callsign>`、`<my_rig>`，现在可以一次性补上。
- **`flagIso2` 字段**：`QsoView` 除 `flag` 外再给一个 ISO 3166-1 二字码，
  前端直接拿它渲染旗帜。

### 修复

- **旗帜不再是字母方块**：Windows 的 Segoe UI Emoji 不渲染「区域指示符号对」，
  `🇨🇳` 会退化成 `CN` 两个字母方块，看上去像旗帜没生效。
  前端改用 `flag-icon-css` 的 SVG（按 `flagIso2` 取），实测 20 行列表 20 面旗且无退化。
  台湾地区与南海诸岛（黄岩岛等）归五星红旗，港澳用区旗。
  统计页国家柱图由 canvas 绘制放不了 SVG，改为只显示国家名。
- **日志簿计数重算**（V16）：`logbook.qso_count` 是冗余计数，只有应用写入 QSO
  时才会递增，两条路径会绕过它——V14 合并日志簿（保留的那本只留自己的旧计数）、
  向导整段导入 SQL（直接插表）。在线库出现过「列表写 4 条、点进去 51 条」。
  V16 按 `qso` 实际行数统一重算；向导导入 SQL 后也会重算一遍。
- **审计补齐**：写操作全量扫描后补上 `QSL_DELETE`、`CARD_EXCHANGE_SAVE`、
  `TOKEN_CREATE`、`TOKEN_DELETE`、`ADDRESS_UPDATE`、`SETTING_UPDATE`，
  以及上一版的 `DEVICE_CREATE/UPDATE/DELETE`、`FREQUENCY_CREATE/UPDATE/DELETE`、
  `QSO_IMPORT`。新增 `AuditCoverageIntegrationTest`：走真实 HTTP 触发后
  直接查 `audit_log` 断言，防止以后再漏写。

### 测试

- `mvn -o test`：**85 / 85 通过**。
- 远端 8091 校验实例实跑：V14 → V15 迁移通过，`callsign` 表收敛为 5 行纯本体；
  浏览器实测导入抽屉六字段齐全、资源页台站表单含「执照呼号 / 前缀 / 后缀」
  并实时预览 `本台站实际使用呼号：N0CALL/5 日志簿：N0CALL`。

## [1.8.0] - 2026-10-22

三件事：**首次安装向导**、**老库用户不再保留**（数据统一挂到现有管理员）、
**地球视角修复**（历史通联全部回填坐标，842/842 可画弧线）。

### 新增

- **首次安装向导 `/setup`**：全新空库（未配 `GBQLOG_ADMIN_PASSWORD`）启动后
  浏览器自动进入三步引导——①创建管理员（接管内置默认账号，返回登录态）；
  ②可选上传「仅数据」SQL 导入历史（后端独立连接 `allowMultiQueries=true`
  整段执行，仅支持 MySQL，含 `USE`/`DELIMITER`/建库/授权语句直接打回，上限 64MB）；
  ③核对 DXCC 前缀库并可手动检查更新。配套接口：
  `GET /api/setup/status`（免认证）、`POST /api/setup/initialize`（免认证、
  初始化后拒绝）、`POST /api/setup/import-sql`（`SYSTEM_ADMIN`）。
  判定口径：没有用户、或管理员仍是出厂默认密码 `admin123` 才算未初始化，
  用环境变量配好密码的部署不会弹出向导。
- 前端路由守卫：未初始化时任何页面都先跳 `/setup`，初始化后向导页跳回 `/login`。

### 变更

- **老库用户不再保留**：数据转换（迁移指南 A2 与配套工具 `generate.py`）不再导入
  `app_user`，呼号/台站/日志簿/通联/卡片往来统一挂到目标库现有系统管理员
  （脚本内 `SET @admin := ...` 动态解析），只保留主账号的 QSL 通讯地址。
  老密码摘要、多账号结构从此不再进入新库。
- **日志簿归一**：数据转换不再一台一簿，只建一本「N0CALL 主日志簿」，
  每条通联仍保留原台站，按台站筛选不受影响。
- **台站呼号**：示例大学、江西示例城市示例湿地公园 Wetland Reserve 固定为
  `N0CALL/5`，其余台站 `N0CALL`。
- **坐标回填**：数据转换给每条 QSO 写入 `my_grid/my_lat/my_lon`（台站）与
  `lat/lon`（对方网格梅登海德换算，缺网格退 DXCC 实体质心）；缺坐标的台站
  也按网格补齐。ADIF/QLog 导入与手工新增 QSO 同样支持「只填网格自动换算坐标」，
  地球视角不再出现「还没有带坐标的通联记录」。

### 数据包

- `GBQlog-1.8.0-数据`：842 条 QSO **100% 有坐标**（网格 489 + 实体质心 353）、
  单一日志簿、台站 10 个全部有经纬度；附更新的 `generate.py / compare.py` 与
  `dxcc_entity_latlon.tsv`。1.7.0 数据包作废，以本包为准。

## [1.7.0] - 2026-10-22

四件事：QLog 桌面版的日志库可以直接导入、新增 QSO 的关键字段改为必填、
港澳旗与南海实体译名按国内口径对齐、**下线「直连老库迁移」**（迁移改为数据库导入）。

### 新增

- **QLog 导入**：`POST /api/logbooks/{id}/qlog/import`，上传 QLog 的 `qlog.db`
  （SQLite）即可导入 `contacts` 表。后端只做「SQLite 行 → ADIF 文本」的翻译，
  随后走与 ADIF 导入完全相同的通道，因此去重口径、DXCC 补全、台站归属、
  失败提示都一致。文件落临时目录只读打开，读完即删，不碰 QLog 安装目录。
  时间统一换算成 UTC（`2023-12-28T22:20+08:00` → `20231228 142000`），
  `operator` 落到 QSO 的操作呼号，`my_rig` 落到本台设备。
- `docs/10-QLog导入.md`：字段映射表与常见问题。

### 变更

- 新增/编辑 QSO 时**频率、波段、功率、我方 RST、对方 RST、设备**改为必填；
  后端同时对频率、功率、双方 RST 做非空校验（波段仍允许由频率推导）。
  编辑抽屉补全了设备、QTH、姓名、IOTA/SOTA/POTA 等字段的回填。
- 国旗：**中国香港 🇭🇰、中国澳门 🇲🇴** 改用各自区旗；**中国台湾**与南海诸岛
  继续用五星红旗，任何情况下不出现台湾地区旗帜。
- 南海实体改用中文正名与中文别名：**黄岩岛**（cty.dat 的 `Scarborough Reef`）、
  **南沙群岛**（`Spratly Is`）、**东沙群岛**（`Pratas I`），DXCC 编号 506 / 247 / 505
  保持不变；中文名与英文名都能查到编号。
- 上传体积上限 30MB → 200MB（QLog 库自带 POTA/IOTA/DXCC 目录表，正常 40~80MB）。
- 访问不存在的接口改为返回 **HTTP 404** + `{"code":404,"message":"接口不存在：GET /api/..."}`；
  之前被兜底成 HTTP 200 + `code:500`，接口下线或路径拼错时会被误判成服务端故障。

### 移除

- **删除「直连老版本 MySQL 库迁移」整套功能**：`MigrationController`（`/api/admin/migration/*`
  的 `stations` / `old-db` / `runs`）、`MigrationService`、`MigrationDtos`、`MigrationRun`
  实体与 Mapper、`LegacyStationCallsign`，以及「系统管理 → 旧库迁移」整个页签。
  该功能要求后端能直连老库 JDBC 地址（Docker 下 `localhost` 指容器自己、需额外开网络和
  只读账号），且把老库表结构硬编码在代码里，报错只有驱动的英文原文。改为两条更可控的路径：
  **数据库导入**（离线 SQL，可复核、可回滚，见 `docs/03-迁移指南.md`）与
  **QLog 导入**（界面直接上传 `qlog.db`，见 `docs/10-QLog导入.md`）。
  迁移历史表由 `V13__drop_migration_run.sql` 删除。
- 相应地删除 `LegacyMigrationRehearsalTest`、`MigrationServiceUrlTest`、
  `LegacyStationCallsignTest` 与 `docs/07-迁移演练报告.md`。

### 修复

- 编辑既有 QSO 时设备等字段没有回填，保存会把原有设备清空。
- **CORS 被拒时后端不留任何痕迹**：Spring 只回一行 `Invalid CORS request`，日志空白，
  前端只显示「Request failed with status code 403」，看不出是部署参数问题。
  新增 `CorsRejectLogger`：发现「带 Origin 但不在白名单」时打一条 WARN，
  写明来源、接口和当前允许列表，并指出该改 `GBQLOG_CORS_ORIGINS` 还是 `GBQLOG_PUBLIC_URL`；
  同一来源只记一次。白名单判定统一收拢到 `CorsOrigins`（`SecurityConfig` 与日志共用一份规则），
  新增 `CorsOriginsTest`（5 项）。

## [1.6.1] - 2026-10-22

修复「读取老库台站」失败时只抛驱动原文、看不出该改哪里的问题。

### 修复

- `MigrationService` 新增 `explainJdbc()`：把 `Communications link failure` /
  `Access denied` / `Unknown database` / `Public Key Retrieval` / 地址格式错误
  翻译成可照做的中文提示，并带上目标 `host:port/db`（账号密码不出现在提示里）。
  迁移失败记录（`migration_run.message`）同样写入翻译后的内容。
- 迁移表单的 JDBC 占位符由 `127.0.0.1` 改为 `mysql:3306`，并加说明：
  地址是从**后端容器**出发连的，Docker 里 `localhost` 指容器自己。
- `docs/03-迁移指南.md` 增加「地址怎么填」对照表与三种常见报错的处理。

背景：Docker 部署下操作者填 `jdbc:mysql://192.168.x.x:3306/hamlogbook`，
但 MySQL 容器没有映射端口，宿主机 3306 不通，于是只看到驱动的原始报文。

## [1.6.0] - 2026-10-22

对着老版本源码做了一轮**功能覆盖核对**（见 `docs/09-功能覆盖核对.md`），
补齐三处老版本有、新版本缺的能力；同时清掉仓库里的敏感信息。

### 新增

- **公开日志簿**（`/public/log`、`/public/log/:id`）：访客免登录浏览通联列表。
  对应老版本首页的 `log/getListPublic`。只有 `visibility = PUBLIC` 的日志簿出现，
  默认仍是私有；响应字段走白名单（呼号/时间/波段/模式/RST/网格/确认状态），
  **不含**邮箱、备注、地址、精确经纬度；`size` 封顶 200。日志簿页新增「公开链接」按钮。
- **索取通信地址**（`POST /api/public/qso/{token}/address-mail`）：老版本
  `getAddressEmail` 的等价能力，但改为绑定 QSO 令牌 + 邮箱校验 + 每小时 3 次限流，
  内容取 `station.address`（未填退回 `station.qth`）；SMTP 未配置时返回 503
  明确告知，不假装成功。公开确认页因此多了第 ③ 区块。
- **管理员只读查看用户地址**（`GET /api/admin/users/{id}/address`）：
  老版本有独立的「用户地址管理」页；新版本地址归本人维护，管理端只保留只读查看
  （含名下台站地址），用于寄卡核对。管理页用户行新增「地址」按钮。

### 安全与仓库卫生

- `tools/wavelog_e2e.py`、`tools/smoke_e2e.py`、`tools/lotw_check.py`：
  **删除硬编码的管理员密码与真机 IP**，改为命令行参数或 `GBQLOG_PASSWORD` 环境变量，
  密码无默认值，缺了直接报错退出。
- `tools/legacy_sample.sql`：去掉真实姓名、学校/宿舍地址，台站改名为「A 市固定台」
  「B 市固定台」，账号改为 `bd7xyz` / 示例用户；`LegacyMigrationRehearsalTest` 同步更新。
- `docs/07`、`docs/08`：内网测试机地址统一写成 `192.168.x.x`。

### 其它

- 新增 `docs/09-功能覆盖核对.md`：按 Controller / Vue 页面逐项列「已实现 / 已补齐 /
  形态改变 / 主动放弃」，并说明导出格式（CSV 替代 Excel）、地址归属、缓存方案三处变化。
- `PublicLogApiTest`：覆盖私有不可见、公开可分页、字段白名单、筛选、分页上限、
  索取地址的令牌/邮箱/SMTP 三种边界。

## [1.5.0] - 2026-10-22

新增**三维地球视角**：把通联日志画成从本台站射向世界各地的光束。

### 新增

- **地球视角页**（`/globe`，侧栏「地球视角」）。一条 QSO 一道弧线，颜色按波段，
  带上沿弧线跑动的脉冲形成"通信流向"；本台站是橙色光点并向外扩散光环。
  拖动旋转（带惯性）、滚轮缩放、悬停出卡片（呼号 / 实体 / 波段 / 模式 / UTC 时间 / 确认状态）。
- **右侧 DXCC 桌面**：已通联 DXCC、已确认 DXCC、已通联呼号、待确认 QSO 四个数，
  可切「总体 / 波段 / 模式」，切到后两者时给出该维度下各档的 DXCC 分解（带条形图）。
  数字全部跟着筛选实时变，不是写死的总数。
- **底部筛选**：数量（最近 500/2000/5000/全部）、台站、波段、模式、只看已确认、
  显示通联网络、自动旋转。波段/模式/确认是浏览器端过滤，改一次不必再请求后端。
- **`GET /api/stats/globe`**：地球专用数据源。与已有的 `/stats/geo` 不同，它**不聚合**——
  按呼号聚合后就看不出通了多少次、也分不出波段与时间。返回逐条 QSO 的坐标与状态、
  台站起点、波段/模式分布；坐标缺失的记录计入 `total` 但不画点。
- **离线地球贴图**：用 Natural Earth 110m 陆地轮廓（公有领域，压成 66 KB 的
  `[lon,lat,...]` 扁平数组）在浏览器里用 Canvas 现画一张等矩圆柱投影贴图，
  **不依赖任何外部图片或 CDN**，断网 / 内网部署同样可用。
- `tools/globe_demo.adi`：40 条覆盖全球的演示记录，导入后可以直观检查地球渲染
  （注意会污染真实日志簿，验证完请删掉）。

### 实现上的取舍

- **弧线用三角形带，不用 `LineSegments`**。WebGL 的线宽在绝大多数驱动上被锁死 1px，
  做不出参考图那种有厚度的光束。改成沿「切线 × 径向」撑开的带子，
  宽度由着色器按屏幕像素换算，缩放时粗细保持一致。
- **地球用自写 ShaderMaterial，不用现成材质**：半球光照 + 菲涅尔边缘光，
  再套一层加色混合的大气层，才能出来"大陆偏灰、海洋压暗、边缘一圈蓝"的效果。
- **弧线数量随筛选走**：条数越多分段越少（>1500 条时 12 段），避免几千条时顶点数爆炸。
- three.js 只在这一个路由按需加载（570 KB / gzip 156 KB），不影响其他页面首屏。

### 修复

- 地球页初始朝向：数据是异步来的，挂载时台站数组还是空的，`flyTo` 被跳过，
  结果永远停在大西洋。改为台站到位后再转一次。

## [1.4.0] - 2026-10-22

本轮主角是 **Wavelog 兼容 API**：让 WLGate、WSJT-X 插件、N1MM 这些按 Wavelog 写的客户端
把地址换成本站就能用，不改一行代码。顺带清了重复造的轮子、把 DXCC 口径按 ARRL 规则掰正。

### 新增

- **Wavelog 兼容 API v1**（`/index.php/api`，别名 `/wavelog/api`）。逐字复刻路径、字段名与
  状态码，**不使用**项目自己的 `{code,message}` 信封：
  - `POST /qso` → 201 `{"status":"created","type":"adif","string":"","adif_count":N,"adif_errors":0,"messages":[...]}`
  - `POST /get_contacts_adif` → `{"status":"successful","lastfetchedid":N,"exported_qsos":N,"adif":"..."}`，
    支持 `station_id` 数组、`limit`、`band`、`output_format=json` + `fields` 裁剪
  - `GET /station_info/{key}`（裸数组）、`GET /statistics/{key}`（201，`Today` 大写）
  - `POST /logbook_check_callsign`、`/logbook_check_grid`（201，`Found`/`Worked`/`Confirmed`）
  - `/version`、`/check_auth/{key}`、`/radio`（CAT 心跳，只应答不落库）、`/lookup`
- **Wavelog 兼容 API v2**（`/index.php/api/v2`、`/api/v2`）：`{data}` / `{error:{code,message}}`
  信封 + 分页 meta（`page/per_page/count/total/total_pages/has_more`）。
  资源：`GET /status`、`GET /qso`（`format=json|adif`、`since_id` 增量）、`GET /qso/{id}`、
  `POST /qso`、`DELETE /qso/{id}`。`PUT`/`PATCH` 明确返回 405，不静默丢弃修改。
- **一把密钥两版通用**。复用既有 `api_token` 表（SHA-256 哈希）作为密钥存储，不新建 `api_key` 表；
  `authorize()` 的 0/1/2 等级与 Wavelog 对齐（`r` / `rw`），每次使用节流刷新 `last_used_at`。
  密钥可放在 JSON 体 `key`、`Authorization: Bearer`、`X-API-Key`、`X-API-Token` 任一位置。
- **请求体同时接受 JSON 与表单**（`WavelogBody`）。Wavelog 的 `API_Controller::_parse_request()`
  是「先读 `input->post()`，再退回裸 JSON」，官方服务器两种编码都收；
  而 `curl --data-urlencode`、PHP 网关、部分安卓记录 App 发的都是表单。
  只认 JSON 会造成「换回真 Wavelog 又能用」的兼容假象，且只报一句 400，很难查。
  表单里的 PHP 数组写法 `a[]=1&a[]=2` 与 `a[0]=1&a[1]=2` 都还原成 JSON 数组。
- **个人中心 → 接口令牌**改造：权限可选「读写（导入+导出）/ 只读（仅导出）」，并直接展示
  可复制的 Wavelog v1 / v2 / 别名地址（`GET /api/meta/wavelog-api`）。
- `logbook.public_slug`（`V11__wavelog_api.sql`）：建簿时生成 `lb` + ID + 4 位随机后缀，
  `logbook_check_callsign` / `logbook_check_grid` 靠它定位日志簿。
- **DXCC 前缀库自动更新**：`DxccUpdateService` 定时（每周一 04:30 UTC）以条件请求
  （`If-None-Match` / `If-Modified-Since`）拉取 AD1C 的 `cty.dat`，304 直接跳过；
  下载或解析失败保留旧数据只记状态。管理页新增「DXCC 数据」卡片：
  来源 URL、上次检查/更新时间、实体数、前缀数、「检查更新 / 强制重新下载」。
- **国旗展示**：`Flags` 按 DXCC 实体换算 emoji（两个区域指示符号拼 ISO 3166-1 二字码），
  完全离线、不引第三方图片接口。通联列表、统计的国家柱状图、台站接口都带旗帜。
  覆盖 `cty.dat` 的 346 个实体（含 `Sicily`→🇮🇹、`Shetland Islands`→🇬🇧、`Conway Reef`→🇫🇯
  这类「名字看不出来属国」的领地），仅 `Republic of Kosovo` 保持 🌐（无官方旗帜 emoji）。
- **DXCC 编号表**（`dxcc/entity-codes.csv`，346 行）。`cty.dat` 只给实体名，**不含 ARRL 编号**，
  但 ADIF 的 `DXCC` 字段必须是数字，否则 LoTW / N1MM 匹配不上。
  `DxccEntityCodes` 加载为内存 Map 并在 `reload()` 末尾 `backfillCodes()` 回填
  `dxcc_prefix.dxcc_code`；导出时 `qso.dxcc` 为空则以实体名兜底。
  查不到返回 `null` 而非 `0`，避免写坏 `DXCC=0` 的脏数据。
- 文档 `docs/08-Wavelog兼容API.md`：端点、请求/响应示例、密钥获取、WLGate / WSJT-X / N1MM
  配置、curl 自测、与 Wavelog 的差异清单、排查表。

### 变更

- **DXCC 中国口径按 ARRL 规则掰正**：中国大陆全境只有 `China 318` 一个实体。
  此前国内魔改 cty 文件把中国按省拆成 `JiangXi China` / `BeiJing China` 之类的伪实体，
  导致 DXCC 计数虚高、奖状统计失真。现在实体名归一为 `China`，省份另存 `qso.state`
  （ADIF 标准字段）。港澳台保持独立实体（`中国台湾` 386 / `中国香港` 321 / `中国澳门` 152）。
- **README / 部署文档**：新增 Wavelog 兼容接口一节，说明反向代理不要改写 `/index.php/api/` 前缀。
- **`frontend/nginx.conf` 显式反代 `/index.php/` 与 `/wavelog/`**。原来只靠 `location /` 的
  `try_files`，静态处理器对 POST 直接返回 405（页面还是 nginx 的默认错误页，极难看出原因），
  WLGate 的 `/radio` 心跳因此永远失败。顺手把 `client_max_body_size` 放到 64m。

### 修复

- **兼容接口的框架级错误曾被包成 HTTP 200**。全局异常处理器的约定是「200 + 响应体 code」
  （给自家前端用），但 Wavelog 客户端只看状态码：`PUT /index.php/api/qso` 本该 405，
  实际返回 200 + `code:500`，客户端会当成"修改已生效"。现在兼容路径
  （`/index.php/api`、`/wavelog/api`、`/api/v2`）按真实状态码返回 405/415/400/500，
  并给 Wavelog 形状的错误体（v1 用 `status+reason`，v2 用 `error.code`），其余接口行为不变。
- **`cty.dat` 主前缀带星号或小写后缀时整行漏解析**。正则只认纯大写主前缀，
  `*4U1V` / `3D2/c` / `3Y/b` / `JD/o` 这几行直接不匹配，还把它后面的别名行挂到了上一个实体
  （`4U1VIC` 被判成 Austria）。表现为强制更新后实体数从 346 掉到 313、前缀数从 7557 掉到 7351。
  修复：正则放宽 + 去掉主前缀里的 `*` + **未识别的「像表头」行必须清空 `current`**。
  重建后 `4U1VIC → Vienna Intl Ctr(2)`、`3D2CCC → Conway Reef(489)`、
  `3Y0J/B → Bouvet(24)`、`JD1ABC/O → Ogasawara(192)` 全部正确。
- **ADIF 缺 `<EOH>` 时整段被当表头丢弃**。第三方工具常只发裸记录（`<CALL:x>...<EOR>`），
  旧解析器一律丢进 header，接口返回 201 但 `adif_count=0`，客户端以为传成功了。
  现在无 `EOH` 时遇 `<EOR>` 把累积字段当成一条记录。
- **`cty.dat` 主前缀仅存大写导致后缀实体解析失败**。新增 `matchSuffixed()`，
  在最长前缀匹配之前先试 `BASE/后缀`（长度 ≤ 2），补上 Conway / Bouvet / Ogasawara
  这类「必须带 `/x` 才算该实体」的情况。
- **`cty.dat` 解析整批回滚**。唯一索引 `uk_dxcc_prefix` 只按前缀唯一，而去重键曾是
  「前缀 + 是否精确匹配」，同一前缀（如 `EF6` 与 `=EF6`）插两次触发约束冲突，
  整批事务回滚一半 —— 表现为「只装了 4690 条、`JA1ABC` 解析成 Unknown」。
  改为按纯前缀去重、精确匹配优先覆盖，并逐条捕获 `DuplicateKeyException` 跳过。
  修复后 23220 条前缀、`JA1ABC → Japan(138.38°E)`、`K1ABC → United States(-91.67°)`。
- **中国短呼号判不出省份**。原来假定「第二位是种类字母、分区号在 index 2」，
  `B1AA` 这类特设台呼号直接失效；改为「`B` 之后第一个数字即分区号」。
- 收拢重复工具方法：`upper` 曾在 6 个类里各有一份、`truncate` 三份、`nvl` 两份，
  统一到 `Texts`（空白判定直接用 Spring `StringUtils.hasText`）。
- 卡片签收语义修正：来卡收到即 `RECEIVED` 终态，`SIGNED` 只用于寄卡表示对方已签收；
  `qso.signed_at` 仅由寄卡写入（`V10__fix_card_sign_semantics.sql` 订正历史数据）。
  统计新增「寄出未签收 / 已签收 / 来卡已收 / 待收」四项口径。

## [1.3.0] - 2026-10-22

本轮重点是**把「老版本 → 新版本」迁移真正跑通并逐项核对**，顺带修掉三个会静默污染数据的问题。

### 新增

- **迁移时按台站自定义本台呼号**。老版本 `station` 表只有 `stationname / grid / location / note`，
  **没有呼号列**；`log.callsign` 是对方呼号。所以「这条 QSO 用哪个呼号发出去的」老库里根本没记。
  现改为由操作者按台站逐个指定：
  - 新增 `POST /api/admin/migration/stations`：只读扫描老库台站，返回老 ID / 台站名 / QTH / 网格 / 通联数；
  - `POST /api/admin/migration/old-db` 新增 `stationCallsigns`（`{"1":"N0CALL/5","2":"N0CALL"}`）；
  - 「系统管理 → 旧库迁移」新增「读取老库台站（只读）」按钮 + 每台站一行呼号输入框；
  - 迁移后的 QSO `station_callsign` / `operator_callsign` 跟随所属台站，并自动补 `callsign` 表记录；
  - **刻意不做任何推断**（不从 QTH 猜省份、不从网格算区号、不自动加 `/5`）。这类推断在跨区操作、
    集体台、特设台中几乎一定出错，而错误会随 QSO 进入 ADIF 与 LoTW 签名串；
  - 重跑可纠偏：改正某个台站的呼号后再次迁移，会同步更新该台站下已导入 QSO 的呼号并写进摘要。
- 新增 `tools/legacy_sample.sql`：按老版本实体类还原的样例库（11 张表、2 台站、7 通联），
  用于迁移演练；`password` 按老版本 `EncryptUtil` 的 SHA-256 填写。

### 修复

- **DXCC 经纬度东西半球镜像**。`cty.txt` 的经度是「西经为正」的写法（美国 `+91.67`、日本 `-138.38`），
  解析时漏了取负，导致日本被画到西经 138°、美国跑到东经 91°，统计地图整体镜像。
  新增 `V8__fix_dxcc_longitude_sign.sql` 一次性订正 `dxcc_prefix` 以及由 DXCC 自动带入的 `qso.lat/lon`
  （只处理与实体坐标完全一致的行，用户手工填的坐标不受影响）。
- **全盘统计的 DXCC 实体数永远是 0**。`StatService.allStats` 统计的是 `COUNT(DISTINCT dxcc)`，
  但 `qso.dxcc` 这个数字列从未被写入（实体解析只落 `country` / `cont` / `cqz` / `ituz`）。
  现统一按 `country` 去重（排除 `Unknown`），与单日志簿统计 `countDxcc` 同口径。
- **老库连接字符集**。操作者通常只填 `jdbc:mysql://host:3306/hamlogbook`，缺字符集参数时
  中文会被**双重编码**：界面看着正常，库里是 `C3A5C28D...` 这样的垃圾。
  现由 `MigrationService.ensureUtf8()` 统一补 `useUnicode=true&characterEncoding=UTF-8`；
  `tools/legacy_sample.sql` 也加了 `SET NAMES utf8mb4`。

### 测试

- 新增 `LegacyMigrationRehearsalTest`：用 H2 扮演老库，从 `tools/legacy_sample.sql`
  真跑一遍探测台站 → 按台站指定呼号 → 迁移 → 重跑幂等 → 改映射纠偏 → 试运行不落库，
  逐项断言呼号归属、北京时间 -8h、`mail`/`confirm`/`card` 落位、DXCC 坐标符号与统计口径。
- 新增 `LegacyStationCallsignTest`（6 例）与 `MigrationServiceUrlTest`（4 例），
  把「不推断呼号」「自动补 UTF-8」两条约束锁死。
- 全量单测/集成测试 **36 项通过**。

### 部署验证（Ubuntu 26.04 + Docker 29.1.3 + MySQL 8.4）

- 镜像构建、健康检查、迁移、老用户用老密码登录（首次登录自动升级 BCrypt）、ADIF/CSV 导出全部通过。

## [1.2.1] - 2026-10-18

修一个**时间基准不一致**导致的数据错误：审计日志、迁移记录、创建时间整体跑到未来 8 小时。

### 修复

- **时间被加了两次 8 小时**。约定是「库里存 UTC，前端按浏览器时区展示」，
  前端 `utcToLocal()` 也确实在加本地偏移；但后端除了 `StatService` 之外，
  所有取当前时间的地方都写的是 `LocalDateTime.now()` —— 取的是 JVM 时区
  （容器 `TZ=Asia/Shanghai`）。于是入库的是东八区时间，前端再按 UTC 转一次，
  本地 17:49 的操作在审计日志里显示成次日 01:49。
  - 新增 `util/Times.java` 作为唯一时间来源，`now()` 固定 `ZoneOffset.UTC`；
  - 全项目 13 个文件、38 处 `LocalDateTime.now()` 全部替换为 `Times.now()`
    （含 MyBatis-Plus 的 `MetaObjectHandler`，即所有 `created_at` / `updated_at` 自动填充）；
  - `MigrationService` 里 `callsign_application.created_at` 之前把老库北京时间
    直接当 UTC 入库，现改为统一走 `toUtc()`（-8h），与 `qso.qso_time_utc` 口径一致。
- 新增迁移 `V7__shift_local_times_to_utc.sql`：把 **1.2.1 之前写坏的历史行** 回退 8 小时，
  覆盖全部由 Java 写入的 datetime 列；`qso.qso_time_utc` 一直是真 UTC，**不动**。
  > 若你曾手工修正过某些时间字段，执行前请先备份，或按需跳过该迁移。

### 新增测试

- `TimesTest`：在 JVM 时区强制为 `Asia/Shanghai` 的情况下断言 `Times.now()` 仍是 UTC。
- `QsoFlowIntegrationTest` 增加两条断言：`qso.created_at` 与 `audit_log.created_at`
  必须落在 UTC 当前时间 ±5 分钟内 —— 直接用 JDBC 读库，绕过展示层，防止再被"看起来对"骗过去。

### 说明

- 数据库容器已带 `--default-time-zone=+00:00`，`NOW()` / `CURRENT_TIMESTAMP` 本来就是 UTC，
  因此这次只需修 Java 侧的取时方式，无需改数据库配置。
- 前端不需要改动：它本来就按「库里是 UTC」处理，修的是写入端。

## [1.2.0] - 2026-10-18

补回老版本的「全盘统计 + 地图」，并把 LoTW 同步做成真正可用的能力（不依赖 TQSL）；
同时修掉两个会让用户直接踩坑的数据问题。

### 新增

- **LoTW 同步**（`/lotw` 页 + `V5__lotw.sql`）：
  - 导入 `.p12`/`.pfx` 证书，私钥 AES-256-GCM 加密入库，公钥与有效期明文存；
  - 服务端用 JDK 原生 `SHA1withRSA` 拼签名串并签名，gzip 成 `.tq8` 后直传
    `https://lotw.arrl.org/lotw/upload`，**不需要安装 TQSL**；
  - 也支持只导出 `.tq8`（想用 TQSL 手动上传时用）；
  - 拉取 LoTW 已确认结果并按「呼号 + 波段 + 模式 + 时间 ±60s」回写 `lotw_rcvd=Y` / `qsl_rcvd=Y`；
  - 状态卡：待上传 / 已上传 / 已确认 / 证书数；证书到期前 30 天在列表提示。
- **统计分析页**（`/stats`）：跨日志簿全盘统计，含通联总数、DXCC 去重数、确认率、
  QSL 收发、LoTW 同步、地理覆盖，以及按月/波段/模式/DXCC/台站/操作员六组图表与
  QSL-LoTW 完成度进度条。
- **通联地图**：接入腾讯位置服务（合规白名单），按呼号聚合的气泡图 + 国家/网格 Top 20 分布表；
  未配置密钥时不加载任何第三方瓦片，自动退化为分布表。
- `GET /api/stats/all`、`GET /api/stats/geo`、`GET /api/stats/map-config`。
- `GET /api/lotw/*` 全套接口（证书、账号、上传、导出、下载、状态）。
- `tools/lotw_check.py`：离线验证 tQ8 —— 解析记录结构并用证书公钥逐条验签，22 项检查全通过。
- 站台表单新增「省/州」与「IOTA」，对应 LoTW 签名串里的 `US_STATE` / `CN_PROVINCE` / `IOTA` 段。

### 修复

- **ADIF 导入后频率与波段全空**：部分导出器（如 TX-5DR）把 `<FREQ:9>21.074` 的长度写错
  （实际 6 字节），严格按声明长度截取会把紧跟的 `<BAND:3>` 一并吞掉，导致整条记录字段错位。
  现改为容错解析：声明区间内一旦遇到 `<` 就回退到下一个标签起点。已抽成 `AdifParser` 并加回归测试。
- **删除 QSO 后关联的 QSL 卡片不删除**：`Qso.deleted` 是逻辑删除，外键 `ON DELETE SET NULL`
  永远不会触发，卡片变成孤儿数据。`QsoService.delete()` 现在显式清理关联卡片，
  审计日志会记录清理张数；删除日志簿时同样连带清理其下 QSO 与卡片。
- 统计接口的 DXCC 数改用 `COUNT(DISTINCT dxcc)`，此前 `selectCount` 配 `DISTINCT` 不生效。
- 新增迁移 `V6__fix_band_values.sql`：一次性订正历史数据的波段值 ——
  大写统一转小写（ADIF 枚举是 `20m` 不是 `20M`），并通过 `ref_band` 区间把
  `band` 为空但 `freq_mhz` 已知的记录补齐。升级后统计页不再出现 `20M` / `UNKNOWN` 两个桶。

### 变更

- 移除登录页的「示例大学」署名，项目与该机构无关。
- `Dockerfile` 去掉 `# syntax=docker/dockerfile:1` 前置声明，避免离线环境下构建卡在拉取前端镜像。
- 新增环境变量 `GBQLOG_TMAP_KEY`（可选）与 `GBQLOG_MAP_PROVIDER`。

## [1.1.0] - 2026-10-18

把老版本含糊的「确认/签收」语义彻底拆开，并修正 ADIF 天线字段映射。

### 变更（破坏性）

- **通联确认与卡片签收彻底解耦**。老版本用 `confirm` 一张表同时表达两件事，导致
  「确认了通联但没寄卡」和「只签收了卡片」两种情况无法区分。新模型：
  - `qso.confirmed_at` / `confirm_source` / `confirm_note` —— 通联确认；
  - `qso.signed_at` —— 卡片签收；
  - 公开页 `POST /confirm` 只写确认字段，`POST /sign` 只写签收字段，互不触碰。
  - `GET /api/public/qso/{token}` 返回两组独立状态（`confirmed*` 与 `signed*`）。
- **卡片状态机按方向拆分**（`qsl_card.direction`）：
  - 寄出 `OUT`：`PENDING → QUEUED → SENT → SIGNED`，可 `IGNORED` / `CANCELLED`；
  - 来卡 `IN`：`EXPECTED → REQUESTED → RECEIVED → SIGNED`，可 `CANCELLED`；
  - 初始状态随方向决定，非法跳转被 `assertTransition` 拒绝。

### 新增

- `qso.peer_antenna`：**对方**天馈，导出为 ADIF 标准字段 `ANTENNA`；
  `qso.antenna` 明确为**本方**天馈，导出为 `MY_ANTENNA`。
- ADIF 自定义扩展字段 `APP_GBQLOG_*`（`CONFIRM_SOURCE` / `CONFIRM_AT` / `CONFIRM_NOTE` /
  `SIGNED_AT` / `CARD_NEED`）—— ADIF 3.1.4 无标准字段承载确认与签收，按 `APP_<PROGRAMID>_<FIELD>`
  规范扩展，第三方软件会忽略而非报错。
- `qsl_card.qsl_via`：ADIF `QSL_SENT_VIA` / `QSL_RCVD_VIA`（`B`/`D`/`E`/`M`），支持中文写法归一。
- `qsl_card.signed_by`：卡片实际签收人。
- 索引 `(logbook_id, confirmed_at)`、`(logbook_id, signed_at)`，支撑确认/签收两个维度的筛选统计。
- 卡片管理页新增「寄卡/收卡方式」与「签收人」输入，列表新增「收发方式」列。
- QSO 表单新增「对方天馈」与「确认来源」；公开页确认表单新增「你的天馈」「备注」「卡片需求」三选。
- `tools/smoke_e2e.py`：覆盖 52 项断言的端到端脚本（确认/签收独立性、ADIF 字段、卡片状态机）。

### 修复

- **ADIF 天线字段语义错误**：此前把本方天馈写入 `ANTENNA`，而 ADIF 里 `ANTENNA` 指对方天线；
  导入侧又用 `first(MY_ANTENNA, ANTENNA)` 混用两方语义。现已分列存储、互不覆盖。
- **ADIF 导入把波段转成大写**（`upper(BAND)` → `20M`），不符合 ADIF 枚举（应为 `20m`）。
  导入与导出统一小写。
- **来卡初始状态错误**：`POST /api/qsl` 创建来卡时默认 `PENDING`，而其初始态应为 `EXPECTED`，
  导致后续 `REQUESTED` 流转被状态机拒绝。
- `card_need` 接受 ADIF 风格 `Y`/`N` 并归一为 `1`/`0`，历史 `Y`/`N` 值由 V4 迁移订正。

### 迁移

- `V3__qsl_confirm_sign.sql`：新增确认/签收相关列与索引，历史 `confirmed_at` 非空的记录
  标记 `confirm_source = 'LEGACY'`。
- `V4__normalize_legacy_values.sql`：把历史波段订正为小写、`card_need` 归一到 `0/1/2`、
  `qsl_sent`/`qsl_rcvd` 统一大写。

## [1.0.0] - 2026-10-18

首个正式版本，完成对老版本 `hamlogbook` 的重构与全量功能覆盖。

### 新增

- **多操作员模型**：`user → callsign → station → logbook → logbook_operator(OWNER/OPERATOR/VIEWER) → qso`，
  每条 QSO 记录 `operator_user_id` 与 `operator_callsign`。
- **呼号审核流程**：申请 → 管理员审核 → 认证呼号 → 建台；支持 `N0CALL/5` 等后缀呼号（自动回退主呼号校验）。
- **通联日志**：ADIF 3.1.4 全字段 `qso` 表；分页检索（呼号/波段/模式/时间/QSL 状态/关键字/排序）。
- **ADIF 导入导出**：文件或粘贴导入、按「呼号 + 时间 ±1min」去重、导出标准 `.adi`。
- **CSV 导出**：与列表同款筛选条件，UTF-8 BOM，Excel 直接打开。
- **QSL 卡片**：状态机（PENDING → SENT → RECEIVED → SIGNED / CANCELLED）、邮寄单号、运单号、
  收发往来账、状态推进自动回写 QSO。
- **对外确认**：HMAC 签名的一次性链接，对方可匿名确认通联、签收卡片；支持生成/打印二维码。
- **统计分析**：单本日志簿与全站两级统计，波段/模式/DXCC/月度/操作员分布，ECharts 可视化。
- **第三方集成**：`POST /api/v1/qso` + `X-API-Token`，令牌 SHA-256 存储、可撤销。
- **老库迁移**：`MigrationService` 直连老库只读迁移，支持试运行、逐表计数、`legacy_id` 幂等重跑、
  `migration_run` 历史留痕；老 SHA-256 密码兼容并在登录后升级为 BCrypt。
- **审计日志**：登录、QSO 增删改、权限变更、迁移执行全部记录。
- **国际化**：中文 / English 双语切换。
- **部署**：`docker/docker-compose.yml`（MySQL 8.4 + 后端 + Nginx 前端），
  非 root 运行、容器健康检查、`.env` 环境变量模板。
- **接口文档**：OpenAPI 3 / Swagger UI。

### 修复

- MyBatis-Plus 生成的 `<if test="band != null">` 被 OGNL 拒绝
  （`band` 是 OGNL 位运算符关键字，报 `Malformed OGNL expression`）：
  `Qso.band` 显式声明 `insertStrategy/updateStrategy = ALWAYS`。
- 实体 `createdAt` / `updatedAt` 未自动填充导致 `NULL not allowed for column "created_at"`：
  统一加 `@TableField(fill = INSERT / INSERT_UPDATE)`。
- `ref_band.start_mhz/end_mhz` 使用 `DECIMAL(12,6)` 无法容纳微波波段：
  改为 `DECIMAL(14,6)`。
- Spring 自动生成默认密码日志噪音：排除 `UserDetailsServiceAutoConfiguration`。
- 带后缀呼号无法建台：`StationService.resolveBoundCallsign()` 增加主呼号回退匹配。
- 管理员统计中 `pendingCallsign` 恒为 0：改为真实查询待审核申请数。
- 6/8 位梅登海德网格转经纬度时固定按 4 位方格取中心，导致坐标偏移约 0.5°：
  改为按实际精度取方格中心（`GridUtil.toLatLon`）。

### 测试

- `GridUtilTest`：网格与经纬度互转、非法输入、往返一致性。
- `QsoTokenServiceTest`：公开链接签名、稳定性、篡改与换密钥校验。
- `QsoFlowIntegrationTest`：内存 H2 上跑真实 Flyway 迁移，
  覆盖登录 → 呼号审核 → 建台 → 建日志簿 → 写 QSO → ADIF/CSV 导出 → 公开确认 → 统计全链路。

### 已知限制

- 邮箱验证码依赖 SMTP 配置，未配置时验证码仅打印到日志（便于本地调试）。
- 卡片图片目前只存 URL，不含文件上传服务。
- 大规模（> 100 万条 QSO）统计建议定期 `ANALYZE TABLE qso` 并考虑增加汇总表。