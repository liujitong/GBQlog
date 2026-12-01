-- ============================================================
-- hamlogbook v0.4 老库样例数据（仅用于验证迁移流程）
--
-- 表结构按老版本实体类还原：
--   user / callsignlink / callsignapply / station / device / freq
--   log / mail / confirm / qsl / card
--
-- 关键点：station 表**没有呼号列**，只有 stationname / grid / location / note。
-- 所以迁移时必须由操作者按台站指定本台呼号（例如 A 市的台站用 BD7XYZ/5）。
--
-- 用法：
--   docker exec -i gbqlog-mysql mysql -uroot -p<pwd> < legacy_sample.sql
-- ============================================================

-- 强制客户端字符集，避免用 latin1 会话导入时中文被双重编码
-- （命令行导入也请加 --default-character-set=utf8mb4）
SET NAMES utf8mb4;

DROP DATABASE IF EXISTS `hamlogbook`;
CREATE DATABASE `hamlogbook` DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE `hamlogbook`;

-- ---------- 用户 ----------
CREATE TABLE `user` (
  `userid`   INT AUTO_INCREMENT PRIMARY KEY,
  `username` VARCHAR(32)  NOT NULL,
  `password` VARCHAR(64)  DEFAULT NULL,     -- 老版本 EncryptUtil 用 SHA-256，64 位小写十六进制；下面两条都是 123456
  `nickname` VARCHAR(32)  DEFAULT NULL,
  `email`    VARCHAR(64)  DEFAULT NULL,
  `groupid`  VARCHAR(8)   DEFAULT '1'       -- 0=管理员 1=普通用户
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO `user` VALUES
  (1, 'bd7xyz', '8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92', '示例管理员', 'bd7xyz@example.com', '0'),
  (2, 'bg5abc', '8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92', '示例用户', 'bg5abc@example.com', '1');

-- ---------- 呼号绑定 ----------
CREATE TABLE `callsignlink` (
  `callsign` VARCHAR(16) PRIMARY KEY,
  `userid`   INT DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO `callsignlink` VALUES ('BD7XYZ', 1), ('BG5ABC', 2);

-- ---------- 呼号申请 ----------
CREATE TABLE `callsignapply` (
  `applyid`      INT AUTO_INCREMENT PRIMARY KEY,
  `callsign`     VARCHAR(16) DEFAULT NULL,
  `userid`       INT DEFAULT NULL,
  `update_time`  DATETIME    DEFAULT NULL,
  `apply_status` VARCHAR(4)  DEFAULT '0'    -- 0 待审 1 通过 2 驳回
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO `callsignapply` VALUES
  (1, 'BD7XYZ/5', 1, '2025-03-01 12:00:00', '1'),
  (2, 'BG5ABC',   2, '2025-03-02 09:30:00', '1');

-- ---------- 台站（注意：没有呼号字段） ----------
CREATE TABLE `station` (
  `stationid`   INT AUTO_INCREMENT PRIMARY KEY,
  `stationname` VARCHAR(64)  DEFAULT NULL,
  `grid`        VARCHAR(16)  DEFAULT NULL,
  `location`    VARCHAR(128) DEFAULT NULL,
  `note`        VARCHAR(255) DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO `station` VALUES
  (1, 'A 市固定台', 'OL89', '某省某市某区', '阳台 GP 天线'),
  (2, 'B 市固定台', 'PN46', '某省某市某区', '楼顶 DP');

-- ---------- 设备 ----------
CREATE TABLE `device` (
  `dno`         VARCHAR(16) PRIMARY KEY,
  `device_name` VARCHAR(64) DEFAULT NULL,
  `device_sno`  VARCHAR(64) DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO `device` VALUES ('D001', 'IC-7300', 'SN7300-001'), ('D002', 'FT-818', 'SN818-002');

-- ---------- 常用频率 ----------
CREATE TABLE `freq` (
  `name`    VARCHAR(32) PRIMARY KEY,
  `freq_s`  VARCHAR(16) DEFAULT NULL,
  `freq_r`  VARCHAR(16) DEFAULT NULL,
  `fr_mode` VARCHAR(16) DEFAULT NULL,
  `note`    VARCHAR(128) DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO `freq` VALUES
  ('40m FT8', '7.074', '7.074', 'FT8', '常用'),
  ('20m FT8', '14.074', '14.074', 'FT8', NULL);

-- ---------- 通联日志（callsign 是对方呼号；time 是北京时间） ----------
CREATE TABLE `log` (
  `id`          INT AUTO_INCREMENT PRIMARY KEY,
  `callsign`    VARCHAR(16)  DEFAULT NULL,  -- 对方呼号
  `freq`        VARCHAR(16)  DEFAULT NULL,
  `mode`        VARCHAR(16)  DEFAULT NULL,
  `device_id`   VARCHAR(16)  DEFAULT NULL,
  `ant`         VARCHAR(64)  DEFAULT NULL,  -- 对方天馈
  `time`        DATETIME     DEFAULT NULL,
  `rst_s`       VARCHAR(8)   DEFAULT NULL,
  `rst_o`       VARCHAR(8)   DEFAULT NULL,
  `watt_s`      VARCHAR(16)  DEFAULT NULL,
  `watt_o`      VARCHAR(16)  DEFAULT NULL,
  `device_o`    VARCHAR(64)  DEFAULT NULL,
  `qth_o_grid`  VARCHAR(16)  DEFAULT NULL,
  `qth_o_loc`   VARCHAR(128) DEFAULT NULL,
  `qsl_send`    VARCHAR(4)   DEFAULT NULL,
  `qsl_receive` VARCHAR(4)   DEFAULT NULL,
  `note`        VARCHAR(255) DEFAULT NULL,
  `station`     INT          DEFAULT NULL   -- 指向 station.stationid
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO `log`
(callsign, freq, mode, device_id, ant, time, rst_s, rst_o, watt_s, watt_o, device_o, qth_o_grid, qth_o_loc, qsl_send, qsl_receive, note, station) VALUES
-- A 市台站（老 ID 1）
('JA1ABC',  '7.074',  'FT8', 'D001', 'DP 40m',    '2025-03-05 20:15:00', '-10', '-12', '50',  '100', 'IC-7300', 'PM95', '東京都',       '1', '1', '良好', 1),
('BG5IOW',  '7.074',  'FT8', 'D001', 'GP 7MHz',   '2025-03-06 21:02:00', '-08', '-15', '50',  '50',  'FT-818', 'PL09', '某省某市',     '0', '0', NULL,   1),
('K1ABC',   '14.074', 'FT8', 'D001', 'Yagi',      '2025-03-07 08:30:00', '-12', '-18', '50',  '500', 'K3',     'FN42', 'Boston',       '0', '0', NULL,   1),
('VK2XYZ',  '14.074', 'FT8', 'D001', 'Vertical',  '2025-03-08 09:10:00', '-15', '-20', '50',  '100', 'IC-7610','QF56', 'Sydney',       '0', '0', NULL,   1),
-- B 市台站（老 ID 2）
('RA0ABC',  '7.074',  'FT8', 'D002', 'Dipole',    '2025-04-01 19:40:00', '-05', '-10', '5',   '100', 'IC-7300','PO22', 'Владивосток',  '1', '1', NULL,   2),
('JR3XYZ',  '14.074', 'FT8', 'D002', 'Yagi',      '2025-04-02 10:20:00', '-10', '-11', '5',   '50',  'FT-991', 'PM74', '大阪府',       '0', '0', NULL,   2),
('BY1AA',   '14.074', 'SSB', 'D002', 'DP',        '2025-04-03 15:05:00', '59',  '57',  '5',   '100', 'IC-756', 'OM89', '北京市',       '0', '0', NULL,   2);

-- ---------- 邮寄信息 ----------
CREATE TABLE `mail` (
  `logid`      INT PRIMARY KEY,
  `mail_way`   VARCHAR(32)  DEFAULT NULL,
  `mail_no`    VARCHAR(64)  DEFAULT NULL,
  `mail_track` VARCHAR(64)  DEFAULT NULL,
  `qslno`      VARCHAR(32)  DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO `mail` VALUES
  (1, '中国邮政挂号信函', 'XA123456789CN', 'XA123456789CN', 'QSL0001'),
  (5, '卡片局',           NULL,            NULL,            'QSL0002');

-- ---------- 卡片图片 ----------
CREATE TABLE `qsl` (
  `qslno` VARCHAR(32) PRIMARY KEY,
  `link`  VARCHAR(255) DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO `qsl` VALUES
  ('QSL0001', 'https://img.example.com/qsl/QSL0001.jpg'),
  ('QSL0002', 'https://img.example.com/qsl/QSL0002.jpg');

-- ---------- 通联确认 ----------
CREATE TABLE `confirm` (
  `logid`        INT PRIMARY KEY,
  `confirm_time` DATETIME   DEFAULT NULL,
  `card_need`    VARCHAR(4) DEFAULT NULL    -- 0 无需 1 需要 2 已交换
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO `confirm` VALUES
  (1, '2025-03-06 10:00:00', '1'),
  (5, '2025-04-02 08:00:00', '2');

-- ---------- 呼号级收发往来账 ----------
CREATE TABLE `card` (
  `callsign`    VARCHAR(16) PRIMARY KEY,
  `receive`     VARCHAR(4)  DEFAULT NULL,
  `send`        VARCHAR(4)  DEFAULT NULL,
  `number`      INT         DEFAULT NULL,
  `update_time` DATETIME    DEFAULT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO `card` VALUES
  ('JA1ABC', '1', '1', 1, '2025-03-10 12:00:00'),
  ('RA0ABC', '1', '1', 1, '2025-04-10 12:00:00');
