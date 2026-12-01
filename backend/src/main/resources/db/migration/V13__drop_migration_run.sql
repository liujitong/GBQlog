-- V13：移除「直连老版本 MySQL 库迁移」功能
--
-- 该功能要求 GBQlog 后端能直连老库的 JDBC 地址，部署上很容易踩到容器网络 / 权限的坑，
-- 也把老库的表结构硬编码在了代码里。1.7.0 起改为两条更直接的路径：
--   1) 数据库导入：把老库转成新版本可用的 SQL/备份，直接恢复进 GBQlog 的库；
--   2) QLog 导入：桌面版 QLog 的 qlog.db 由 /api/logbooks/{id}/qlog/import 读取。
-- 运行记录表随之作废。
DROP TABLE IF EXISTS migration_run;
