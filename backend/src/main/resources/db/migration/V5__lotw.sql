-- =====================================================================
-- V5 · LoTW 同步支持
--
-- 设计参考 wavelog 的 LoTW 实现：
--   1. 证书（.p12）由用户上传，服务端只保留「证书 PEM + 加密后的私钥」，
--      签名时用私钥本地完成（SHA1withRSA），不依赖 TQSL 外部程序；
--   2. 上传只需把签名后的 tQ8（gzip）POST 到 lotw.arrl.org，无需账号密码；
--   3. 下载需要 LoTW 网站账号密码，单独存放并可单独清除。
--
-- 私钥与密码属于高敏感数据，统一用 AES-GCM 加密后存 TEXT，
-- 密钥来自 gbqlog.lotw.secret（部署时通过环境变量注入）。
-- =====================================================================

CREATE TABLE lotw_cert (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id             BIGINT       NOT NULL,
    callsign            VARCHAR(32)  NOT NULL,
    dxcc                INT,
    serial              VARCHAR(32),
    qso_start_date      DATE,
    qso_end_date        DATE,
    date_created        DATE,
    date_expires        DATE,
    -- 证书主体（PEM，可公开）
    cert_pem            TEXT,
    -- PKCS#8 私钥，AES-GCM 加密后的 Base64
    key_pem_enc         TEXT,
    last_upload         DATETIME,
    last_upload_status  VARCHAR(32),
    last_upload_message VARCHAR(500),
    created_at          DATETIME     NOT NULL,
    updated_at          DATETIME     NOT NULL,
    CONSTRAINT fk_lotw_cert_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX uk_lotw_cert_callsign ON lotw_cert (user_id, callsign);

CREATE TABLE lotw_account (
    id                   BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id              BIGINT      NOT NULL,
    lotw_login           VARCHAR(64),
    -- LoTW 网站密码，AES-GCM 加密后的 Base64
    lotw_password_enc    VARCHAR(512),
    last_download        DATETIME,
    last_download_status VARCHAR(500),
    created_at           DATETIME    NOT NULL,
    updated_at           DATETIME    NOT NULL,
    CONSTRAINT fk_lotw_account_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

CREATE UNIQUE INDEX uk_lotw_account_user ON lotw_account (user_id);

-- 台站的行政区域与 IOTA：LoTW 的 tSTATION 记录与中国(318)/美国/日本等
-- DXCC 实体的省/州字段参与签名串，缺了会导致签名与 LoTW 侧不一致。
ALTER TABLE station ADD COLUMN state VARCHAR(32);
ALTER TABLE station ADD COLUMN iota VARCHAR(16);

-- 记录最近一次成功上传时间，便于「增量上传」只挑新 QSO
ALTER TABLE qso ADD COLUMN lotw_sent_at DATETIME;

CREATE INDEX idx_qso_lotw ON qso (logbook_id, lotw_sent);
