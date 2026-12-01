-- ============================================================
-- V6 · 波段数据订正
--
-- 背景：
--   1.1.0 及更早的导入路径曾把 ADIF 的 BAND 转成大写（`20M`）；
--   部分导出器的 <FREQ:len> 长度写错又会让解析错位，导致 band 为空。
--   ADIF 3.1.4 的波段枚举是小写（`20m`），统计与 LoTW 签名都按小写比较，
--   所以这里做一次一次性订正，避免统计页出现 `20M` 与 `20m` 两个桶。
--
-- 注意：
--   库里是 utf8mb4_0900_ai_ci（大小写不敏感），`WHERE band <> LOWER(band)`
--   恒为 false，因此只能无条件 LOWER()，不能靠比较来筛选。
--
--   语句刻意不用表别名、不用 ORDER BY 表达式，以便同时在
--   MySQL 8 与 H2(MODE=MySQL) 下执行（dev profile 与集成测试也跑 Flyway）。
-- ============================================================

-- 1) 已有但大小写不规范的一律转小写
UPDATE qso
SET band = LOWER(band)
WHERE band IS NOT NULL AND band <> '';

-- 2) band 为空但频率已知的，按 ref_band 区间反查补齐
UPDATE qso
SET band = LOWER((
        SELECT b.name
        FROM ref_band b
        WHERE b.enabled = 1
          AND qso.freq_mhz >= b.start_mhz
          AND qso.freq_mhz <= b.end_mhz
        LIMIT 1
    ))
WHERE (band IS NULL OR band = '')
  AND freq_mhz IS NOT NULL;

-- 3) band 与 freq 都为空、只填了 freq_rx 的，退一步用接收频率推导
UPDATE qso
SET band = LOWER((
        SELECT b.name
        FROM ref_band b
        WHERE b.enabled = 1
          AND qso.freq_rx_mhz >= b.start_mhz
          AND qso.freq_rx_mhz <= b.end_mhz
        LIMIT 1
    ))
WHERE (band IS NULL OR band = '')
  AND freq_mhz IS NULL
  AND freq_rx_mhz IS NOT NULL;
