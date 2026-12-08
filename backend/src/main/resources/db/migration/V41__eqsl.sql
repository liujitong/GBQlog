-- 电子 QSL：记录邮件收件人与发送时间；卡片号以 DIG 开头，方向 OUT，寄卡方式 E。
ALTER TABLE qsl_card ADD COLUMN email_to VARCHAR(255);
ALTER TABLE qsl_card ADD COLUMN email_sent_at DATETIME;
ALTER TABLE qsl_card ADD COLUMN email_bounced BOOLEAN NOT NULL DEFAULT FALSE;

-- 图片模板：背景图 + JSON 布局（位置/颜色/字体/字段），由前端 canvas 渲染。
CREATE TABLE eqsl_template (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    owner_user_id   BIGINT       NOT NULL,
    name            VARCHAR(64)  NOT NULL,
    background_url  VARCHAR(500),
    config_json     TEXT,
    created_at      DATETIME     NOT NULL,
    updated_at      DATETIME     NOT NULL,
    CONSTRAINT fk_eqsl_template_user FOREIGN KEY (owner_user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE INDEX idx_eqsl_template_owner ON eqsl_template (owner_user_id);