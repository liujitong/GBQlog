-- ---------- LoTW 自动上传 + 已确认视为已上传 ----------
--
-- 1) 已经拿到 LoTW 确认（lotw_rcvd=Y 或 confirm_source=LOTW）的 QSO，
--    必然是在别处/此前上传过的；本地 lotw_sent 可能是空的。
--    统一补成 Y，避免再次上传造成重复。
UPDATE qso
SET lotw_sent = 'Y'
WHERE (lotw_rcvd = 'Y' OR confirm_source = 'LOTW')
  AND (lotw_sent IS NULL OR lotw_sent <> 'Y');

-- 2) LoTW 账号增加自动上传配置
ALTER TABLE lotw_account ADD COLUMN auto_upload_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE lotw_account ADD COLUMN auto_upload_interval_hours INT NOT NULL DEFAULT 24;
ALTER TABLE lotw_account ADD COLUMN last_auto_upload_at DATETIME;
ALTER TABLE lotw_account ADD COLUMN last_auto_upload_status VARCHAR(255);