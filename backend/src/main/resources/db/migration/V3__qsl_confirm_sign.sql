-- ---------------------------------------------------------------------------
-- V3: 通联确认（confirm）与卡片签收（sign）分离，并补齐 ADIF 标准字段映射
--
-- 背景：
--   ADIF 中 ANTENNA = 对方天线，MY_ANTENNA = 本方天线。
--   V1 只有 antenna 一列，且语义为本方天馈（与 rig 同组录入），
--   故新增 peer_antenna 承载「对方天馈」，导出时映射为 ANTENNA。
--
--   confirmed_at 表「通联已被确认」；signed_at 表「卡片已被对方签收」，
--   二者是不同事件，此前共用 confirmed_at，语义混淆。
-- ---------------------------------------------------------------------------

ALTER TABLE qso ADD COLUMN peer_antenna VARCHAR(64);

ALTER TABLE qso ADD COLUMN confirm_source VARCHAR(16);

ALTER TABLE qso ADD COLUMN confirm_note VARCHAR(500);

ALTER TABLE qso ADD COLUMN signed_at DATETIME;

CREATE INDEX idx_qso_confirmed ON qso (logbook_id, confirmed_at);
CREATE INDEX idx_qso_signed ON qso (logbook_id, signed_at);

-- 老数据：已确认的记录统一标记来源，避免导出时出现空值
UPDATE qso SET confirm_source = 'LEGACY' WHERE confirmed_at IS NOT NULL AND confirm_source IS NULL;

-- 卡片状态机按方向区分，补充签收/寄出方式（ADIF QSL_SENT_VIA / QSL_RCVD_VIA：
-- B=bureau, D=direct, E=electronic, M=manager）
ALTER TABLE qsl_card ADD COLUMN qsl_via VARCHAR(8);

ALTER TABLE qsl_card ADD COLUMN signed_by VARCHAR(64);
