-- 每个台站保存自己的默认电台配置，新增 QSO 选择台站时自动带出
ALTER TABLE station ADD COLUMN default_device_id BIGINT;
ALTER TABLE station ADD COLUMN default_antenna VARCHAR(128);
ALTER TABLE station ADD COLUMN default_power_watts DECIMAL(10,2);
