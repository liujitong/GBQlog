-- ============================================================
-- DXCC 数据源元信息 + 中国实体归一
--
-- 背景：国内流传的魔改 cty 文件把中国按省拆成独立"实体"
-- （JiangXi China / BeiJing China / SuZhou JiangSu China …），
-- 导致 DXCC 计数被拆碎。按 ARRL 规则，中国大陆全境只有 China（318）一个实体，
-- 省份应当另存于 qso.state，而不是塞进实体名。
-- ============================================================

CREATE TABLE IF NOT EXISTS dxcc_meta (
    id            INT PRIMARY KEY,
    source_url    VARCHAR(255),
    etag          VARCHAR(128),
    last_modified VARCHAR(64),
    entity_count  INT,
    prefix_count  INT,
    checked_at    DATETIME,
    updated_at    DATETIME,
    status        VARCHAR(16),
    message       VARCHAR(500)
);

-- ---------- 历史数据归一 ----------
-- "省 + China" 的伪实体 → China（排除本身是独立 DXCC 实体的几个）
UPDATE qso
   SET country = 'China'
 WHERE country LIKE '% China'
   AND country NOT LIKE 'Taiwan%'
   AND country NOT LIKE 'Hong Kong%'
   AND country NOT LIKE 'Spratly%'
   AND country NOT LIKE 'Scarborough%'
   AND country NOT LIKE 'Pratas%'
   AND country <> 'China';

UPDATE qso SET country = '中国台湾' WHERE country IN ('Taiwan', 'Taiwan China');
UPDATE qso SET country = '中国香港' WHERE country IN ('Hong Kong', 'Hong Kong China');
UPDATE qso SET country = '中国澳门' WHERE country IN ('Macao', 'Macau', 'Macao China');

-- 补上已知的 DXCC 实体编号（此前 qso.dxcc 从未写入，统计一直按 country 兜底）
UPDATE qso SET dxcc = 318 WHERE country = 'China' AND dxcc IS NULL;
UPDATE qso SET dxcc = 386 WHERE country = '中国台湾' AND dxcc IS NULL;
UPDATE qso SET dxcc = 321 WHERE country = '中国香港' AND dxcc IS NULL;
UPDATE qso SET dxcc = 152 WHERE country = '中国澳门' AND dxcc IS NULL;

-- ---------- 前缀表归一 ----------
UPDATE dxcc_prefix
   SET entity_name = 'China'
 WHERE entity_name LIKE '% China'
   AND entity_name NOT LIKE 'Taiwan%'
   AND entity_name NOT LIKE 'Hong Kong%'
   AND entity_name NOT LIKE 'Spratly%'
   AND entity_name NOT LIKE 'Scarborough%'
   AND entity_name NOT LIKE 'Pratas%'
   AND entity_name <> 'China';

UPDATE dxcc_prefix SET entity_name = '中国台湾' WHERE entity_name IN ('Taiwan', 'Taiwan China');
UPDATE dxcc_prefix SET entity_name = '中国香港' WHERE entity_name IN ('Hong Kong', 'Hong Kong China');
UPDATE dxcc_prefix SET entity_name = '中国澳门' WHERE entity_name IN ('Macao', 'Macau', 'Macao China');
UPDATE dxcc_prefix SET entity_name = 'Spratly Is' WHERE entity_name IN ('Spratly Islands China');
UPDATE dxcc_prefix SET entity_name = 'Scarborough Reef' WHERE entity_name IN ('Scarborough Reef China');

UPDATE dxcc_prefix SET dxcc_code = 318 WHERE entity_name = 'China' AND dxcc_code IS NULL;
UPDATE dxcc_prefix SET dxcc_code = 386 WHERE entity_name = '中国台湾' AND dxcc_code IS NULL;
UPDATE dxcc_prefix SET dxcc_code = 321 WHERE entity_name = '中国香港' AND dxcc_code IS NULL;
UPDATE dxcc_prefix SET dxcc_code = 152 WHERE entity_name = '中国澳门' AND dxcc_code IS NULL;
UPDATE dxcc_prefix SET dxcc_code = 247 WHERE entity_name = 'Spratly Is' AND dxcc_code IS NULL;
UPDATE dxcc_prefix SET dxcc_code = 506 WHERE entity_name = 'Scarborough Reef' AND dxcc_code IS NULL;
UPDATE dxcc_prefix SET dxcc_code = 505 WHERE entity_name = 'Pratas I' AND dxcc_code IS NULL;
