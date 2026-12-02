-- LoTW 自动下载（确认结果）
ALTER TABLE lotw_account ADD COLUMN auto_download_enabled BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE lotw_account ADD COLUMN auto_download_interval_hours INT NOT NULL DEFAULT 24;
ALTER TABLE lotw_account ADD COLUMN last_auto_download_at DATETIME;
ALTER TABLE lotw_account ADD COLUMN last_auto_download_status VARCHAR(255);