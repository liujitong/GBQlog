# GBQlog · Amateur Radio Logbook System

> A ground-up rebuild of the N0CALL ham logbook manager (*hamlogbook*) —
> Spring Boot 3 + Vue 3 + MySQL 8, multi-operator collaboration, ADIF 3.1.4 interchange,
> one-command Docker deployment, and **direct migration from the legacy database**.

[中文说明](README.md) · [Documentation](#documentation) · [Changelog](CHANGELOG.md)

![Java](https://img.shields.io/badge/Java-21-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.5-brightgreen)
![Vue](https://img.shields.io/badge/Vue-3.5-42b883)
![MySQL](https://img.shields.io/badge/MySQL-8.x-00758f)
![License](https://img.shields.io/badge/License-MIT-blue)

---

## What it is

GBQlog records and manages amateur-radio QSOs and QSL card traffic for a single station or a
team, and exposes signed links so the *other* station can confirm a contact without an account.

Compared with the legacy system, the domain model is decoupled:

```
user ──┬── callsign ── station ── logbook ── members(role) ── QSO
       └── profile / QSL address / API tokens / preferences
```

- **One logbook per licensed callsign**; stations are QTH/operating-suffix entries inside that logbook. Operating suffixes such as
  `N0CALL/5` or `/P` are stored **per QSO** (`station_callsign`, `my_grid`), so LoTW can sign
  each group with the right certificate and exported ADIF stays faithful to the original.
- Two operators (e.g. N0CALL and BG5IOW) can write into the same logbook during a contest; every
  QSO keeps `operator_user_id` / `operator_callsign`, and statistics can be grouped per operator.

## Screenshots

| Dashboard | QSO log |
| --- | --- |

| Statistics | 3-D globe |
| --- | --- |

| QSL cards | LoTW sync |
| --- | --- |

| Stations & resources | Administration |
| --- | --- |

| Public log (no login) | Sign in |
| --- | --- |

## Features

| Area | Capability |
| --- | --- |
| Account & auth | Registration / login, JWT access + refresh rotation, BCrypt, RSA transport encryption, email codes, API tokens (`X-API-Token`, read-only or read-write), system administrator |
| Callsigns | The administrator registers a licensed callsign; the registering account becomes its owner (no approval workflow) |
| Stations | Multiple stations, Maidenhead grid, lat/lon, automatic DXCC / CQ / ITU resolution, callsign prefix/suffix used for operating callsigns |
| Logbooks | One per station (created automatically with the station), OWNER / OPERATOR / VIEWER roles, soft delete |
| QSO | Full ADIF 3.1.4 field set, paged search (callsign / band / mode / date / QSL state / keyword), sortable, CSV + ADIF export |
| DXCC | **All 346 entities with standard Chinese names** (中国 / 中国香港 / 中国澳门 / 中国台湾 / 黄岩岛 / 东沙群岛 / 南沙群岛 …), codes matched to the ADIF 3.1.4 enumeration; API returns both `countryZh` and `countryEn`; ADIF/CSV export in both languages; subdivisions to **31 Chinese provinces** and **10 Japanese call areas** merged into the DXCC cell |
| QSL | Two-way card state machine, bureau/direct/electronic/manager, tracking numbers, exchange ledger, card images |
| Statistics | Per-logbook and cross-logbook totals, band / mode / DXCC / month distributions, operator contribution, QSL and LoTW completion, ECharts |
| Map | Geographic distribution with a compliant Chinese basemap (Tencent LBS) and a vector fallback |
| Globe | three.js globe with one arc per QSO, band colours, hover details, country desk and client-side filters |
| LoTW | Upload a `.p12` certificate, server-side `SHA1withRSA` signing, direct upload to ARRL (**no TQSL needed**), download confirmations |
| Public confirm | Signed links let the other station confirm the QSO or sign the card — independent timestamps/sources — and request the station's mailing address by email |
| Public log | Public logbooks are browsable at `/public/log` without login, without exposing emails, notes, addresses or exact coordinates |
| Multi-client (1.80) | `wx_miniprogram/` WeChat mini-program for visitors (public log, QR/link entry, QSO confirmation, QSL card signing); `android/` native Kotlin + Compose admin app that connects to any self-hosted GBQlog server (server address is entered on the login screen, no hard-coded host); optional WeChat mini-program codes with web QR fallback |
| Integration | `POST /api/v1/qso` for N1MM / Logger32 / scripts; **Wavelog-compatible API** (`/index.php/api` v1 and `/api/v2`) for WLGate, WSJT-X, N1MM; OpenAPI 3 / Swagger UI |
| Ops | Flyway migrations, audit log, Docker Compose with health checks, backup & upgrade guides; **Admin → Data migration** imports new-schema scripts or a legacy hamlogbook dump directly |

## Stack

JDK 21 · Spring Boot 3.3.5 · Spring Security 6 · MyBatis-Plus 3.5.9 · Flyway 10 ·
MySQL 8 (prod) / H2 file DB (dev) · Vue 3.5 · Vite 6 · Element Plus · Pinia · vue-i18n · ECharts ·
three.js · Nginx · Docker Compose

## Quick start

```bash
# Backend (dev profile: H2 file DB, no MySQL needed)
cd backend && mvn spring-boot:run           # http://localhost:8080

# Frontend
cd frontend && npm install && npm run dev   # http://localhost:5173

# Production with Docker
cd docker
cp .env.example .env                        # set GBQLOG_PUBLIC_URL, DB and secret values
docker compose up -d --build                # http://<server-ip>:8088
```

The first visit opens a five-step setup wizard: **environment checks → admin account →
account mode (single admin / additional operators) → data (import legacy dump or start empty) →
DXCC**. No manual SQL is required. The legacy `mysqldump` and the 1.8.0 delivery package can both
be uploaded in the wizard.

Default admin (only when the environment does not override it): `admin / admin123` — change it
immediately. For slow networks, pass `MAVEN_MIRROR` / `NPM_REGISTRY` in `.env` when building.

## Legacy data migration

- **Database dump**: upload the old `mysqldump` in the setup wizard (or `POST /api/setup/import-sql`).
  Table/column mapping, UTC conversion and entity-name normalisation are described in
  [docs/维护/迁移指南.md](docs/维护/迁移指南.md).
- **Legacy database dump**: upload the old `logbook_*.sql` under *Admin → Data migration →
  Legacy logbook dump*, provide a registered station callsign, done in one transaction.
  Field mapping: [docs/维护/迁移指南.md](docs/维护/迁移指南.md).
- **QLog desktop**: upload `qlog.db` (SQLite) under *Logbooks → Import ADIF / QLog*; idempotent
  de-duplication. See [docs/技术/QLog导入.md](docs/技术/QLog导入.md).
- **ADIF**: any ADIF 3.1.4 file can be imported from the QSO page.

## Testing

```bash
cd backend  && mvn test          # 127 integration/unit tests (H2 + real Flyway)
cd frontend && npm run build     # production build

# End-to-end against a running instance
python tools/e2e_full.py --base http://localhost:8080 --password <admin-password>
# UI smoke (needs Edge/Chrome + puppeteer-core), see docs/README.md
node tools/ui_check.js && node tools/ui_flow.js && node tools/ui_mobile.js
```

The acceptance run covers the real 882-QSO TX-5DR log (import fidelity, de-duplication,
subdivision backfill, exports, statistics, QSL, public confirm, Wavelog v1/v2, LoTW, admin,
permissions) — results are recorded in [docs/README.md](docs/README.md).

## Documentation

- [docs/技术/系统架构.md](docs/技术/系统架构.md) — goals, role model, permissions
- [docs/技术/数据库设计.md](docs/技术/数据库设计.md) — schema, indexes, ADIF mapping
- [docs/维护/迁移指南.md](docs/维护/迁移指南.md) — legacy → new migration
- [docs/维护/部署运维.md](docs/维护/部署运维.md) — Docker, env vars, backup, upgrade
- [docs/技术/API与集成.md](docs/技术/API与集成.md) — REST API, push endpoint, public links
- [docs/README.md](docs/README.md) — feature parity matrix
- [docs/技术/Wavelog兼容API.md](docs/技术/Wavelog兼容API.md) — Wavelog-compatible endpoints
- [docs/README.md](docs/README.md) — legacy feature audit (source-based)
- [docs/技术/QLog导入.md](docs/技术/QLog导入.md) — `qlog.db` import
- [docs/README.md](docs/README.md) — acceptance test report
- [CHANGELOG.md](CHANGELOG.md)

## Credits

Design references: [Wavelog](https://github.com/wavelog/wavelog) (multi-operator permission
model, QSL flow), [QLog](https://github.com/foldynl/QLog) (desktop UX, `contacts` field layout)
and [TX-5DR](https://gitee.com/boybook/tx-5dr) (DXCC subdivision rules for China and Japan).

## License

[MIT](LICENSE) © 2026 GBQlog contributors