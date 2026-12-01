-- 日志簿上的 qso_count 是冗余计数，只在应用写入 QSO 时才递增。
-- 两条路径绕过了它：①V14 把多本日志簿合并成一本，被保留的那本只留下自己的旧计数；
-- ②向导整段导入数据库 SQL，直接插表不走应用层。
-- 这里统一按 qso 实际行数重算一遍，让列表/看板上的数字与真实 QSO 数一致。
UPDATE logbook
SET qso_count = (
    SELECT COUNT(*) FROM qso WHERE qso.logbook_id = logbook.id AND qso.deleted = FALSE
);
