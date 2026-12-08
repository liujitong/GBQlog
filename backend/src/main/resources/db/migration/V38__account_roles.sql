-- 账号模型：SYSTEM_ADMIN（管理员）/ OPERATOR（操作员）/ VISITOR（访客）
-- 日志簿角色：SUPER_ADMIN（超级管理员）/ OPERATOR / VIEWER
-- 1) 旧 OWNER 统一为 SUPER_ADMIN
UPDATE logbook_operator SET role = 'SUPER_ADMIN' WHERE role = 'OWNER';

-- 2) 有日志簿超级管理员/操作员关系的 USER 升为 OPERATOR
UPDATE app_user u
SET role = 'OPERATOR'
WHERE u.role = 'USER'
  AND EXISTS (
    SELECT 1 FROM logbook_operator lo
    WHERE lo.user_id = u.id AND lo.role IN ('SUPER_ADMIN', 'OPERATOR')
  );

-- 3) 其余普通 USER 没有实际管理关系，降为访客；管理员不受影响
UPDATE app_user SET role = 'VISITOR' WHERE role = 'USER';