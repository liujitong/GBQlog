-- 微信小程序码短码映射：小程序码 scene 最多 32 字符，公开链接令牌超过该长度，
-- 这里用随机短码指向具体页面的目标令牌；令牌本身仍由 QsoTokenService 验签与过期控制。
CREATE TABLE mp_link (
    code VARCHAR(16) NOT NULL,
    target_type VARCHAR(24) NOT NULL,
    target_token VARCHAR(512) NOT NULL,
    created_at DATETIME NOT NULL,
    expires_at DATETIME NULL,
    PRIMARY KEY (code)
);
CREATE INDEX idx_mp_link_expires_at ON mp_link (expires_at);