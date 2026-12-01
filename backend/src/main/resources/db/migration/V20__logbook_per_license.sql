-- ---------- 日志簿回归「一个执照呼号一本」 ----------
--
-- 1.13 曾把日志簿改成一站一本（uk_logbook_station），1.17 起改回按执照呼号：
--   * 日志簿 = 执照呼号的管理单位（一个呼号一本）；
--   * 台站 = 该呼号下「地址 + 操作呼号（/5、/P 等）」的集合，多台站共用一本；
--   * QSO 仍保留 station_id，记录这次是在哪个台站、用哪个操作呼号发的。
--
-- 本脚本只做结构变更（放开 station_id 唯一、去掉级联外键）；同一呼号下
-- 多余日志簿的合并由启动时的 LogbookConsolidator 完成——要跨 qso / qsl_card /
-- card_exchange / logbook_operator 搬数据，SQL 在 H2 与 MySQL 上的写法不统一，
-- 放 Java 里做才能保证两边一致且幂等。
--
-- 保留 station_id 列且仍为 NOT NULL：它现在只是「这本簿的代表台站」，
-- 便于老代码/老客户端有值可读；真实归属由 logbook.callsign 决定。

-- 1. 去掉「一个台站一本」的唯一索引
ALTER TABLE logbook DROP INDEX uk_logbook_station;

-- 2. 去掉台站外键：删除台站不应级联删掉整本日志簿
ALTER TABLE logbook DROP CONSTRAINT fk_logbook_station;