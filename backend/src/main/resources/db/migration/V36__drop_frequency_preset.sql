-- 频率预设已废弃：QSO 只存 freq_mhz / band，预设没有被任何业务读写路径引用。
-- 生产数据已导出到 /opt/backup/frequency_preset-<日期>.sql.gz。
DROP TABLE IF EXISTS frequency_preset;