-- LoTW 每次上传/下载运行日志
CREATE TABLE lotw_run_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT,
    run_type VARCHAR(16),
    status VARCHAR(16),
    item_count INT,
    message VARCHAR(500),
    started_at DATETIME,
    finished_at DATETIME
);
CREATE INDEX idx_lotw_run_user ON lotw_run_log (user_id, id);