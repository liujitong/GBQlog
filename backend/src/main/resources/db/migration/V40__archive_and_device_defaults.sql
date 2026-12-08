-- 台站/设备折叠（软隐藏，不是删除）
ALTER TABLE station ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE device ADD COLUMN archived BOOLEAN NOT NULL DEFAULT FALSE;

-- 台站默认电台配置收敛到设备：功率/天线迁到 device
ALTER TABLE device ADD COLUMN power_watts DECIMAL(10,2);

UPDATE device SET power_watts = (
    SELECT s.default_power_watts FROM station s WHERE s.default_device_id = device.id LIMIT 1
) WHERE power_watts IS NULL;

UPDATE device SET antenna = (
    SELECT s.default_antenna FROM station s WHERE s.default_device_id = device.id LIMIT 1
) WHERE (antenna IS NULL OR antenna = '');

ALTER TABLE station DROP COLUMN default_antenna;
ALTER TABLE station DROP COLUMN default_power_watts;