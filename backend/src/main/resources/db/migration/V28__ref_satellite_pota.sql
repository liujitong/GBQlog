-- 业余卫星 / POTA 参考数据（系统配置 → 数据更新）
CREATE TABLE ref_satellite (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(128) NOT NULL,
    norad_id INT,
    updated_at DATETIME
);
CREATE UNIQUE INDEX uk_ref_satellite_name ON ref_satellite (name);

CREATE TABLE ref_pota_park (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reference VARCHAR(32) NOT NULL,
    name VARCHAR(255),
    active BOOLEAN DEFAULT TRUE,
    latitude DOUBLE,
    longitude DOUBLE,
    updated_at DATETIME
);
CREATE UNIQUE INDEX uk_ref_pota_park_ref ON ref_pota_park (reference);

CREATE TABLE ref_data_status (
    data_type VARCHAR(32) PRIMARY KEY,
    item_count BIGINT DEFAULT 0,
    last_updated DATETIME,
    last_status VARCHAR(255)
);