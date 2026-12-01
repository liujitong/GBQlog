-- ============================================================
-- 卡片签收语义修正 + DXCC 元信息表补齐
--
-- 【卡片语义】收卡与寄卡不是同一件事：
--   * 收卡（direction = 'IN'）：别人寄给我的卡，本人收到即本人签收，
--     RECEIVED 就是终态，不存在更细的"SIGNED"。
--   * 寄卡（direction = 'OUT'）：我寄出去等对方收，只有它才有 SIGNED
--     （对方已签收），用来统计"谁还没签收"（SENT 且未 SIGNED）。
--
-- 旧版本允许来卡走 RECEIVED → SIGNED，导致 qso.signed_at 被来卡污染，
-- 全盘统计的"签收数"实际混进了一半来卡。这里统一纠正。
-- ============================================================

-- ---------- 1. 来卡的 SIGNED 退回 RECEIVED ----------
-- 收到时间沿用原签收时间（实物到手的那一刻），签收人字段对来卡无意义，清空
UPDATE qsl_card
   SET received_at = COALESCE(received_at, signed_at)
 WHERE direction = 'IN' AND status = 'SIGNED';

UPDATE qsl_card
   SET status = 'RECEIVED', signed_at = NULL, signed_by = NULL
 WHERE direction = 'IN' AND status = 'SIGNED';

-- ---------- 2. 清掉由来卡写入的 qso.signed_at ----------
-- 只有寄出卡对方签收才应写 qso.signed_at
UPDATE qso
   SET signed_at = NULL
 WHERE signed_at IS NOT NULL
   AND id IN (SELECT qso_id FROM qsl_card WHERE direction = 'IN' AND qso_id IS NOT NULL)
   AND NOT EXISTS (
        SELECT 1 FROM qsl_card c
         WHERE c.qso_id = qso.id AND c.direction = 'OUT' AND c.status = 'SIGNED');

-- ---------- 3. dxcc_meta 单行表（V9 已建表，这里保证老库升级后也有） ----------
-- 用派生表而不是 FROM DUAL，MySQL 与 H2（测试用）都能跑
INSERT INTO dxcc_meta (id, status, message)
SELECT 1, 'PENDING', '尚未检查更新' FROM (SELECT 1 AS x) t
 WHERE NOT EXISTS (SELECT 1 FROM dxcc_meta WHERE id = 1);
