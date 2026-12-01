# 10 · 从 QLog 导入日志

GBQlog 可以直接读 QLog 桌面版的日志库 `qlog.db`，不需要先导出 ADIF。

## 1. 文件在哪

QLog 的库固定在用户目录下：

| 系统 | 路径 |
| --- | --- |
| Windows | `%LOCALAPPDATA%\hamradio\QLog\qlog.db` |
| macOS | `~/Library/Application Support/hamradio/QLog/qlog.db` |
| Linux | `~/.local/share/hamradio/QLog/qlog.db` |

Windows 上把 `%LOCALAPPDATA%` 粘到资源管理器地址栏即可。建议**先退出 QLog 再复制**
一份出来（SQLite 运行中可能有 `-wal` 未合并），GBQlog 只读你上传的副本。

## 2. 怎么导

界面上：进入某个日志簿 → **导入** → 选择 `qlog.db` → 开始导入。
文件后缀是 `.db` / `.sqlite` 时自动走 QLog 通道，ADIF 内容框会置灰。

接口上：

```bash
curl -X POST http://localhost:8088/api/logbooks/1/qlog/import \
  -H "Authorization: Bearer $TOKEN" \
  -F file=@qlog.db -F skipDuplicates=true
```

返回体与 ADIF 导入同结构（`imported` / `duplicated` / `failed` / `preview`），
`messages[0]` 会先说明「已从 qlog.db 读取 N 条通联」。

## 3. 字段怎么对

QLog 的 `contacts` 表基本就是 ADIF 标签的小写形式，映射关系如下（只列有实际差别的）：

| qlog.db 列 | 落到 GBQlog |
| --- | --- |
| `start_time` / `end_time` | `qso_time_utc`；带偏移的 ISO 串统一换算成 UTC |
| `callsign` | `callsign`（统一大写） |
| `freq` / `freq_rx` | `freq_mhz` / `freq_rx_mhz` |
| `band` / `mode` / `submode` | 原样；`band` 为空时按频率推导 |
| `rst_sent` / `rst_rcvd` | `rst_sent` / `rst_rcv` |
| `tx_pwr` | `tx_power`（W） |
| `dxcc` / `country` / `cont` / `cqz` / `ituz` / `pfx` | 原样；`country` 会过一遍实体归一（`Taiwan` → 中国台湾） |
| `gridsquare` | `grid` |
| `state` | 中国实体**不写**（由呼号判中文省名），外国实体原样保留 |
| `qsl_*` / `lotw_*` / `eqsl_*` | 卡片与上传状态，`Y/N` 原样 |
| `comment` / `notes` / `qslmsg` | 备注 / 详细笔记 |
| `operator` | 该条 QSO 的操作呼号（`N0CALL/5` 这类会保留） |
| `station_callsign` | 台站呼号候选 |
| `my_rig` / `my_antenna` / `my_gridsquare` | 本台设备 / 天馈 / 网格 |

QLog 里其他 100 多个标准 ADIF 字段（`sota_ref`、`pota_ref`、`wwff_ref`、
`contest_id`、`sat_name` 等）按同名规则一并带过来。

## 4. 常见问题

| 现象 | 原因与处理 |
| --- | --- |
| 「这不是 QLog 的数据库文件（qlog.db 是 SQLite 格式）」 | 传成了 `.adi`。ADIF 备份请用「导入 ADIF」，两者通道不同。 |
| 「读取 qlog.db 失败……含 contacts 表」 | 选错文件（例如 QLog 的配置库）。认准 40~80MB 的那个 `qlog.db`。 |
| 导入条数比 QLog 里看到的少 | 打开「跳过重复」时，同呼号 + 同波段 + 同模式 + 同时间（1 分钟内）只留一条；重跑同一份库也因此幂等。 |
| 时间比 QLog 里早/晚 8 小时 | 本站一律存 UTC，界面按浏览器时区显示。QLog 里显示的是本地时间，换算后自然差 8 小时。 |
| 想要「只导某个时间段」 | 暂不支持条件过滤；可先在 QLog 里按日期导出 ADIF 再导入，或导入后按日期筛选删除。 |

## 5. 与老版本迁移的区别

| | 老版本（hamlogbook）迁移 | QLog 导入 |
| --- | --- | --- |
| 入口 | 系统管理 → 旧库迁移 | 日志簿 → 导入 |
| 数据源 | MySQL（JDBC 直连） | SQLite（上传文件） |
| 内容 | 用户、呼号、台站、设备、日志簿、QSO、QSL 全套 | 只有 QSO |
| 台站/呼号 | 按老库 `station` 表逐台映射 | 台站沿用目标日志簿，`operator` 落到 QSO 操作呼号 |
