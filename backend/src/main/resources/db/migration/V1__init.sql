-- =====================================================================
-- GBQlog 1.0 初始化数据库脚本
-- 兼容 MySQL 8.0 与 H2 2.x (MODE=MySQL)，由 Flyway 管理版本
-- 设计说明见 docs/02-数据库设计.md
-- =====================================================================

-- ---------- 账户与身份 ----------
CREATE TABLE app_user (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    username        VARCHAR(64)  NOT NULL,
    password_hash   VARCHAR(100) NOT NULL,
    nickname        VARCHAR(64),
    email           VARCHAR(128),
    role            VARCHAR(20)  NOT NULL DEFAULT 'USER',
    status          VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    email_verified  BOOLEAN      NOT NULL DEFAULT FALSE,
    last_login_at   DATETIME,
    created_at      DATETIME     NOT NULL,
    updated_at      DATETIME     NOT NULL
);
CREATE UNIQUE INDEX uk_app_user_username ON app_user (username);
CREATE UNIQUE INDEX uk_app_user_email ON app_user (email);
CREATE INDEX idx_app_user_role ON app_user (role);

CREATE TABLE user_address (
    user_id     BIGINT PRIMARY KEY,
    name        VARCHAR(64),
    address     VARCHAR(255),
    telephone   VARCHAR(64),
    zip_code    VARCHAR(16),
    country     VARCHAR(64),
    province    VARCHAR(64),
    city        VARCHAR(64),
    updated_at  DATETIME NOT NULL,
    CONSTRAINT fk_user_address_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

CREATE TABLE user_setting (
    user_id           BIGINT PRIMARY KEY,
    locale            VARCHAR(16)  NOT NULL DEFAULT 'zh-CN',
    theme             VARCHAR(16)  NOT NULL DEFAULT 'light',
    timezone          VARCHAR(64)  NOT NULL DEFAULT 'Asia/Shanghai',
    default_logbook_id BIGINT,
    public_qso        BOOLEAN      NOT NULL DEFAULT TRUE,
    updated_at        DATETIME     NOT NULL,
    CONSTRAINT fk_user_setting_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

CREATE TABLE email_code (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    email       VARCHAR(128) NOT NULL,
    code        VARCHAR(16)  NOT NULL,
    purpose     VARCHAR(24)  NOT NULL,
    expires_at  DATETIME     NOT NULL,
    used        BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at  DATETIME     NOT NULL
);
CREATE INDEX idx_email_code_email ON email_code (email, purpose, used);

CREATE TABLE api_token (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id      BIGINT       NOT NULL,
    name         VARCHAR(64)  NOT NULL,
    token_hash   VARCHAR(100) NOT NULL,
    scopes       VARCHAR(255) NOT NULL DEFAULT 'qso:write',
    last_used_at DATETIME,
    expires_at   DATETIME,
    created_at   DATETIME     NOT NULL,
    CONSTRAINT fk_api_token_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX uk_api_token_hash ON api_token (token_hash);

-- ---------- 呼号 ----------
CREATE TABLE callsign (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    callsign    VARCHAR(32) NOT NULL,
    user_id     BIGINT      NOT NULL,
    verified    BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at  DATETIME    NOT NULL,
    CONSTRAINT fk_callsign_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX uk_callsign_callsign ON callsign (callsign);
CREATE INDEX idx_callsign_user ON callsign (user_id);

CREATE TABLE callsign_application (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    callsign     VARCHAR(32) NOT NULL,
    user_id      BIGINT      NOT NULL,
    status       VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    remark       VARCHAR(255),
    reviewer_id  BIGINT,
    reviewed_at  DATETIME,
    created_at   DATETIME    NOT NULL,
    CONSTRAINT fk_csapp_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE INDEX idx_csapp_status ON callsign_application (status, created_at);
CREATE INDEX idx_csapp_user ON callsign_application (user_id);

-- ---------- 台站 / 日志簿 / 成员（多操作员核心） ----------
CREATE TABLE station (
    id             BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_user_id  BIGINT      NOT NULL,
    callsign_id    BIGINT,
    name           VARCHAR(64) NOT NULL,
    callsign       VARCHAR(32) NOT NULL,
    grid           VARCHAR(16),
    latitude       DECIMAL(9, 6),
    longitude      DECIMAL(9, 6),
    qth            VARCHAR(128),
    address        VARCHAR(255),
    dxcc           INT,
    country        VARCHAR(64),
    cq_zone        INT,
    itu_zone       INT,
    note           VARCHAR(255),
    created_at     DATETIME    NOT NULL,
    updated_at     DATETIME    NOT NULL,
    CONSTRAINT fk_station_user FOREIGN KEY (owner_user_id) REFERENCES app_user (id),
    CONSTRAINT fk_station_callsign FOREIGN KEY (callsign_id) REFERENCES callsign (id) ON DELETE SET NULL
);
CREATE INDEX idx_station_owner ON station (owner_user_id);
CREATE INDEX idx_station_callsign ON station (callsign);

CREATE TABLE logbook (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    station_id   BIGINT       NOT NULL,
    name         VARCHAR(64)  NOT NULL,
    description  VARCHAR(255),
    visibility   VARCHAR(16)  NOT NULL DEFAULT 'PRIVATE',
    created_by   BIGINT       NOT NULL,
    qso_count    INT          NOT NULL DEFAULT 0,
    created_at   DATETIME     NOT NULL,
    updated_at   DATETIME     NOT NULL,
    CONSTRAINT fk_logbook_station FOREIGN KEY (station_id) REFERENCES station (id) ON DELETE CASCADE,
    CONSTRAINT fk_logbook_creator FOREIGN KEY (created_by) REFERENCES app_user (id)
);
CREATE INDEX idx_logbook_station ON logbook (station_id);
CREATE INDEX idx_logbook_created_by ON logbook (created_by);

CREATE TABLE logbook_operator (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    logbook_id  BIGINT      NOT NULL,
    user_id     BIGINT      NOT NULL,
    role        VARCHAR(16) NOT NULL DEFAULT 'OPERATOR',
    created_at  DATETIME    NOT NULL,
    CONSTRAINT fk_lbop_logbook FOREIGN KEY (logbook_id) REFERENCES logbook (id) ON DELETE CASCADE,
    CONSTRAINT fk_lbop_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX uk_lbop_pair ON logbook_operator (logbook_id, user_id);
CREATE INDEX idx_lbop_user ON logbook_operator (user_id);

-- ---------- QSO 主表（ADIF 对齐） ----------
CREATE TABLE qso (
    id                BIGINT AUTO_INCREMENT PRIMARY KEY,
    logbook_id        BIGINT       NOT NULL,
    station_id        BIGINT       NOT NULL,
    operator_user_id  BIGINT       NOT NULL,
    station_callsign  VARCHAR(32)  NOT NULL,
    operator_callsign VARCHAR(32),
    callsign          VARCHAR(32)  NOT NULL,
    band              VARCHAR(16),
    freq_mhz          DECIMAL(12, 6),
    freq_rx_mhz       DECIMAL(12, 6),
    mode              VARCHAR(32)  NOT NULL,
    submode           VARCHAR(32),
    qso_time_utc      DATETIME     NOT NULL,
    rst_sent          VARCHAR(16),
    rst_recv          VARCHAR(16),
    tx_power          DECIMAL(8, 2),
    rx_power          DECIMAL(8, 2),
    my_grid           VARCHAR(16),
    my_lat            DECIMAL(9, 6),
    my_lon            DECIMAL(9, 6),
    grid              VARCHAR(16),
    lat               DECIMAL(9, 6),
    lon               DECIMAL(9, 6),
    dxcc              INT,
    country           VARCHAR(64),
    cont              VARCHAR(8),
    cqz               INT,
    ituz              INT,
    pfx               VARCHAR(16),
    state             VARCHAR(32),
    cnty              VARCHAR(32),
    iota              VARCHAR(16),
    sota_ref          VARCHAR(32),
    pota_ref          VARCHAR(32),
    wwff_ref          VARCHAR(32),
    qsl_sent          VARCHAR(1)   NOT NULL DEFAULT 'N',
    qsl_sent_via      VARCHAR(8),
    qsl_sent_date     DATE,
    qsl_rcvd          VARCHAR(1)   NOT NULL DEFAULT 'N',
    qsl_rcvd_via      VARCHAR(8),
    qsl_rcvd_date     DATE,
    lotw_sent         VARCHAR(1)   NOT NULL DEFAULT 'N',
    lotw_rcvd         VARCHAR(1)   NOT NULL DEFAULT 'N',
    eqsl_sent         VARCHAR(1)   NOT NULL DEFAULT 'N',
    eqsl_rcvd         VARCHAR(1)   NOT NULL DEFAULT 'N',
    contest_id        VARCHAR(64),
    srx               VARCHAR(16),
    stx               VARCHAR(16),
    prop_mode         VARCHAR(32),
    sat_name          VARCHAR(32),
    sat_mode          VARCHAR(32),
    rig               VARCHAR(64),
    antenna           VARCHAR(64),
    device_id         BIGINT,
    name              VARCHAR(64),
    qth               VARCHAR(128),
    email             VARCHAR(128),
    qsl_via           VARCHAR(128),
    remark            VARCHAR(500),
    notes             TEXT,
    confirmed_at      DATETIME,
    card_need         VARCHAR(1),
    legacy_id         INT,
    extra             TEXT,
    deleted           BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at        DATETIME     NOT NULL,
    updated_at        DATETIME     NOT NULL,
    CONSTRAINT fk_qso_logbook FOREIGN KEY (logbook_id) REFERENCES logbook (id) ON DELETE CASCADE,
    CONSTRAINT fk_qso_station FOREIGN KEY (station_id) REFERENCES station (id),
    CONSTRAINT fk_qso_operator FOREIGN KEY (operator_user_id) REFERENCES app_user (id)
);
CREATE INDEX idx_qso_logbook_time ON qso (logbook_id, qso_time_utc);
CREATE INDEX idx_qso_station_time ON qso (station_id, qso_time_utc);
CREATE INDEX idx_qso_callsign ON qso (callsign, qso_time_utc);
CREATE INDEX idx_qso_logbook_band ON qso (logbook_id, band);
CREATE INDEX idx_qso_logbook_mode ON qso (logbook_id, mode);
CREATE INDEX idx_qso_logbook_country ON qso (logbook_id, country);
CREATE INDEX idx_qso_operator ON qso (operator_user_id);
CREATE INDEX idx_qso_legacy ON qso (legacy_id);

-- ---------- QSL 卡片与卡片交换 ----------
CREATE TABLE qsl_card (
    id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
    qsl_no             VARCHAR(16) NOT NULL,
    logbook_id         BIGINT,
    qso_id             BIGINT,
    direction          VARCHAR(8)  NOT NULL,
    status             VARCHAR(16) NOT NULL DEFAULT 'PENDING',
    contact_callsign   VARCHAR(32),
    operator_user_id   BIGINT,
    image_url          VARCHAR(500),
    mail_way           VARCHAR(64),
    mail_no            VARCHAR(64),
    tracking_no        VARCHAR(64),
    sent_at            DATETIME,
    received_at        DATETIME,
    signed_at          DATETIME,
    note               VARCHAR(255),
    legacy_qsl_no      VARCHAR(16),
    created_at         DATETIME    NOT NULL,
    updated_at         DATETIME    NOT NULL,
    CONSTRAINT fk_qslcard_logbook FOREIGN KEY (logbook_id) REFERENCES logbook (id) ON DELETE CASCADE,
    CONSTRAINT fk_qslcard_qso FOREIGN KEY (qso_id) REFERENCES qso (id) ON DELETE SET NULL
);
CREATE UNIQUE INDEX uk_qslcard_no ON qsl_card (qsl_no);
CREATE INDEX idx_qslcard_status ON qsl_card (logbook_id, direction, status);
CREATE INDEX idx_qslcard_qso ON qsl_card (qso_id);

CREATE TABLE card_exchange (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    logbook_id  BIGINT      NOT NULL,
    callsign    VARCHAR(32) NOT NULL,
    receive     VARCHAR(1)  NOT NULL DEFAULT '0',
    send        VARCHAR(1)  NOT NULL DEFAULT '0',
    card_count  INT         NOT NULL DEFAULT 0,
    updated_at  DATETIME    NOT NULL,
    CONSTRAINT fk_cardex_logbook FOREIGN KEY (logbook_id) REFERENCES logbook (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX uk_cardex_pair ON card_exchange (logbook_id, callsign);

-- ---------- 设备 / 频率预设 / 参考数据 ----------
CREATE TABLE device (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_user_id BIGINT      NOT NULL,
    dno           VARCHAR(16) NOT NULL,
    name          VARCHAR(64) NOT NULL,
    serial_no     VARCHAR(64),
    device_type   VARCHAR(32),
    antenna       VARCHAR(64),
    note          VARCHAR(255),
    created_at    DATETIME    NOT NULL,
    updated_at    DATETIME    NOT NULL,
    CONSTRAINT fk_device_user FOREIGN KEY (owner_user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE UNIQUE INDEX uk_device_owner_dno ON device (owner_user_id, dno);

CREATE TABLE frequency_preset (
    id            BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_user_id BIGINT       NOT NULL,
    name          VARCHAR(64)  NOT NULL,
    freq_tx       DECIMAL(12, 6),
    freq_rx       DECIMAL(12, 6),
    mode          VARCHAR(32),
    note          VARCHAR(255),
    created_at    DATETIME     NOT NULL,
    updated_at    DATETIME     NOT NULL,
    CONSTRAINT fk_freqpreset_user FOREIGN KEY (owner_user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE INDEX idx_freqpreset_owner ON frequency_preset (owner_user_id);

CREATE TABLE ref_band (
    id        BIGINT AUTO_INCREMENT PRIMARY KEY,
    name      VARCHAR(16) NOT NULL,
    start_mhz DECIMAL(14, 6),
    end_mhz   DECIMAL(14, 6),
    enabled   BOOLEAN     NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX uk_ref_band_name ON ref_band (name);

CREATE TABLE ref_mode (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    name       VARCHAR(32) NOT NULL,
    category   VARCHAR(16) NOT NULL,
    default_rst VARCHAR(8),
    enabled    BOOLEAN     NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX uk_ref_mode_name ON ref_mode (name);

CREATE TABLE dxcc_prefix (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    prefix       VARCHAR(24) NOT NULL,
    entity_name  VARCHAR(96) NOT NULL,
    cq_zone      INT,
    itu_zone     INT,
    continent    VARCHAR(8),
    latitude     DECIMAL(9, 6),
    longitude    DECIMAL(9, 6),
    utc_offset   DECIMAL(5, 2),
    dxcc_code    INT,
    exact_match  BOOLEAN     NOT NULL DEFAULT FALSE
);
CREATE UNIQUE INDEX uk_dxcc_prefix ON dxcc_prefix (prefix);
CREATE INDEX idx_dxcc_entity ON dxcc_prefix (entity_name);

-- ---------- 审计 / 迁移 / 系统设置 ----------
CREATE TABLE audit_log (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    user_id     BIGINT,
    username    VARCHAR(64),
    action      VARCHAR(64) NOT NULL,
    entity      VARCHAR(64),
    entity_id   VARCHAR(64),
    detail      VARCHAR(1000),
    ip          VARCHAR(64),
    created_at  DATETIME    NOT NULL
);
CREATE INDEX idx_audit_time ON audit_log (created_at);
CREATE INDEX idx_audit_user ON audit_log (user_id);

CREATE TABLE migration_run (
    id           BIGINT AUTO_INCREMENT PRIMARY KEY,
    source_url   VARCHAR(255),
    mode         VARCHAR(16)  NOT NULL,
    status       VARCHAR(16)  NOT NULL,
    summary      TEXT,
    message      VARCHAR(1000),
    operator     VARCHAR(64),
    started_at   DATETIME     NOT NULL,
    finished_at  DATETIME
);

CREATE TABLE app_setting (
    setting_key   VARCHAR(64) PRIMARY KEY,
    setting_value TEXT,
    updated_at    DATETIME NOT NULL
);
