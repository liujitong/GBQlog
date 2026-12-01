-- GBQlog 首次初始化（仅在数据卷为空时由 MySQL 官方镜像执行一次）
-- 业务表结构由后端 Flyway 自动创建，这里只做实例级设置。

ALTER DATABASE `gbqlog` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- 确保应用账号拥有所需权限（镜像已创建该账号，这里做兜底）
GRANT ALL PRIVILEGES ON `gbqlog`.* TO 'gbqlog'@'%';
FLUSH PRIVILEGES;
