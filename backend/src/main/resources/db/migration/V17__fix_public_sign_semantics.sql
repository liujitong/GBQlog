-- ============================================================
-- V17: 公开签收语义订正（P0-1 的历史数据部分）
--
-- 【背景】1.9.1 及更早的 QsoService.signPublic 把「对方签收了我寄出的卡」
-- 写成了「我收到了对方的卡」：
--   1) qso.qsl_rcvd / qsl_rcvd_date / qsl_rcvd_via 被置成"已收到"；
--   2) direction='IN' 的来卡被置为 SIGNED —— 这是状态机非法态，
--      QslService 人工路径明确禁止（IN 只允许 EXPECTED/REQUESTED/RECEIVED/CANCELLED）。
--
-- 【本次只做"明显可判定"的订正】，判定条件与理由：
--
--   A. 来卡 SIGNED → RECEIVED
--      凡 direction='IN' AND status='SIGNED' 的行都是那条 bug 路径写出来的：
--      人工接口根本不允许这个流转，所以不存在"合法写入"的可能。处理方式与
--      V10 完全一致（收到时间沿用原签收时间，签收人字段对来卡无意义，清空）。
--
--   B. qso.qsl_rcvd='Y' 回退为 'N'
--      只挑同时满足以下四条的行，避免误伤"真的收到了对方卡片"的记录：
--        1. qsl_rcvd='Y'                          —— 需要被订正的值；
--        2. qso.signed_at IS NOT NULL             —— 走过签收流程（bug 会写它）；
--        3. 该 QSO 存在 direction='IN' 且仍为 'SIGNED' 的来卡
--                                                 —— 这是上述 bug 的唯一指纹，人工路径写不出来；
--        4. 该 QSO 不存在任何 status='RECEIVED' 的来卡
--                                                 —— 存在就说明本人确实登记过"收到来卡"，
--                                                    此时 qsl_rcvd='Y' 是对的，一律不碰。
--      说明：更早（V10 之前）被 bug 写脏的来卡已被 V10 转成 RECEIVED，
--      已无法与"真实收卡"区分，故不在本次订正范围内 —— 宁可少改，不可错改。
--
-- 【可还原】所有被订正的行先落进 v17_sign_fix_backup（kind + 行 id + 旧值）：
--      kind = 'CARD_IN_SIGNED' → 还原 qsl_card 的 status/signed_at/signed_by/received_at
--      kind = 'QSO_QSL_RCVD'   → 还原 qso 的 qsl_rcvd/qsl_rcvd_date/qsl_rcvd_via
--   还原 SQL 见文件末尾注释。
--
-- 【可重放】首句 DROP TABLE IF EXISTS，整脚本重复执行结果一致（第二次 0 行受影响）。
-- ============================================================

DROP TABLE IF EXISTS v17_sign_fix_backup;

CREATE TABLE v17_sign_fix_backup (
    kind              VARCHAR(20) NOT NULL,
    row_id            BIGINT      NOT NULL,
    old_status        VARCHAR(16),
    old_signed_at     DATETIME,
    old_signed_by     VARCHAR(64),
    old_received_at   DATETIME,
    old_qsl_rcvd      VARCHAR(1),
    old_qsl_rcvd_date DATE,
    old_qsl_rcvd_via  VARCHAR(8),
    fixed_at          DATETIME    NOT NULL
);

-- ---------- 1. 先备份，再订正（顺序不能反，订正后条件就不成立了） ----------

INSERT INTO v17_sign_fix_backup
    (kind, row_id, old_status, old_signed_at, old_signed_by, old_received_at, fixed_at)
SELECT 'CARD_IN_SIGNED', id, status, signed_at, signed_by, received_at, CURRENT_TIMESTAMP
  FROM qsl_card
 WHERE direction = 'IN' AND status = 'SIGNED';

INSERT INTO v17_sign_fix_backup
    (kind, row_id, old_qsl_rcvd, old_qsl_rcvd_date, old_qsl_rcvd_via, fixed_at)
SELECT 'QSO_QSL_RCVD', q.id, q.qsl_rcvd, q.qsl_rcvd_date, q.qsl_rcvd_via, CURRENT_TIMESTAMP
  FROM qso q
 WHERE q.qsl_rcvd = 'Y'
   AND q.signed_at IS NOT NULL
   AND EXISTS (SELECT 1 FROM qsl_card c
                WHERE c.qso_id = q.id AND c.direction = 'IN' AND c.status = 'SIGNED')
   AND NOT EXISTS (SELECT 1 FROM qsl_card r
                    WHERE r.qso_id = q.id AND r.direction = 'IN' AND r.status = 'RECEIVED');

-- ---------- 2. 来卡 SIGNED 退回 RECEIVED（与 V10 同口径） ----------

UPDATE qsl_card
   SET received_at = COALESCE(received_at, signed_at)
 WHERE direction = 'IN' AND status = 'SIGNED';

UPDATE qsl_card
   SET status = 'RECEIVED', signed_at = NULL, signed_by = NULL
 WHERE direction = 'IN' AND status = 'SIGNED';

-- ---------- 3. 回退由公开签收误写的"已收卡" ----------
-- 只动第 1 步备份下来的那些行，不重新判断条件（条件在订正后已不成立）

UPDATE qso
   SET qsl_rcvd = 'N', qsl_rcvd_date = NULL, qsl_rcvd_via = NULL
 WHERE id IN (SELECT row_id FROM v17_sign_fix_backup WHERE kind = 'QSO_QSL_RCVD');

-- ============================================================
-- 【还原脚本】（发布/演练时手工执行，不要写进迁移）
--
--   MySQL 8：
--   UPDATE qsl_card c
--     JOIN v17_sign_fix_backup b ON b.kind = 'CARD_IN_SIGNED' AND b.row_id = c.id
--      SET c.status = b.old_status, c.signed_at = b.old_signed_at,
--          c.signed_by = b.old_signed_by, c.received_at = b.old_received_at;
--
--   UPDATE qso q
--     JOIN v17_sign_fix_backup b ON b.kind = 'QSO_QSL_RCVD' AND b.row_id = q.id
--      SET q.qsl_rcvd = b.old_qsl_rcvd, q.qsl_rcvd_date = b.old_qsl_rcvd_date,
--          q.qsl_rcvd_via = b.old_qsl_rcvd_via;
--
--   H2（演练用）：把上面两条改成
--   UPDATE qsl_card SET status = ?, signed_at = ?, signed_by = ?, received_at = ?
--    WHERE id = ?，按 backup 表逐行参数化执行即可，避免方言差异。
-- ============================================================
