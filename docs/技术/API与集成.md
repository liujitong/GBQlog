# 05 · API 接口

- 基础路径：`/api`（生产经 Nginx 反代，前端不直连后端）
- 交互式文档：`/swagger-ui.html`（OpenAPI 3，springdoc）
- 编码：`application/json; charset=utf-8`（文件上传为 `multipart/form-data`）
- 时间：**入参与返回均为 UTC**，格式 `yyyy-MM-ddTHH:mm:ss`；频率单位 MHz

## 1. 统一响应

```json
{ "code": 200, "message": "success", "data": { }, "timestamp": 1792309406389 }
```

| `code` | 含义 | HTTP |
| --- | --- | --- |
| `200` | 成功 | 200 |
| `400` | 参数错误 / 业务校验失败 | 200；**框架级参数错误走真实 400**（类型不匹配、缺必填参数、媒体类型不支持），`message` 会点名参数并回显填错的原值，如 `参数 txPower 的值「100W」格式不正确，应为数字` |
| `401` | 未登录、令牌失效 | 200（登录/刷新为 401） |
| `403` | 无权限 | 403（鉴权层）；`BizException.forbidden` 走 200 + `code=403` |
| `404` | 资源不存在 | 200 |
| `500` | 服务器内部错误 | 200 |

分页响应统一为：

```json
{ "records": [], "total": 128, "page": 1, "size": 20, "pages": 7 }
```

## 2. 认证

### 2.1 登录

```http
POST /api/auth/login
Content-Type: application/json

{ "username": "admin", "password": "admin123", "encrypted": false }
```

