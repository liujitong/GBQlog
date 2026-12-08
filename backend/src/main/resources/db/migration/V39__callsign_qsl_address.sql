-- 呼号级 QSL 通信地址：同一呼号下的所有台站共用，不再使用账号级 user_address。
ALTER TABLE callsign ADD COLUMN qsl_name       VARCHAR(64);
ALTER TABLE callsign ADD COLUMN qsl_address    VARCHAR(255);
ALTER TABLE callsign ADD COLUMN qsl_telephone  VARCHAR(64);
ALTER TABLE callsign ADD COLUMN qsl_zip_code   VARCHAR(16);
ALTER TABLE callsign ADD COLUMN qsl_country    VARCHAR(64);
ALTER TABLE callsign ADD COLUMN qsl_province   VARCHAR(64);
ALTER TABLE callsign ADD COLUMN qsl_city       VARCHAR(64);

-- 迁移存量：原账号级 QSL 地址复制到该账号名下的呼号上，避免删表丢数据。
UPDATE callsign SET qsl_name = (
    SELECT name FROM user_address WHERE user_address.user_id = callsign.user_id
);
UPDATE callsign SET qsl_address = (
    SELECT address FROM user_address WHERE user_address.user_id = callsign.user_id
);
UPDATE callsign SET qsl_telephone = (
    SELECT telephone FROM user_address WHERE user_address.user_id = callsign.user_id
);
UPDATE callsign SET qsl_zip_code = (
    SELECT zip_code FROM user_address WHERE user_address.user_id = callsign.user_id
);
UPDATE callsign SET qsl_country = (
    SELECT country FROM user_address WHERE user_address.user_id = callsign.user_id
);
UPDATE callsign SET qsl_province = (
    SELECT province FROM user_address WHERE user_address.user_id = callsign.user_id
);
UPDATE callsign SET qsl_city = (
    SELECT city FROM user_address WHERE user_address.user_id = callsign.user_id
);

-- 账号级 QSL 地址废弃。
DROP TABLE IF EXISTS user_address;