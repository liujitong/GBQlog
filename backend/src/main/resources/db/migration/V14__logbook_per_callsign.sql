-- ---------- 日志簿按「执照呼号」归一：一个呼号一本，名字不带任何前后缀 ----------
--
-- 改造前：台站存的是完整呼号（N0CALL/5），日志簿跟着台站走，
--         于是「几个台站就对应几个日志本」，同一呼号的通联被拆得七零八落。
-- 改造后：台站存「执照呼号本体 + 前缀/后缀」，日志簿按本体归一本
--         （uk_logbook_callsign 兜底），前后缀只是台站上的配置，
--         QSO 落库时才拼成完整呼号。
--
-- 本脚本全部使用 MySQL / H2 都能解析的写法（不用 UPDATE...JOIN、
-- 不用 SUBSTRING_INDEX），因为集成测试跑在 H2 上。

-- ---------- 1. 台站：拆出呼号本体与前后缀 ----------
-- 一条一列：H2 的 MySQL 模式解析不了「一次 ADD 多列 + AFTER」的写法
ALTER TABLE station ADD COLUMN base_callsign VARCHAR(32) NULL AFTER callsign;
ALTER TABLE station ADD COLUMN callsign_prefix VARCHAR(16) NULL AFTER base_callsign;
ALTER TABLE station ADD COLUMN callsign_suffix VARCHAR(16) NULL AFTER callsign_prefix;

-- 现有数据回填：N0CALL/5 -> 本体 N0CALL + 后缀 /5
UPDATE station
SET base_callsign = UPPER(TRIM(CASE
                                   WHEN LOCATE('/', callsign) > 0
                                       THEN SUBSTRING(callsign FROM 1 FOR LOCATE('/', callsign) - 1)
                                   ELSE callsign END))
WHERE base_callsign IS NULL;

UPDATE station
SET callsign_suffix = CONCAT('/', UPPER(TRIM(SUBSTRING(callsign FROM LOCATE('/', callsign) + 1))))
WHERE callsign_suffix IS NULL
  AND LOCATE('/', callsign) > 0;

-- ---------- 2. 日志簿：补上归属呼号（本体，不带前后缀） ----------
ALTER TABLE logbook
    ADD COLUMN callsign VARCHAR(32) NULL AFTER station_id;

UPDATE logbook
SET callsign = (SELECT st.base_callsign FROM station st WHERE st.id = logbook.station_id)
WHERE callsign IS NULL;

-- 兜底：日志簿的台站已被删掉时，退回用名字里第一段当呼号
-- （不用 SUBSTRING_INDEX，H2 没有这个函数）
UPDATE logbook
SET callsign = UPPER(TRIM(CASE
                              WHEN LOCATE(' ', name) > 0
                                  THEN SUBSTRING(name FROM 1 FOR LOCATE(' ', name) - 1)
                              ELSE name END))
WHERE callsign IS NULL;

-- ---------- 3. 同一呼号只留一本：保留 id 最小的那本，其余并入 ----------
-- 先把「旧 id -> 保留 id」的映射落进临时表，绕开 MySQL 的 1093
-- （不能在 UPDATE/DELETE 的子查询 FROM 里引用目标表）
CREATE TABLE tmp_logbook_keep AS
SELECT lb.id AS old_id, k.keep_id AS keep_id, lb.callsign AS callsign
FROM logbook lb
         JOIN (SELECT callsign, MIN(id) AS keep_id FROM logbook GROUP BY callsign) k
              ON k.callsign = lb.callsign;

UPDATE qso
SET logbook_id = (SELECT k.keep_id FROM tmp_logbook_keep k WHERE k.old_id = qso.logbook_id)
WHERE logbook_id IN (SELECT k.old_id FROM tmp_logbook_keep k WHERE k.old_id <> k.keep_id);

UPDATE qsl_card
SET logbook_id = (SELECT k.keep_id FROM tmp_logbook_keep k WHERE k.old_id = qsl_card.logbook_id)
WHERE logbook_id IN (SELECT k.old_id FROM tmp_logbook_keep k WHERE k.old_id <> k.keep_id);

-- 成员：并过去会撞唯一键 (logbook_id, user_id) 的行先删掉，其余改指向保留本
CREATE TABLE tmp_lbop_drop AS
SELECT op.id AS id
FROM logbook_operator op
         JOIN tmp_logbook_keep k ON k.old_id = op.logbook_id
         JOIN logbook_operator keep ON keep.logbook_id = k.keep_id AND keep.user_id = op.user_id
WHERE k.old_id <> k.keep_id;

DELETE FROM logbook_operator WHERE id IN (SELECT d.id FROM tmp_lbop_drop d);
DROP TABLE tmp_lbop_drop;

UPDATE logbook_operator
SET logbook_id = (SELECT k.keep_id FROM tmp_logbook_keep k WHERE k.old_id = logbook_operator.logbook_id)
WHERE logbook_id IN (SELECT k.old_id FROM tmp_logbook_keep k WHERE k.old_id <> k.keep_id);

DELETE FROM logbook
WHERE id IN (SELECT k.old_id FROM tmp_logbook_keep k WHERE k.old_id <> k.keep_id);

DROP TABLE tmp_logbook_keep;

-- 名字统一成呼号本体：历史库里可能是「N0CALL/5 主日志簿」这类带后缀的写法
UPDATE logbook
SET name = callsign
WHERE callsign IS NOT NULL;

CREATE UNIQUE INDEX uk_logbook_callsign ON logbook (callsign);

-- ---------- 4. 下线呼号审批：系统管理员即呼号所有者，呼号改为预先配置 ----------
DROP TABLE IF EXISTS callsign_application;
