-- LoTW 下载确认时，报告里的 STATION_CALLSIGN 与本地 QSO 不一致（如报告 /5、本地无后缀）
-- 先挂起，允许用户更换/修改台站后再回写确认。
CREATE TABLE lotw_station_mismatch (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT,
    qso_id BIGINT NOT NULL,
    report_station_call VARCHAR(32),
    current_station_call VARCHAR(32),
    report_call VARCHAR(32),
    band VARCHAR(16),
    mode VARCHAR(32),
    qso_time_utc DATETIME,
    qsl_date DATE,
    grid VARCHAR(16),
    created_at DATETIME
);
CREATE UNIQUE INDEX uk_lotw_mismatch_qso ON lotw_station_mismatch (qso_id, report_station_call);