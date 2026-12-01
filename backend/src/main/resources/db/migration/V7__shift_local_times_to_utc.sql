-- ============================================================
-- V7 · 历史时间字段统一为 UTC
--
-- 问题：
--   1.2.0 及更早，除 StatService 外，后端所有取当前时间的地方都写成
--   `LocalDateTime.now()`，取的是 JVM 时区（部署时 TZ=Asia/Shanghai）。
--   于是这些字段存的是**东八区时间**，而前端按「库里是 UTC」的约定又加了 8 小时，
--   审计日志里的时间会跑到未来 8 小时（例如本地 17:49 记录显示成次日 01:49）。
--
--   代码侧已统一改为 `Times.now()`（固定 UTC）。本迁移把**已经写坏的历史行**
--   回退 8 小时，让新旧数据口径一致。
--
-- 注意：
--   1. 只有 `qso.qso_time_utc` 一直是真 UTC（由前端把本地时间换算后提交），
--      所以**不动它**；其余 datetime 列全由 Java 的 now() 写入，一律回退。
--   2. 本迁移按「1.2.1 之前的数据都是本地时间」的前提编写。
--      若你曾手工修正过某些行，请先备份再执行（或跳过本迁移）。
--   3. 用 TIMESTAMPADD 而不是 DATE_SUB，因为 MySQL 与 H2(MODE=MySQL) 都支持前者，
--      dev profile 与集成测试同样会执行这条迁移。
-- ============================================================

-- 账号与权限
UPDATE api_token SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE api_token SET expires_at = TIMESTAMPADD(HOUR, -8, expires_at) WHERE expires_at IS NOT NULL;
UPDATE api_token SET last_used_at = TIMESTAMPADD(HOUR, -8, last_used_at) WHERE last_used_at IS NOT NULL;

UPDATE app_user SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE app_user SET updated_at = TIMESTAMPADD(HOUR, -8, updated_at) WHERE updated_at IS NOT NULL;
UPDATE app_user SET last_login_at = TIMESTAMPADD(HOUR, -8, last_login_at) WHERE last_login_at IS NOT NULL;

UPDATE email_code SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE email_code SET expires_at = TIMESTAMPADD(HOUR, -8, expires_at) WHERE expires_at IS NOT NULL;

UPDATE user_setting SET updated_at = TIMESTAMPADD(HOUR, -8, updated_at) WHERE updated_at IS NOT NULL;
UPDATE user_address SET updated_at = TIMESTAMPADD(HOUR, -8, updated_at) WHERE updated_at IS NOT NULL;
UPDATE app_setting SET updated_at = TIMESTAMPADD(HOUR, -8, updated_at) WHERE updated_at IS NOT NULL;

-- 呼号与台站
UPDATE callsign SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE callsign_application SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE callsign_application SET reviewed_at = TIMESTAMPADD(HOUR, -8, reviewed_at) WHERE reviewed_at IS NOT NULL;

UPDATE station SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE station SET updated_at = TIMESTAMPADD(HOUR, -8, updated_at) WHERE updated_at IS NOT NULL;
UPDATE device SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE device SET updated_at = TIMESTAMPADD(HOUR, -8, updated_at) WHERE updated_at IS NOT NULL;
UPDATE frequency_preset SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE frequency_preset SET updated_at = TIMESTAMPADD(HOUR, -8, updated_at) WHERE updated_at IS NOT NULL;

-- 日志簿与通联
UPDATE logbook SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE logbook SET updated_at = TIMESTAMPADD(HOUR, -8, updated_at) WHERE updated_at IS NOT NULL;
UPDATE logbook_operator SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;

-- 注意：qso.qso_time_utc 一直是 UTC，绝不能动
UPDATE qso SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE qso SET updated_at = TIMESTAMPADD(HOUR, -8, updated_at) WHERE updated_at IS NOT NULL;
UPDATE qso SET confirmed_at = TIMESTAMPADD(HOUR, -8, confirmed_at) WHERE confirmed_at IS NOT NULL;
UPDATE qso SET signed_at = TIMESTAMPADD(HOUR, -8, signed_at) WHERE signed_at IS NOT NULL;
UPDATE qso SET lotw_sent_at = TIMESTAMPADD(HOUR, -8, lotw_sent_at) WHERE lotw_sent_at IS NOT NULL;

-- QSL 卡片
UPDATE qsl_card SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE qsl_card SET updated_at = TIMESTAMPADD(HOUR, -8, updated_at) WHERE updated_at IS NOT NULL;
UPDATE qsl_card SET sent_at = TIMESTAMPADD(HOUR, -8, sent_at) WHERE sent_at IS NOT NULL;
UPDATE qsl_card SET received_at = TIMESTAMPADD(HOUR, -8, received_at) WHERE received_at IS NOT NULL;
UPDATE qsl_card SET signed_at = TIMESTAMPADD(HOUR, -8, signed_at) WHERE signed_at IS NOT NULL;
UPDATE card_exchange SET updated_at = TIMESTAMPADD(HOUR, -8, updated_at) WHERE updated_at IS NOT NULL;

-- LoTW
UPDATE lotw_cert SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE lotw_cert SET updated_at = TIMESTAMPADD(HOUR, -8, updated_at) WHERE updated_at IS NOT NULL;
UPDATE lotw_cert SET last_upload = TIMESTAMPADD(HOUR, -8, last_upload) WHERE last_upload IS NOT NULL;
UPDATE lotw_account SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE lotw_account SET updated_at = TIMESTAMPADD(HOUR, -8, updated_at) WHERE updated_at IS NOT NULL;
UPDATE lotw_account SET last_download = TIMESTAMPADD(HOUR, -8, last_download) WHERE last_download IS NOT NULL;

-- 审计与迁移记录
UPDATE audit_log SET created_at = TIMESTAMPADD(HOUR, -8, created_at) WHERE created_at IS NOT NULL;
UPDATE migration_run SET started_at = TIMESTAMPADD(HOUR, -8, started_at) WHERE started_at IS NOT NULL;
UPDATE migration_run SET finished_at = TIMESTAMPADD(HOUR, -8, finished_at) WHERE finished_at IS NOT NULL;
