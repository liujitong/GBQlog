-- 呼号 Spot 聚合缓存
CREATE TABLE spot (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    source VARCHAR(32) NOT NULL,
    spotted_call VARCHAR(32) NOT NULL,
    spotter VARCHAR(64),
    frequency BIGINT,
    mode VARCHAR(32),
    band VARCHAR(16),
    reference VARCHAR(64),
    comment VARCHAR(255),
    spotted_at DATETIME,
    created_at DATETIME
);
CREATE UNIQUE INDEX uk_spot_dedupe ON spot (source, spotted_call, spotter, frequency, spotted_at);
CREATE INDEX idx_spot_spotted_at ON spot (spotted_at);