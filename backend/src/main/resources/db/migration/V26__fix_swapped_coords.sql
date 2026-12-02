-- 修复历史导入中经纬度写反的 QSO/台站：
-- 中国区域的 2m FM 记录出现 lat=125、lon=48 这类“纬度超过 90”的值。
UPDATE qso
SET lat = lon, lon = lat
WHERE lat IS NOT NULL AND lon IS NOT NULL
  AND ABS(lat) > 90 AND ABS(lon) <= 90;

UPDATE station
SET latitude = longitude, longitude = latitude
WHERE latitude IS NOT NULL AND longitude IS NOT NULL
  AND ABS(latitude) > 90 AND ABS(longitude) <= 90;