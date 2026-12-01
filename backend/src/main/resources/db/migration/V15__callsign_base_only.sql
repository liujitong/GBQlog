-- ---------- 呼号表只存执照呼号本体 ----------
--
-- V14 之后，呼号的所有权只认本体（N0CALL），前后缀是台站上的配置。
-- 老库里 callsign 表可能还留着 N0CALL/5 这类带后缀的行——新接口会拒绝
-- 带斜杠的呼号，这些行既建不了台站又会在列表里造成困惑，这里收拢掉。

-- 1) 找出所有带后缀的行，以及它们对应的本体行（本体行可能不存在）
CREATE TABLE tmp_callsign_base AS
SELECT c.id AS suffixed_id,
       (SELECT k.id
        FROM callsign k
        WHERE k.callsign = UPPER(TRIM(SUBSTRING(c.callsign FROM 1 FOR LOCATE('/', c.callsign) - 1)))
          AND k.id <> c.id
        LIMIT 1) AS base_id,
       UPPER(TRIM(SUBSTRING(c.callsign FROM 1 FOR LOCATE('/', c.callsign) - 1))) AS base_callsign
FROM callsign c
WHERE LOCATE('/', c.callsign) > 1;

-- 2) 还挂在这些行上的台站，改挂到本体行
UPDATE station s
SET s.callsign_id = (SELECT t.base_id FROM tmp_callsign_base t WHERE t.suffixed_id = s.callsign_id)
WHERE s.callsign_id IN (SELECT t.suffixed_id FROM tmp_callsign_base t WHERE t.base_id IS NOT NULL);

-- 3) 本体行已存在的：删掉带后缀的行；不存在的：直接改名成本体
DELETE FROM callsign
WHERE id IN (SELECT t.suffixed_id FROM tmp_callsign_base t WHERE t.base_id IS NOT NULL);

UPDATE callsign c
SET c.callsign = (SELECT t.base_callsign FROM tmp_callsign_base t WHERE t.suffixed_id = c.id)
WHERE c.id IN (SELECT t.suffixed_id FROM tmp_callsign_base t WHERE t.base_id IS NULL);

DROP TABLE tmp_callsign_base;
