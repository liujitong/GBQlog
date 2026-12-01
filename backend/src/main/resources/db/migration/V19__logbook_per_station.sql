-- ---------- 日志簿改为「一个台站一本」 ----------
--
-- 历史：V14 把日志簿按「执照呼号本体」归成一本（uk_logbook_callsign），
--       同一呼号的多个台站共用一本，网格 / 分区 / IOTA 这些台站元数据
--       只能取建簿时那一台，QSO 的台站信息与簿的台站信息会对不上。
-- 现在：每个台站各自一本（uk_logbook_station），logbook.callsign 允许重复；
--       台站元数据跟着 QSO 走，LoTW 分组也就有了准确的网格与分区。
--
-- 写法约束：MySQL 8 与 H2(MODE=MySQL) 都要能跑，因此不用 UPDATE...JOIN、
--           不用 SUBSTRING_INDEX。除「删旧唯一索引」这一条 DDL 外，
--           其余语句都带存在性判断，重复执行不会产生副作用。

-- ---------- 1. 放开「一个呼号只准一本」 ----------
-- MySQL 8 的 DROP INDEX 不支持 IF EXISTS，而 H2 能解析 ALTER TABLE ... DROP INDEX，
-- 所以统一用后者（版本脚本本身只执行一次）。
ALTER TABLE logbook DROP INDEX uk_logbook_callsign;

-- ---------- 2. 给还没有日志簿的台站各建一本 ----------
-- callsign 取台站呼号的本体：优先 base_callsign，老数据没有时按 '/' 切第一段；
-- name 取台站名，为空退回呼号；description 留空，不写默认长文案。
INSERT INTO logbook (station_id, callsign, name, description, visibility, created_by, qso_count, created_at, updated_at)
SELECT st.id,
       COALESCE(NULLIF(TRIM(UPPER(st.base_callsign)), ''),
                UPPER(TRIM(CASE
                               WHEN LOCATE('/', st.callsign) > 0
                                   THEN SUBSTRING(st.callsign FROM 1 FOR LOCATE('/', st.callsign) - 1)
                               ELSE st.callsign END))),
       COALESCE(NULLIF(TRIM(st.name), ''), st.callsign),
       NULL,
       'PRIVATE',
       st.owner_user_id,
       0,
       CURRENT_TIMESTAMP,
       CURRENT_TIMESTAMP
FROM station st
WHERE NOT EXISTS (SELECT 1 FROM logbook lb WHERE lb.station_id = st.id);

-- ---------- 3. QSO 重指到「自己台站的那一本」 ----------
-- 用子查询而不是 JOIN UPDATE；MIN(id) 兜住极端情况下同一台站多本的历史数据。
UPDATE qso
SET logbook_id = (SELECT MIN(lb.id) FROM logbook lb WHERE lb.station_id = qso.station_id)
WHERE qso.station_id IS NOT NULL
  AND EXISTS (SELECT 1 FROM logbook lb WHERE lb.station_id = qso.station_id);

-- ---------- 4. 卡片跟着它的 QSO 走（没有 qso_id 的保留原值） ----------
UPDATE qsl_card
SET logbook_id = (SELECT q.logbook_id FROM qso q WHERE q.id = qsl_card.qso_id)
WHERE qsl_card.qso_id IS NOT NULL
  AND EXISTS (SELECT 1 FROM qso q WHERE q.id = qsl_card.qso_id);

-- ---------- 5. 成员：建簿人补一行 OWNER（已有成员的不动） ----------
INSERT INTO logbook_operator (logbook_id, user_id, role, created_at)
SELECT lb.id, lb.created_by, 'OWNER', CURRENT_TIMESTAMP
FROM logbook lb
WHERE lb.created_by IS NOT NULL
  AND NOT EXISTS (SELECT 1 FROM logbook_operator op
                  WHERE op.logbook_id = lb.id AND op.user_id = lb.created_by);

-- ---------- 6. 按实际行数重算 qso_count ----------
-- 重指之后簿与 QSO 的归属变了，冗余计数必须跟着重算（口径同 V16）。
UPDATE logbook
SET qso_count = (
    SELECT COUNT(*) FROM qso WHERE qso.logbook_id = logbook.id AND qso.deleted = FALSE
);

-- ---------- 7. 一个台站只能有一本 ----------
-- 旧的「多余日志簿」不删除：它们可能还挂着 QSO（台站已不存在的孤儿簿），
-- 删掉会把数据一起带走；留着也不会再有 QSO 指向它们。
CREATE UNIQUE INDEX uk_logbook_station ON logbook (station_id);
