-- 操作审计扩展：操作人类型、真实账号、使用端与版本
ALTER TABLE audit_log ADD COLUMN actor_type VARCHAR(16) DEFAULT 'USER';
ALTER TABLE audit_log ADD COLUMN actor_account VARCHAR(64);
ALTER TABLE audit_log ADD COLUMN client_type VARCHAR(24) DEFAULT 'UNKNOWN';
ALTER TABLE audit_log ADD COLUMN client_version VARCHAR(32);

-- 历史数据：System 归为后台任务，其余登录账号归为用户；使用端无法回溯，统一未识别
UPDATE audit_log SET actor_type = 'SYSTEM' WHERE username = 'System' OR username IS NULL OR username = '';
UPDATE audit_log SET actor_account = username WHERE actor_type = 'USER' AND actor_account IS NULL;
UPDATE audit_log SET client_type = 'UNKNOWN' WHERE client_type IS NULL;