-- ============================================================
-- 南海诸岛实体名改用中文正名
--
-- 这三个是独立的 DXCC 实体（南沙群岛 247 / 黄岩岛 506 / 东沙群岛 505），
-- 归属没有争议，但 cty.dat 里是外文写法：Spratly Is、Scarborough Reef、Pratas I。
-- 「Scarborough Reef」是外国人的叫法，中文正名是「黄岩岛」，界面上不该出现
-- 音译的「斯卡伯勒礁」。港澳台在 V9 已改成中文，这次把这三个补齐。
--
-- 只改 qso.country（界面与统计的展示值）：
-- dxcc_prefix 里的实体名保持与 cty.dat 一致，否则下次自动更新对不上号；
-- 新写入的 QSO 会由 DxccService.canonicalEntity() 统一落成中文。
-- ============================================================

UPDATE qso SET country = '南沙群岛'
 WHERE country IN ('Spratly Is', 'Spratly Islands', 'Spratly Islands China');

UPDATE qso SET country = '黄岩岛'
 WHERE country IN ('Scarborough Reef', 'Scarborough Reef China', 'Scarborough Shoal');

UPDATE qso SET country = '东沙群岛'
 WHERE country IN ('Pratas I', 'Pratas Island', 'Pratas Islands', 'Pratas Island China');

-- 顺带补齐这三类的 DXCC 编号（早期导入的行可能为空）
UPDATE qso SET dxcc = 247 WHERE country = '南沙群岛' AND dxcc IS NULL;
UPDATE qso SET dxcc = 506 WHERE country = '黄岩岛'   AND dxcc IS NULL;
UPDATE qso SET dxcc = 505 WHERE country = '东沙群岛' AND dxcc IS NULL;