`encrypted=true` 时 `password` 为 RSA(PKCS#1 v1.5) 加密后的 Base64 字符串，
公钥从 `GET /api/auth/public-key` 获取（前端用 `jsencrypt`）。

响应：

```json
{
  "code": 200, "message": "success",
  "data": {
    "accessToken": "eyJhbGciOiJIUzUxMiJ9...",
    "refreshToken": "eyJhbGciOiJIUzUxMiJ9...",
    "user": { "id": 1, "username": "admin", "nickname": "系统管理员",
              "role": "SYSTEM_ADMIN", "status": "ACTIVE" }
  }
}
```

### 2.2 刷新与注册

| 接口 | 说明 |
| --- | --- |
| `POST /api/auth/refresh` | body `{refreshToken}`，返回新的一对令牌 |
| `POST /api/auth/register` | `{username, password, nickname, email, code, encrypted}` |
| `POST /api/auth/email-code` | `{email, purpose}` 发送验证码（需配置 SMTP）；同一 IP + 邮箱 15 分钟最多 5 次、同一 IP 15 分钟最多 20 次，超出返回业务码 429 |
| `GET /api/auth/config` | 是否允许注册 / 是否强制邮箱验证 |
| `GET /api/auth/public-key` | RSA 公钥与算法 |

### 2.3 两种凭证

| 方式 | 请求头 | 适用 |
| --- | --- | --- |
| JWT | `Authorization: Bearer <accessToken>` | Web 前端、管理接口 |
| API Token | `X-API-Token: gbq_xxx` | 第三方软件推送 QSO |

API Token 在「个人中心 → 接口令牌」生成，库中只存 SHA-256 摘要，可随时撤销；
`rights` 为 `rw`（默认，对应 scopes `qso:write`）或 `r`（只读，`qso:read`）。

**scope 判定（1.9.2 起生效）**：

| 规则 | 说明 |
| --- | --- |
| 按 HTTP 方法判 | `GET` / `HEAD` / `OPTIONS` / `TRACE` 视为读；其余方法一律要求写权限 |
| 判定位置 | 全局只判一次（`JwtAuthFilter`），不依赖各 Controller 自觉 |
| Bearer 会话优先 | 同时带 `Authorization` 时按会话走，**不受**令牌 scope 约束 |
| 豁免路径 | `/index.php/`、`/wavelog/`、`/api/v2`、`/api/auth/`、`/api/public/`（各自鉴权或不消费令牌） |
| 只读越权 | HTTP **403** + `{"code":403,"message":"该 API 令牌只有读取权限，不能执行写操作"}` |
| 存量令牌 | `scopes` 为 NULL/空串按**只读**处理（不静默给全量权限），启动时只打一条 WARN |

scope 取值按 Wavelog 口径解析：`*` / `wavelog:rw` / `xxx:write` / `write` → 读写；
`xxx:read` / `read` → 只读；认不出来 → 等级 0，效果等同只读（能读、不能写）。例：只读令牌调
`DELETE /api/qso/{id}`、`POST /api/stations`、`POST /api/logbooks/{id}/adif/import`
均返回 403，QSO 不会被删除。

## 3. 元数据

| 接口 | 说明 |
| --- | --- |
| `GET /api/meta/config` | 版本、注册开关、RSA 开关、公开地址、`miniprogramEnabled`（微信小程序启用且已配置 AppID/AppSecret）、`miniprogramWechatRedirect`（微信内公开确认/签收页是否自动跳转小程序）、波段列表、模式列表（**免认证，可作健康检查**） |
| `GET /api/meta/site` | 站点名称、描述、图标等公开展示信息（免认证） |
| `GET /api/meta/spots` / `satellites` | 公开频点 / 卫星元数据（免认证） |
| `GET /api/meta/update` | 服务器维护者配置的 Git Release 更新信息（**需登录**；1.81.0 起移出匿名白名单） |
| `GET /api/meta/bands` | 波段参考表 |
| `GET /api/meta/modes` | 模式参考表（含类别与默认 RST） |
| `GET /api/meta/stats` | 全站公开统计（台站数、QSO 数等） |
| `GET /api/meta/wavelog-api` | Wavelog 兼容接口的可复制地址与端点清单（个人中心展示用） |

> 1.81.0 起公开元数据仅白名单 `config / site / spots / satellites / bands / modes / stats / wavelog-api`，其余 `/api/meta/**` 与管理接口均需携带有效登录凭证。

> **Wavelog 兼容接口不在 `/api` 下**，而是 `/index.php/api`（v1）与 `/api/v2`（v2），
> 字段名、状态码都按 Wavelog 原样复刻，**不使用**本文的统一信封。
> 详见 [08-Wavelog兼容API](08-Wavelog兼容API.md)。

## 3.1 首次安装向导

| 接口 | 鉴权 | 说明 |
| --- | --- | --- |
| `GET /api/setup/status` | 免认证 | `{initialized, userCount, adminUsername}`。`initialized=false` 表示「没有用户，或管理员仍是出厂默认密码」；1.81.0 起初始化完成后 `adminUsername` 返回 `null` |
| `POST /api/setup/initialize` | 免认证（未初始化时） | `{username, password, nickname?, email?, encrypted}`。接管内置默认管理员或新建系统管理员，返回与登录一致的 token；初始化完成后返回 400 |
| `GET /api/setup/checks` | 未初始化时免认证；初始化后仅 `SYSTEM_ADMIN` | 环境自检：`{version, database, schemaVersion, userCount, initialized, publicBaseUrl, timezone, diskFreeMb, checks[]}`；`checks[]` 每项 `{key, label, ok, blocking, detail}`，只有数据库连不上是 `blocking=true`；初始化后匿名/非管理员返回业务码 403 |
| `POST /api/setup/operators` | `SYSTEM_ADMIN` | `{operators:[{username, password, nickname?, encrypted}]}`。批量创建 `role=USER` 操作员，逐条校验；返回 `{created, failures[]}`，单条失败不影响其余 |
| `POST /api/setup/import-sql` | `SYSTEM_ADMIN` | `multipart/form-data` 字段 `file`：整段执行上传的 SQL（独立连接 `allowMultiQueries=true`）。仅支持 MySQL。自动识别两种格式：含 `SET @admin` 的「仅数据」脚本原样执行；带 `CREATE TABLE` 的完整 mysqldump 会清洗为 10 张业务表的 INSERT 并重建归属。脚本含 `USE`/`DELIMITER`/建库/授权语句会被拒绝，上限 64MB。返回 `{bytes, millis, message, format, statements, qsoCount}` |
| `POST /api/setup/import-legacy` | `SYSTEM_ADMIN` | **1.15.0 新增**：老版本 hamlogbook 的 `mysqldump`。`multipart/form-data`：`file`（必填）+ `callsign`（本台呼号，须已登记在当前管理员名下）+ `suffixStations`（可选，逗号分隔的老台站 id，默认 `1,16` 记成 `/5`）。一个事务内清空并重建台站/日志簿/通联/卡片/设备/地址，返回 `{format:"legacy-hamlogbook", stations, logbooks, qsoCount, devices, qslCards, cardExchange, message}` |

## 4. 账号与个人中心

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/me` | 用户 + 地址 + 偏好 + 已绑定呼号 |
| `PUT` | `/api/me` | 修改昵称、邮箱 |
| `PUT` | `/api/me/password` | `{oldPassword, newPassword, encrypted}` |
| `GET`/`PUT` | `/api/me/settings` | 语言、时区、默认日志簿、公开链接开关 |
| `GET` | `/api/me/tokens` | 令牌列表（不返回摘要） |
| `POST` | `/api/me/tokens` | `{name, rights}`，`rights` 为 `rw`（默认，导入+导出）或 `r`（只读）→ 返回**一次**明文 `token` |
| `DELETE` | `/api/me/tokens/{id}` | 撤销令牌 |

## 5. 呼号

> 1.9.0 起**呼号不再走申请/审批**：系统管理员直接登记，登记者即视为该呼号的
> 所有者。`callsign_application` 表与 `/api/callsigns/apply`、`/applications/**`
> 系列接口已下线。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/callsigns` | 我的呼号；系统管理员额外看到全部已登记呼号 |
| `POST` | `/api/callsigns` | **仅系统管理员**：`{callsign, userId?}` 登记呼号（只收执照呼号本体，前后缀在台站上配） |
| `DELETE` | `/api/callsigns/{id}` | 注销呼号（名下没有台站时才能删） |
| `PUT` | `/api/callsigns/{id}/transfer` | **仅系统管理员**：呼号归属转移（换绑），见 5.1 |

### 5.1 呼号归属转移（换绑）

对应老版本的 `callsignlink.update`。登记错人、转让呼号、换账号使用时用它，
不必「删了重建」（呼号被台站占用时删除会被拒绝）。

```http
PUT /api/callsigns/3/transfer
Authorization: Bearer <SYSTEM_ADMIN accessToken>
Content-Type: application/json

{ "userId": 7 }
```

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `userId` | 是 | 新归属账号；不能是当前操作者自己，必须是 `ACTIVE` 账号 |

一个事务里做四件事：

1. `callsign.user_id` 改为新账号；
2. 该呼号本体下所有台站 `station.owner_user_id` 改为新账号（按 `base_callsign` 匹配；
   老数据还没拆本体时按 `callsign_id` 或完整呼号前缀兜底）；
3. `logbook_operator`：新账号写/升为 `OWNER`；原账号**若原本是 OWNER** 降为 `OPERATOR`，
   成员行**不删除**；原账号本来只是 OPERATOR/VIEWER 的不动（避免「降级」变升级）；
4. 写审计 `CALLSIGN_TRANSFER`（含台站数、日志簿本数）。

响应为本体呼号对象：

```json
{ "code": 200, "data": { "id": 3, "callsign": "N0CALL", "userId": 7, "verified": true } }
```

- 旧账号的 API 令牌与成员行**都不删除**：原账号降为 `OPERATOR`，仍可读写该簿，
  但管理类操作（改名、删簿、成员管理）按 `requireManage` 返回 `code=403 仅日志簿所有者可执行该操作`；
  要彻底收回权限，请到成员列表移除原账号（或停用账号）；
- 普通用户调用该端点返回 **403**（`@PreAuthorize("hasRole('SYSTEM_ADMIN')")`）；
- 目标账号已停用 → `400 目标账号已停用，无法接收呼号`；目标即当前归属 → `400 该呼号已归属这个账号，无需转移`。

## 6. 台站 / 设备 / 频率

> 台站存的是「执照呼号本体 + 前缀 + 后缀」，实际使用呼号由这三者派生，
> 例如本体 `N0CALL` + 后缀 `5` → `N0CALL/5`。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/stations` | 我的台站（自动补 DXCC/CQ/ITU） |
| `POST` | `/api/stations` | `{name, baseCallsign, callsignPrefix, callsignSuffix, callsign, grid, latitude, longitude, qth, address, note}`（`baseCallsign` 缺省时从 `callsign` 反解） |
| `PUT` | `/api/stations/{id}` | 更新 |
| `DELETE` | `/api/stations/{id}` | 删除（下方有日志簿时拒绝） |
| `GET`/`POST`/`PUT`/`DELETE` | `/api/devices[/{id}]` | 设备台账 `{dno, name, serialNo, deviceType, antenna, note}` |

> 建台时 `callsign` 必须已在 `callsign` 表中登记（1.9.0 起无审批，管理员登记即生效）；
> `N0CALL/5` 会自动回退匹配呼号本体 `N0CALL`。

## 7. 日志簿

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/logbooks` | 我参与的日志簿（含 `role`、`qsoCount`、`publicUrl`、`operatorCount`、台站信息） |
| `GET` | `/api/logbooks/{id}` | 详情（含成员） |
| `POST` | `/api/logbooks` | `{name, visibility}`（`stationId` / `description` 可选；不传台站时自动取该账号第一个台站） |
| `PUT` | `/api/logbooks/{id}` | 更新（OWNER） |
| `DELETE` | `/api/logbooks/{id}?force=true` | 软删除（有 QSO 时需 `force`） |
| `GET` | `/api/logbooks/{id}/members` | 成员列表 |
| `POST` | `/api/logbooks/{id}/members` | `{userId, role}` |
| `DELETE` | `/api/logbooks/{id}/members/{userId}` | 移除成员 |
| `GET` | `/api/logbooks/user-search?keyword=` | 搜索可添加的用户 |

`GET /api/logbooks` 返回数组，单本结构（节选）：

```json
{ "id": 1, "callsign": "N0CALL", "name": "N0CALL", "visibility": "PRIVATE",
  "stationId": 2, "stationName": "示例城市固定台", "stationCallsign": "N0CALL",
  "qsoCount": 842, "operatorCount": 1,
  "publicUrl": "https://log.example.com/public/log/lb1ab3k",
  "role": "OWNER", "createdAt": "2026-09-01T02:00:00" }
```

| 字段 | 说明 |
| --- | --- |
| `publicUrl` | 公开日志页的**完整地址**，由后端按 `gbqlog.public-base-url` 拼（没有短链时退回 `lb{id}`）。前端不得自行用 `location.origin` 拼，容器/内网部署下会拼出 localhost |
| `operatorCount` | 日志簿成员数。为 **0** 且这本簿确有通联，就是「孤儿簿」：数据在库里但谁都看不见（此时 `qsoCount` 可能显示 0，说明计数也漂移过）。管理员在日志簿页点「孤儿日志簿」逐本绑定归属 |

## 8. 通联记录（QSO）

> **DXCC 实体名（1.15.0）**：每条 QSO / 每个台站额外返回两个只读字段——
> `countryZh` 标准中文名（中国 / 中国香港 / 中国澳门 / 中国台湾 / 黄岩岛 …）与
> `countryEn` 英文名，`country` 仍是库内原值。统计接口的 `byCountry[]` 也带
> `nameZh/nameEn`。ADIF 导出 `COUNTRY` 用英文并附 `APP_GBQLOG_COUNTRY_ZH`；
> CSV 的 `COUNTRY` 为中文、紧跟一列 `COUNTRY_EN`。

### 8.1 列表

```http
GET /api/logbooks/{logbookId}/qso?page=1&size=20
    &callsign=BG5&band=40m&mode=FT8&start=2026-01-01T00:00:00&end=2026-12-31T23:59:59
    &qslSent=Y&qslRcvd=N&keyword=grid&sort=time_desc
```

| 参数 | 说明 |
| --- | --- |
| `page` / `size` | 分页，`size` 上限 500 |
| `callsign` | 对方呼号模糊匹配 |
| `band` / `mode` | 精确匹配 |
| `start` / `end` | UTC 时间区间（半开区间） |
| `qslSent` / `qslRcvd` | `Y` / `N` |
| `keyword` | 网格 / QTH / 姓名 / 备注模糊匹配 |
| `sort` | `time_desc`（默认）、`time_asc`、`callsign`、`band` |

### 8.2 新建

```http
POST /api/logbooks/{logbookId}/qso
Authorization: Bearer <token>

{
  "logbookId": 1,
  "callsign": "BG5IOW",
  "mode": "FT8",
  "qsoTimeUtc": "2026-10-18T06:30:00",
  "freqMhz": 7.074,
  "rstSent": "599",
  "rstRecv": "599",
  "txPower": 100,
  "grid": "OL78VR",
  "qslSent": "N",
  "qslRcvd": "N",
  "remark": "首通"
}
```

必填项（缺任一项返回 `code=400` + 字段名）：`callsign`、`mode`、`qsoTimeUtc`、`freqMhz`、
`rstSent`、`rstRecv`、`txPower`（单位 W；频率/功率/双方 RST 是判定一次通联成立的最小信息）。
`band` 不必填——由频率按 `ref_band` 推导；`deviceId` 选填（ADIF 历史记录本来就没有设备）。

服务端据此补全：`band`（按 `ref_band`）、`country`/`dxcc`/`cqz`/`ituz`/`pfx`（按 `cty.txt`）、
`stationCallsign`、`operatorCallsign`、`myGrid`/`myLat`/`myLon`、`publicToken`。

响应 `QsoView` 包含上述全部字段以及 `operatorName`、`logbookName`、`stationName`。

**细分地区（1.10.0）**：`QsoView` 另有两个**只读派生**字段，由服务端按呼号解析后落库
（不是查询时实时解析）。`QsoRequest` **不接收**这两个键，body 里带上也会被忽略 ——
该字段刻意不提供手填入口。

| 字段 | 类型 | 说明 | 示例 |
| --- | --- | --- | --- |
| `subdivision` | string \| null | 中文地区名：中国到省级行政区，日本到呼号区；**跨区操作（`N0CALL/5`、`B4/N0CALL`）只到「区」**，如 `5 区` | `江西省`、`5 区`、`关东` |
| `subdivisionEn` | string \| null | 对应的英文名 | `Jiangxi`、`Kanto` |

- 港澳台（321/152/386）、美国、俄罗斯等未覆盖实体返回 `null`；解析失败同样返回 `null`（fail-soft，不让写入失败）；
- 中国的省与 `state` 同值；**跨区操作时两者不同值**：`state` 写执照省（`N0CALL/5` → `黑龙江省`），
  `subdivision` 写操作区（`5 区`）—— 呼号里只有区号，推不出省内位置，这是刻意设计；日本行的 `state` 仍为空；
- **API 与库里是两个独立字段，没有把地区塞进 `country`**。界面上的「中国 · 江西省」是前端把地区
  拼在 DXCC 单元格后面：`subdivision` 为空时回落显示 `state`，两者都空则只显示国名 —— 列表**不新增列**；
- 历史数据由启动回填与迁移 `V18` 补齐，也可用管理端点重跑，见 13.3。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/qso/{id}` | 单条详情 |
| `GET` | `/api/logbooks/{id}/qso/precheck?callsign=&band=&mode=` | **1.81.0 新增，需登录**。快速 QSO 录入前预校验（遵循日志簿读权限与操作员隔离）：返回 `{callsign, country, countryZh, countryEn, flag, flagIso2, subdivision, subdivisionEn, state, dupe, workedCount, lastQso}`；`dupe` 为同呼号+波段+模式是否已存在，`workedCount` 为当前用户可见的该呼号历史次数，`lastQso` 为最近一次通联摘要（id/band/mode/freqMhz/qsoTimeUtc/rstSent/rstRecv/stationCallsign） |
| `PUT` | `/api/qso/{id}` | 更新（body 同新建） |
| `DELETE` | `/api/qso/{id}` | 软删除 |

### 8.3 第三方推送

```http
POST /api/v1/qso
X-API-Token: gbq_xxxxxxxx

{ "logbookId": 1, "callsign": "JA1ABC", "mode": "CW",
  "qsoTimeUtc": "2026-10-18T12:00:00", "freqMhz": 21.025,
  "rstSent": "599", "rstRecv": "599" }
```

- 也接受 `Authorization: Bearer <jwt>`；
- 权限校验与 Web 一致（需对该日志簿有写权限）；
- `logbookId` 省略时取该用户最近使用的日志簿。

N1MM / Logger32 可通过其「外部程序调用」或自定义脚本向该地址 POST。

## 9. ADIF 导入导出

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `POST` | `/api/logbooks/{id}/adif/import` | `multipart/form-data`：`file`（可选）+ `content`（可选）+ `skipDuplicates` + 默认值字段（见下） |
| `POST` | `/api/logbooks/{id}/qlog/import` | `multipart/form-data`：`file` = QLog 的 `qlog.db`（SQLite）+ `skipDuplicates` + 同样的默认值字段；详见 `../技术/QLog导入.md` |
| `GET` | `/api/logbooks/{id}/adif/export-fields` | 导出字段目录：`{groups:[{key,label,fields:[{tag,label,required}]}], presets:[{key,label,desc,fields}], allFields, requiredFields}` |
| `GET` | `/api/logbooks/{id}/adif/export` | 下载 `.adi`，`Content-Disposition: attachment`；可选 `start`/`end`（ISO 日期时间）、`preset`、`fields`（逗号分隔 ADIF 标签） |
| `GET` | `/api/logbooks/{id}/qso/export` | 按列表同款筛选参数导出 CSV（UTF-8 BOM，Excel 直接打开），上限 10 万行 |

**ADIF 按字段导出（1.79 起）**：
- 不传 `preset` / `fields` 时导出全量字段，与旧接口完全兼容。
- `preset` 可选：`all`（全量）、`lotw`（LoTW 上传）、`wavelog`（Wavelog/通用，不含 GBQlog 扩展）、`awards`（奖项申请）、`contest`（竞赛日志）、`minimal`（极简核心字段）。
- `fields` 优先于 `preset`，取值为字段目录中的 ADIF 标签（大小写不敏感），例如 `fields=CALL,BAND,MODE,QSL_SENT`；未知字段或未知预设返回 `code=400` 与明确提示。
- 无论选择哪些字段，`CALL`、`QSO_DATE`、`TIME_ON` 三个通联核心标识字段始终写入；字段目录按 10 个分组（核心通联 / 位置与网格 / 实体与分区 / 奖项与活动 / QSL 与 LoTW 状态 / 竞赛信息 / 卫星与传播 / 对方信息与备注 / 本台与设备 / GBQlog 扩展）共 67 个字段。

> **1.9.0 起导入可以补默认值**：历史 ADIF / QLog 里通常没有 `<station_callsign>`、
> `<operator>`、`<my_rig>`、`<my_antenna>`、`<tx_pwr>`，导入时可以一次性补上。
> 可选 `stationId`、`deviceId`、`stationCallsign`、`operatorCallsign`、`antenna`、`txPower`。
> **文件里有取值的不覆盖，只有缺失字段才用这些默认值补齐。**


导入响应（`ImportResult`；注意总数键是 `total`，没有 `parsed`）：

```json
{ "imported": 118, "duplicated": 2, "failed": 0, "total": 120,
  "messages": ["解析 120 条，成功 118 条，重复 2 条，失败 0 条"],
  "preview": [] }
```

- `preview` 是前 10 条 `QsoView`，便于界面即时回显；
- **去重口径**：同一 `日志簿 + 呼号 + 波段 + 模式 + 秒级 UTC 时间` 由数据库唯一键兜底，
  任何导入路径（ADIF / QLog / Wavelog / 整段 SQL / 老库）重复提交都只保留一条；
  `skipDuplicates=false` 只关闭 ±60 秒模糊判重，不能绕过硬约束；
- **整批导入在单事务内**：建簿、补成员、回写 `qso_count` 与 QSO 插入同生共死，
  中途异常整批回滚（`code≠200` + 错误说明），不会留下半批数据；
- 单条记录解析失败仍是「跳过并计入 `failed`」，那是业务容错，不触发回滚；
- 导入成功后 `qso_count` 按**实际行数**重算，不是「加 imported 条」；
- 导入前会自愈日志簿：`callsign` 为空则按台站补回，成员表为空则按**呼号归属账号**补 OWNER
  （查不到归属账号就不写成员，留在孤儿列表等管理员绑定）。

去重规则：同日志簿内 `callsign` + `qsoTimeUtc` 相差 ±1 分钟视为重复（`skipDuplicates=true` 时跳过）。

导出为标准 ADIF 3.1.4，含 `<ADIF_VER>`、`<PROGRAMID:6>GBQlog`、`<PROGRAMVERSION>` 头。

1.10.0 起追加自定义字段 `<APP_GBQLOG_SUBDIVISION:len>中文地区名`（如
`<APP_GBQLOG_SUBDIVISION:9>江西省`、`<APP_GBQLOG_SUBDIVISION:6>关东`），沿用
`APP_<PROGRAMID>_<FIELD>` 约定，第三方软件会忽略未知 `APP_` 字段。**不写回 `STATE`** ——
`STATE` 仍写 `qso.state`，与 1.9.2 一致；地区为空的行不写该字段。导入时它只在
自动判定为空时兜底（呼号优先，旧文件的错值不会覆盖正确判定）。

CSV 导出在 `DXCC` 之后插入第 13 列 `SUBDIVISION`（中文值，即「地区」列），24 列 → 25 列，
其余列序不变，UTF-8 BOM 照旧；地区为空的行该列留空。

## 10. QSL 卡片

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/logbooks/{id}/qsl?direction=&status=&keyword=&page=&size=` | 卡片分页 |
| `POST` | `/api/qsl` | `{logbookId, qsoId, direction, status, contactCallsign, mailWay, mailNo, trackingNo, imageUrl, note}` |
| `POST` | `/api/qsl/{id}/action` | `{status, mailWay, mailNo, trackingNo, imageUrl}` 推进状态 |
| `DELETE` | `/api/qsl/{id}` | 删除 |
| `PUT` | `/api/callsigns/{id}/qsl-address` | 维护呼号级 QSL 通信地址（该呼号下所有台站共用） |
| `GET` | `/api/public/card/{token}` | 卡片签收页数据（主键是 `qsl_card`，可支持无 QSO 的 eyeball 卡） |
| `POST` | `/api/public/card/{token}/sign` | 卡片签收；确认 QSO 仍走 `/api/public/qso/{token}/confirm` |
| `GET` | `/api/logbooks/{id}/qsl-received?status=&keyword=&page=&size=` | 收卡管理分页，数据源为 QSO 的 QSL_RCVD 字段，返回 `{records,total,stats}` |
| `PUT` | `/api/qso/{id}/qsl-received` | `{received, date, via}` 标记收到/撤销收到 |
| `GET` | `/api/logbooks/{id}/card-exchange?keyword=&page=&size=` | 收发往来账分页 |
| `POST` | `/api/card-exchange` | `{logbookId, callsign, receive, send, cardCount}` upsert |

`action` 的状态语义：`SENT` 写入 `sentAt` 并回写 QSO `qsl_sent=Y`；
`direction='IN'` 的 `RECEIVED` 写 `receivedAt` 并回写 QSO 的 `qsl_rcvd=Y`、`qsl_rcvd_date`、`qsl_rcvd_via`；
`direction='OUT'` 的 `SIGNED` 写 `signedAt` 并补 `qso.signed_at`，**不改** `qsl_rcvd`。
来卡不允许 `SIGNED`（本人签收即 `RECEIVED`，`SIGNED` 只表示「对方签收了我寄出的卡」）。

### 10.1 电子 QSL 邮件（1.79 起改为附件模式）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/qsl-email/templates` | 当前账号可用的电子 QSL 图片模板（背景图 + canvas 版式） |
| `POST / PUT / DELETE` | `/api/qsl-email/templates[/{id}]` | 新建 / 更新 / 删除图片模板 |
| `POST` | `/api/qsl-email/send` | `{qsoId, to, templateId, lang, imageBase64}`；发送电子 QSL 并登记 `qsl_card`，返回 `{cardId, qslNo, to, subject, attachment}` |

- `imageBase64` 为前端 canvas 渲染的卡片图（支持 `data:image/png|jpeg|webp;base64,...` 或纯 base64，缺省按 PNG 处理）。
- 渲染图作为邮件**附件**随信发送，文件名 `QSL_<qslNo>_<对方呼号>.png`（无呼号时为 `QSL_<qslNo>.png`）；**邮件正文不再内嵌卡片图片，也不再使用 `cid:qslcard`**。
- 邮件正文使用「系统管理 → 邮件模板 → 电子 QSL 邮件」（`eqsl`，中英双语），默认模板为附件说明版式：列出附件文件名、卡片号并保留通联摘要、确认链接与自定义备注；新增占位符 `{{qslFileName}}`。
- 若数据库里保存过旧版含 `cid:qslcard` 的 `eqsl` 正文，渲染时自动回退为新版默认模板，避免向收件人发出裂图。
- 电子 QSL 的**图片模板**（`/api/qsl-email/templates`，决定卡片背景与文字排版）与**邮件模板**（`eqsl`，决定邮件正文）相互独立。

### 10.2 微信小程序码与运行时配置（1.80.0 / 1.83.0）

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| `POST` | `/api/qso/{id}/miniprogram-code` | 该 QSO 写权限 | body 可选 `{"kind":"confirm"}` 或 `{"kind":"sign"}`；`sign`/`card`/`qso-card` 生成 QSO 视角卡签收码（`QSO_CARD`），其余按通联确认（`QSO_CONFIRM`）；返回 `{scene,page,mimeType,imageBase64,dataUrl}` |
| `POST` | `/api/qsl/{id}/miniprogram-code` | 该卡片写权限，仅 OUT 卡 | 生成独立卡片签收码（`CARD_SIGN`），返回结构同上 |
| `GET` | `/api/public/mp/resolve?scene=<短码>` | 免认证 | 返回 `{scene,token,type,route}`；`type` 为 `confirm` / `qso-card` / `card`，`route` 为小程序页面路径；无效/过期返回业务 404 |
| `GET` | `/api/public/qso/{token}/wechat-entry?mode=confirm\|card\|sign\|qso-card` | 免认证（公开令牌） | 校验公开令牌后生成微信 URL Link（`https://wxaurl.cn/...`），返回 `{urlLink}`；`mode` 默认 `confirm`；`card`/`sign`/`qso-card` 指向 QSO 视角卡片签收；未启用/未配置/关闭自动跳转/生成失败返回业务 400/502，前端留在网页版 |
| `GET` | `/api/public/card/{token}/wechat-entry` | 免认证（公开令牌） | 校验独立卡片签收令牌后返回 `{urlLink}`，指向 `pages/card-sign/card-sign?token=`；无效令牌先返回 400/404，不调用微信 URL Link |
| `GET` | `/api/admin/miniprogram-settings` | 系统管理员 | 读取小程序运行时配置视图：`enabled/configured/available/wechatRedirect/appId/page/envVersion/width/apiBase/source/secretFromDb/hasAppSecret`，不回显 AppSecret |
| `PUT` | `/api/admin/miniprogram-settings` | 系统管理员 | 保存运行时配置到 `app_setting`（`wxmp.*`）；`appSecret` 留空保持原值，`clearSecret=true` 清除数据库密钥；审计 `MINIPROGRAM_SETTINGS_SAVE` 且不记录 AppSecret |
| `POST` | `/api/admin/miniprogram-settings/test` | 系统管理员 | 用当前配置生成测试小程序码（scene=`gbqtest`，不写入 `mp_link`），返回 `{ok,page,envVersion,width,mimeType,imageBase64,dataUrl}`；审计 `MINIPROGRAM_SETTINGS_TEST` |

- 短码存于 `mp_link` 表（`V47__wx_miniprogram.sql`），10 位随机字符，默认有效期 `qsoTokenTtlSeconds + 86400` 秒；解析后目标令牌仍走原有验签与过期校验。
- 1.83.0 起配置以 `app_setting` 的 `wxmp.enabled / wxmp.appId / wxmp.appSecret / wxmp.page / wxmp.envVersion / wxmp.width / wxmp.wechatRedirect` 为优先，数据库未配置的键回落到环境变量 `GBQLOG_WX_MP_APP_ID/SECRET/PAGE/ENV_VERSION`；Web 管理端「系统管理 → 微信小程序」可修改并测试生码。未启用或未配置时生成接口返回业务 400「本站尚未配置微信小程序 AppID/AppSecret，请改用网页二维码」或停用提示，不访问微信接口；Web 端自动回退网页二维码。
- 微信接口异常返回业务 502；access_token 缓存并在 40001/40014/42001 时刷新重试一次，缓存键包含 AppID / AppSecret / API 地址指纹。URL Link 生成使用 `POST /wxa/generate_urllink`，按目标页面缓存 24 小时并在配置版本变化时失效。
- 审计：`QSO_MP_CODE_GENERATE`、`QSL_MP_CODE_GENERATE`。

## 11. 统计

| 方法 | 路径 | 返回 |
| --- | --- | --- |
| `GET` | `/api/stats/overview` | 首页卡片：可读日志簿清单、台站数、版本号 |
| `GET` | `/api/stats/logbook/{id}` | 单本日志簿：总数、QSL 收发、DXCC 数、按月/波段/模式/国家/操作员分布 |
| `GET` | `/api/stats/all` | **全盘统计**：当前用户可读的全部日志簿合并统计（对应老版本「跨日志簿」口径） |
| `GET` | `/api/stats/geo?limit=2000&stationId=` | **地图分布**：按呼号聚合的坐标点（缺 lat/lon 时用 GRIDSQUARE 网格中心现算）+ `stations[]` 台站列表 + 国家/网格汇总；`stationId` 只看某个台站 |
| `GET` | `/api/stats/globe?limit=3000&stationId=` | **三维地球**：逐条 QSO 的坐标 + 台站起点（画弧线用） |
| `GET` | `/api/stats/map-config` | 底图配置（需登录）：`provider / tileUrl / satelliteUrl / overlayUrl / subdomains / maxZoom / coord(gcj02\|wgs84) / attribution`；密钥只对登录用户下发 |
| `GET` | `/api/stats/global` | 管理员：全站总量与最近用户/最近 QSO |

`/api/stats/logbook/{id}` 典型响应：

```json
{ "qsoTotal": 4210, "qslSent": 1200, "qslRcvd": 780, "dxccCount": 96,
  "thisMonth": 120, "lastMonth": 140, "thisYear": 900, "lastYear": 1500,
  "byBand":  [{ "name": "40m", "value": 1500 }],
  "byMode":  [{ "name": "FT8", "value": 2100 }],
  "byCountry":[{ "name": "Japan", "value": 320 }],
  "byMonth": [{ "month": "2026-10", "value": 120 }],
  "byOperator":[{ "name": "系统管理员", "value": 4210 }] }
```

`/api/stats/all` 在上面的基础上增加了跨平台同步与确认完成度：

```json
{ "logbookCount": 3, "qsoTotal": 8812, "dxccCount": 112,
  "qslSent": 2400, "qslRcvd": 1500, "confirmed": 1780, "confirmRate": 20.2,
  "signed": 640, "lotwSent": 7800, "lotwRcvd": 1200,
  "eqslSent": 0, "eqslRcvd": 0,
  "byStation": [{ "name": "N0CALL", "value": 6000 }],
  "byMonth": [{ "month": "2026-10", "value": 320 }],
  "recent": [] }
```

`/api/stats/geo` 逐行读取后用网格中心聚合（缺 `lat/lon` 时用 `GRIDSQUARE` 反算），
只回传网格中心级别的坐标，不回传任何个人地址：

```json
{ "total": 8812, "mapped": 6120,
  "countries": [{ "name": "Japan", "value": 320 }],
  "grids":     [{ "name": "PM95", "value": 88 }],
  "points":    [{ "callsign": "JA1ABC", "country": "Japan", "lat": 35.68, "lon": 139.76, "count": 12 }] }
```

`/api/stats/map-config`：

```json
{ "provider": "tencent", "key": "", "configured": false,
  "centerLat": 34.5, "centerLon": 108.9, "zoom": 4 }
```

`configured=false` 时前端不加载任何第三方瓦片，只渲染矢量分布表 ——
底图属可选能力，未配置不影响其他统计功能。

### `/api/stats/globe`（三维地球的数据源）

与 `/api/stats/geo` 的关键区别：**不聚合**。地球要「一条 QSO 一道弧线」，
按呼号聚合后就看不出通了多少次、也分不出波段与时间。

| 参数 | 默认 | 说明 |
| --- | --- | --- |
| `limit` | 3000 | 最多返回多少条**最近**的通联（上限 20000），`total` 仍是真实总数 |
| `stationId` | 全部 | 只看某个台站 |

```json
{ "total": 47, "mapped": 47, "uniqueCalls": 46,
  "stations": [{ "id": 1, "callsign": "N0CALL/5", "name": "示例城市固定台",
                 "grid": "OL78VR", "lat": 29.5, "lon": 117.0 }],
  "points": [
    { "id": 31, "call": "JA1ABC", "country": "Japan", "flag": "🇯🇵",
      "lat": 36.2, "lon": 138.2, "band": "20m", "mode": "FT8",
      "utc": "2026-09-01T00:00:00", "stationId": 1, "confirmed": false }
  ],
  "bands": [{ "name": "20m", "value": 24 }],
  "modes": [{ "name": "FT8", "value": 18 }] }
```

几个实现上的约定：

- **只回画图必需的字段**。3000 条约 400 KB，nginx 开 gzip 后 60 KB 以内；
- 坐标缺失的 QSO 不计入 `points`（不会画到地心），但计入 `total`；
- `confirmed` 是 `qsl_rcvd` / `lotw_rcvd` / `eqsl_rcvd` 任一为 `Y`，与页面「已确认」同口径；
- 列名在 SQL 里起单字别名（`utc` / `qslr` / `sid`）：项目开了
  `map-underscore-to-camel-case`，用 `qso_time_utc` 取 `Map` 会拿到 `qsoTimeUtc`。

## 11.1 LoTW 同步

LoTW 的签名在服务端用 JDK 原生 `SHA1withRSA` 完成，**不依赖 TQSL**，
上传走 ARRL 的匿名接收端，只有下载需要 LoTW 账号密码。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/lotw/certs` | 已导入的证书（呼号 / DXCC / 有效期 / 最近上传） |
| `POST` | `/api/lotw/certs` | `multipart/form-data`：`file`（`.p12`/`.pfx`）+ `password` |
| `DELETE` | `/api/lotw/certs/{id}` | 删除证书（同时清掉加密私钥） |
| `GET` | `/api/lotw/account` | 是否已保存 LoTW 账号（只返回 `configured`，不返回密码） |
| `POST` | `/api/lotw/account` | `{lotwLogin, lotwPassword}`，密码 AES-256-GCM 加密落库 |
| `DELETE` | `/api/lotw/account` | 清除账号 |
| `POST` | `/api/lotw/upload` | **账号级**：覆盖当前账号可写的全部日志簿。按 QSO 的 `station_callsign` 分组，每组用**精确匹配**的证书签名上传；返回 `{uploaded, groups:[{callsign,count,uploaded,message}], message}`。缺少对应证书的组只失败本组。`logbookId` 仅为兼容保留，传了也忽略 |
| `GET` | `/api/lotw/tq8` | 账号级导出，不带上传。只有一个呼号证书时直接返回 `.tq8`；多个呼号时提示改用「上传到 LoTW」按呼号分组签名 |
| `POST` | `/api/lotw/download?sinceDays=7` | 账号级拉取 LoTW 已确认结果，回写 `lotw_rcvd=Y`、`confirmed_at`、`confirm_source=LOTW`；**不改 `qsl_rcvd`**（纸质卡台账由人工维护） |
| `GET` | `/api/lotw/status` | 待上传 / 已上传 / 已确认 / 证书数 |

上传成功判定：响应体包含 `<!-- .UPL. accepted -->`。
ARRL 返回 `rejected` 或网络异常时不回写 `lotw_sent`，可原地重试。
匹配已确认记录用「呼号 + 波段 + 模式 + 时间 ±60s」，因为 LoTW 会改写
`QSO_DATE` 的精度，直接按字符串比对会漏。

## 12. 公开确认（免认证）

老版本把「通联确认」和「卡片签收」混在一个流程里，新版本**严格拆成两件事**。
两个接口各自只写自己的字段，互不影响：

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/public/qso/{token}` | 查看该次通联（确认组 + 签收组两组状态） |
| `POST` | `/api/public/qso/{token}/confirm` | **通联确认**：只写 `confirmed_at` / `confirm_source` / `confirm_note` / `peer_antenna` / `card_need` |
| `POST` | `/api/public/qso/{token}/sign` | **卡片签收**：只写 `qso.signed_at`；卡片层面只把 `direction='OUT'`（我寄出的卡）置为 `SIGNED`，**不碰** `qsl_rcvd`，也不动来卡（`IN`） |
| `POST` | `/api/public/qso/{token}/address-mail` | **索取通信地址**：把该呼号绑定的 QSL 通信地址发到访客填写的邮箱 |

### `GET /api/public/qso/{token}`

```json
{ "code": 200, "data": {
    "callsign": "JA1ABC", "stationCallsign": "N0CALL", "band": "40m", "mode": "FT8",
    "qsoTimeUtc": "2026-10-18T06:30:00", "rstSent": "59", "rstRecv": "58", "country": "Japan",
    "subdivision": "关东", "subdivisionEn": "Kanto",

    "confirmed": true, "confirmedAt": "2026-10-18T10:30:00", "confirmSource": "PUBLIC_LINK",
    "confirmNote": "良好通联，73", "cardNeed": "1",

    "signed": false, "qslSent": "N", "qslRcvd": "", "qslRcvdVia": "",
    "peerAntenna": "Vertical 1/4λ" } }
```

- `subdivision` / `subdivisionEn` 是 1.10.0 新增的只读派生字段（同 8.2）：中国行如
  `江西省` / `Jiangxi`（跨区操作为 `5 区` / `Zone 5`），日本行如 `关东` / `Kanto`；港澳台等未覆盖实体为 `null`，
  页面在这一行显示 `—`（后端把 `null` 兜底成空串时按空串处理）；
- `confirmed` / `signed` 是两个**独立布尔量**，不要用一个推另一个；
- 字符串字段恒定存在（后端把 null 兜底成空串）；时间字段未发生时不返回，按布尔量判断即可。

### `POST /api/public/qso/{token}/confirm`

```json
{ "callsign": "JA1ABC", "rstSent": "59", "rstRecv": "58",
  "antenna": "Vertical 1/4λ", "note": "良好通联，73", "cardNeed": "Y" }
```

| 字段 | 说明 |
| --- | --- |
| `callsign` | 必填，须与记录中的对方呼号一致 |
| `rstSent` / `rstRecv` | 对方视角的 RST，服务端会**按相反方向**写入（对方发的 → 我方 `rst_recv`） |
| `antenna` | 对方的天馈，写入 `peer_antenna`，导出为 ADIF 标准字段 `ANTENNA` |
| `note` | 对方留言，写入 `confirm_note`，导出为 `APP_GBQLOG_CONFIRM_NOTE` |
| `cardNeed` | 老版本语义 `0` 无需 / `1` 需要 / `2` 先前已交换；同时接受 `Y`/`N`/`需要`/`不需要` 并归一为 `1`/`0` |

重复确认返回 `400 该通联已确认，无需重复操作`。

### `POST /api/public/qso/{token}/sign`

```json
{ "callsign": "JA1ABC", "qslVia": "B", "note": "卡片已签收" }
```

全部字段可省略（纯一键签收）。`qslVia` 取 `B`/`D`/`E`/`M`（也接受 `BUREAU`/`DIRECT`/`卡片局` 等写法），
写入寄出卡的 `qsl_via`。

**只动寄出卡，不动「我收到了对方的卡」**（1.9.2 起）：

| 字段 / 行 | 签收时的行为 |
| --- | --- |
| `qso.signed_at` | 为空则写入当前 UTC；已有值保持 |
| `qso.qsl_rcvd / qsl_rcvd_date / qsl_rcvd_via` | **完全不写**——那是「我收到对方的卡」，由 QSL 卡片页人工登记 |
| `qsl_card`（`direction='OUT'`） | 未 `SIGNED` 的寄出卡一律置 `SIGNED`（含 `PENDING`/`SENT`/`IGNORED`/`CANCELLED`——签收是更强的证据）；缺 `sentAt` 时补当前时间；已 `SIGNED` 的跳过 |
| `qsl_card`（`direction='IN'`） | **不动**（`IN` 只允许 `EXPECTED/REQUESTED/RECEIVED/CANCELLED`，置 `SIGNED` 是非法态） |

呼号不一致返回 `400 呼号与记录不匹配`；成功后审计 `QSO_PUBLIC_SIGN`。

### 公开链接令牌（v2，1.9.2 起）

`token` 由 `QsoTokenService` 签发，无数据库存储、不可枚举：

```
base64url("v2.<qsoId>.<签发秒>.<hmac>")
```

| 项 | 说明 |
| --- | --- |
| 签名 | HMAC-SHA256（`GBQLOG_QSO_TOKEN_SECRET`），定长比较防时序侧信道 |
| 有效期 | `gbqlog.qso-token-ttl-seconds`（环境变量 `GBQLOG_QSO_TOKEN_TTL_SECONDS`），默认 2592000 秒 = 30 天 |
| 篡改 | 改 `qsoId` 或改时间戳都会让签名对不上 → `400 链接无效或已过期` |
| 超期 | `400 链接已过期，请向对方索取新的链接` |
| 时钟偏移 | 签发时间比服务器时间超前 300 秒以上视为伪造 |
| 旧格式（v1） | `base64url("<qsoId>.<hmac>")`，**不带时间因子**；只有配置了 `GBQLOG_QSO_TOKEN_LEGACY_SECRET` 且 `GBQLOG_QSO_TOKEN_LEGACY_ENABLED` 未关闭时才用该旧密钥验签，否则 `400 该链接已停用，请向对方索取新链接` |

升级到 1.9.2 后，1.9.1 及更早签发的链接默认**全部失效**（密钥没变但格式不再是 v2，
且旧格式校验默认关闭）。需要让存量链接继续可用时，把旧密钥填进
`GBQLOG_QSO_TOKEN_LEGACY_SECRET`，确认存量链接都换新后清空该配置。

### `POST /api/public/qso/{token}/address-mail`

等价于老版本的 `getAddressEmail`，但收紧了凭据与频率。

```json
{ "email": "ja1abc@example.com" }
```

| 规则 | 说明 |
| --- | --- |
| 凭据 | 必须持有有效的 QSO 签名令牌，不能再裸发 |
| 邮箱 | 正则校验，不合法返回 400 |
| 频率 | 同一令牌每小时最多 3 次，超出返回 429 |
| 内容 | 取 `station.address`（未填则退回 `station.qth`），附呼号与本次通联信息 |
| 未配 SMTP | 返回 503「本站尚未配置邮件服务」，**不假装成功** |
| 审计 | 记 `PUBLIC_ADDRESS_MAIL`，邮箱在日志里脱敏（`ja***@example.com`） |

### 公开日志簿（免认证浏览）

对应老版本首页免登录的通联列表。只暴露 `visibility = PUBLIC` 的日志簿，
响应字段走白名单，**不含**邮箱、备注、地址、精确经纬度。

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/public/logbooks` | 公开日志簿列表（id / 名称 / 台站呼号 / 网格 / QSO 数） |
| `GET` | `/api/public/logbooks/{id}/qso` | 分页通联列表，支持 `callsign`（前缀）/ `band` / `mode` / `page` / `size` |

`GET /api/public/logbooks/3/qso?band=20m&page=1&size=30` 的响应：

```json
{
  "logbookId": 3,
  "logbookName": "公开测试日志",
  "records": [
    {
      "id": 12,
      "callsign": "BG5IOW",
      "country": "China",
      "band": "40m",
      "mode": "FT8",
      "submode": "",
      "qsoTimeUtc": "2026-10-18T06:30:00",
      "rstSent": "599",
      "rstRecv": "599",
      "grid": "PL09",
      "stationCallsign": "N0CALL",
      "confirmed": false
    }
  ],
  "total": 1, "page": 1, "size": 30
}
```

- 私有（`PRIVATE`）日志簿返回 `code=404`，不区分「不存在」与「未公开」；
- `size` 上限 200，防止被当作爬取接口；
- 前端入口：`/public/log`、`/public/log/{id}`，日志簿页有「公开链接」按钮一键复制。

### ADIF 中的承载方式

「通联确认 / 卡片签收」在 ADIF 3.1.4 里**没有对应的标准字段**，因此按 ADIF 的扩展规范
`APP_<PROGRAMID>_<FIELD>` 自定义（第三方软件会忽略未知 `APP_` 字段而不是报错）：

| 导出标签 | 来源字段 | 说明 |
| --- | --- | --- |
| `<ANTENNA>` | `peer_antenna` | **对方**天馈（ADIF 标准字段） |
| `<MY_ANTENNA>` | `antenna` | 本方天馈（ADIF 标准字段） |
| `<APP_GBQLOG_CONFIRM_SOURCE>` | `confirm_source` | 确认来源 |
| `<APP_GBQLOG_CONFIRM_AT>` | `confirmed_at` | 确认时间（`yyyyMMddHHmmss`） |
| `<APP_GBQLOG_CONFIRM_NOTE>` | `confirm_note` | 对方确认留言 |
| `<APP_GBQLOG_SIGNED_AT>` | `signed_at` | 卡片签收时间 |
| `<APP_GBQLOG_CARD_NEED>` | `card_need` | 卡片需求 `0/1/2` |
| `<APP_GBQLOG_SUBDIVISION>` | `subdivision` | 细分地区中文值（1.10.0），如 `江西省`、`关东`；为空不写 |

导出时 `BAND` 统一小写（`20m`，符合 ADIF 枚举），`card_need` 统一为数值；
导入时按 `MY_ANTENNA → antenna`、`ANTENNA → peer_antenna` 分别落库。

## 13. 管理接口（`SYSTEM_ADMIN`）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/admin/users?keyword=&page=&size=` | 用户分页 |
| `PUT` | `/api/admin/users/{id}` | `{role, status}` |
| `POST` | `/api/admin/users/{id}/reset-password` | `{password}` |
| `DELETE` | `/api/admin/users/{id}` | 删除用户 |
| `GET` | `/api/admin/audit?action=&clientType=&actorType=&page=&size=` | 审计日志；`clientType` 可选 `WEB/ANDROID/MINIPROGRAM/API/WAVELOG/SYSTEM/UNKNOWN`，`actorType` 可选 `USER/EXTERNAL/SYSTEM/PUBLIC`。1.82.0 起请求头 `X-GBQ-Client` / `X-GBQ-Client-Version` 用于识别使用端（Web `web`、Android `android`、小程序 `miniprogram`）；API 令牌与 Wavelog 操作人统一 `OUT`，真实账号见 `actorAccount` |
| `GET` | `/api/admin/audit/export?format=txt\|json&limit=&days=&clientType=&actorType=` | 导出审计；JSON 含新字段，TXT 末尾追加使用端[版本]、操作人类型与真实账号 |
| `GET` | `/api/admin/audit` 返回字段（1.82.0 起） | `actorType`（`USER/EXTERNAL/SYSTEM/PUBLIC`）、`actorAccount`（第三方真实账号）、`clientType`（`WEB/ANDROID/MINIPROGRAM/API/WAVELOG/SYSTEM/UNKNOWN`）、`clientVersion`；第三方 API 令牌与 Wavelog 操作人的 `username` 固定为 `OUT` |
| `GET` | `/api/admin/stats` | 全局统计 |
| `GET` | `/api/admin/mail-settings` | 当前生效的 SMTP 配置（密码只回显「已设置」）；`source` = DB / ENV / NONE |
| `PUT` | `/api/admin/mail-settings` | `{host, port, username, password, from, ssl}`，存 `app_setting` 立即生效；host 留空=清除回落到环境变量；password 留空=保持不变、传 `-`=清除 |
| `POST` | `/api/admin/mail-settings/test` | `{email}` 用当前配置发一封测试邮件 |
| `GET` | `/api/admin/logbooks/orphans` | **孤儿日志簿**：成员表为空但确有 QSO 的簿，见 13.2 |
| `POST` | `/api/admin/logbooks/{id}/owner` | `{userId}` 把日志簿绑定给账号（写 OWNER）并按实际行数重算计数 |
| `POST` | `/api/admin/subdivision/backfill` | **细分地区回填**（1.10.0）：body 可选 `{maxRows, force}`，见 13.3 |
## 13.1 孤儿日志簿（历史交付脚本遗留）

交付脚本 / 整库 SQL 直插会留下「成员表一行都没有」的日志簿：数据在库里，
但普通用户连列表里都选不到。1.9.2 起导入/建站会自动补（补不到归属账号就留在这里），
也可以由管理员手工绑定。

```http
GET /api/admin/logbooks/orphans
Authorization: Bearer <SYSTEM_ADMIN accessToken>
```

```json
{ "code": 200, "data": [
  { "id": 1, "callsign": "N0CALL", "name": "N0CALL 主日志簿",
    "stationId": 2, "stationCallsign": "N0CALL",
    "qsoCount": 842, "declaredQsoCount": 0, "operatorCount": 0,
    "visibility": "PRIVATE", "createdAt": "2026-09-01T02:00:00" } ] }
```

| 字段 | 说明 |
| --- | --- |
| `qsoCount` | **实际行数** `COUNT(qso)`（交付脚本没走应用层，冗余计数不可信） |
| `declaredQsoCount` | `logbook.qso_count` 的旧值，两个数不一致即计数曾经漂移 |
| `operatorCount` | 恒为 0（这正是「孤儿」的定义） |

```http
POST /api/admin/logbooks/1/owner
Authorization: Bearer <SYSTEM_ADMIN accessToken>
Content-Type: application/json

{ "userId": 7 }
```

```json
{ "code": 200, "data": { "logbookId": 1, "userId": 7, "role": "OWNER", "qsoCount": 842 } }
```

- 已有成员时把该账号升为 `OWNER`，不会删掉其他成员；
- 绑定同时按实际行数重算 `qso_count`，审计 `LOGBOOK_OWNER_BIND`；
- 账号不存在或已停用 → `400 账号不存在或已停用`。

## 13.2 确认 / 签收链接（1.9.1 起两个链接各自独立）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| `GET` | `/api/qso/{id}/public-links` | `{confirmUrl, signUrl}`，由后端用 `GBQLOG_PUBLIC_URL` 拼完整地址；`signUrl = confirmUrl + /card` |
| `POST` | `/api/qso/{id}/send-link` | `{email, kind: confirm\|sign, note?}` 把链接发给对方邮箱；同一条通联同一类链接每小时限 6 封，审计 `QSO_LINK_SEND` |

> 公开页两个地址：`/public/qso/{token}` = 通联确认（+索取通信地址），
> `/public/qso/{token}/card` = 卡片签收。旧的三合一链接与老版本
> `/public/sign/{token}` 二维码仍然有效。

## 13.3 细分地区回填（1.10.0）

历史 QSO 的 `subdivision` / `subdivision_en` 由迁移 `V18`（按 `state` 兜底中国行）与
**启动幂等回填**在上线时补齐。规则改过、或想强制按呼号重算时，用这个端点手工触发。

```http
POST /api/admin/subdivision/backfill
Authorization: Bearer <SYSTEM_ADMIN accessToken>
Content-Type: application/json

{ "maxRows": 50000, "force": false }
```

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| `maxRows` | 否 | 本次最多处理多少行；缺省取 `gbqlog.subdivision.backfill.max-rows`（默认 50000） |
| `force` | 否 | 默认 `false` 只补 `subdivision IS NULL` 的行；`true` 时按呼号**重算非空行**（规则修正后用） |

```json
{ "code": 200, "data": { "scanned": 842, "updated": 0, "skipped": 842, "elapsedMs": 96 } }
```

| 字段 | 说明 |
| --- | --- |
| `scanned` | 本轮扫描行数 |
| `updated` | 实际写入两列的行数 |
| `skipped` | 结果未变化（已判定为空 / 重算结果相同）或单行解析失败的行数 |
| `elapsedMs` | 耗时（毫秒） |

- **幂等**：只补 `NULL`，连跑第二次 `updated` 为 0；
- **不写 `updated_at`**，不污染业务时间戳；
- 单行解析失败只计入 `skipped` 并记 `WARN`，不中断整批；
- 普通账号调用返回 **403**（`@PreAuthorize("hasRole('SYSTEM_ADMIN')")`）；
- 想彻底关掉启动回填：设 `GBQLOG_SUBDIVISION_BACKFILL_ENABLED=false`，之后只能由本端点触发。

## 14. 调用示例

```bash
BASE=http://localhost:8080/api

# 登录
TOKEN=$(curl -s -X POST $BASE/auth/login -H 'Content-Type: application/json' \
  -d '{"username":"admin","password":"admin123","encrypted":false}' | jq -r .data.accessToken)

# 我的日志簿
curl -s $BASE/logbooks -H "Authorization: Bearer $TOKEN" | jq '.data[0]'

# 新增 QSO
curl -s -X POST $BASE/logbooks/1/qso -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"logbookId":1,"callsign":"JA1ABC","mode":"FT8","qsoTimeUtc":"2026-10-18T06:30:00","freqMhz":7.074}' | jq

# 导出 ADIF
curl -s -o log.adi "$BASE/logbooks/1/adif/export" -H "Authorization: Bearer $TOKEN"
```

## 15. 错误示例

```json
// 参数校验失败
{ "code": 400, "message": "callsign: 对方呼号不能为空", "data": null }

// 无权限
{ "code": 403, "message": "没有权限执行该操作", "data": null }

// 令牌失效（HTTP 401）
{ "code": 401, "message": "登录状态已失效，请重新登录", "data": null }
```

前端拦截器行为：`code != 200` 弹错误提示；HTTP 401 时用 `refreshToken` 静默续期并重放请求，
续期失败则清理本地会话跳转登录页。
