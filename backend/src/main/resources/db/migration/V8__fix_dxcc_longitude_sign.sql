-- ============================================================
-- 订正 DXCC 经纬度：cty.dat 的经度是「西经为正」的写法，
-- 1.3.0 之前的解析漏了取负号，导致东经被存成负数（日本 -138.38），
-- 西经被存成正数（美国 +91.67），地图上东西半球整体镜像。
--
-- 执行顺序很重要：
--   1) 先用仍然是「旧符号」的 dxcc_prefix 校正 qso 里由 DXCC 自动带入的坐标
--      （只处理与某个实体经纬度完全一致的行，用户手工填写的坐标不受影响）；
--   2) 再翻转 dxcc_prefix 自身。
--
-- 全新安装时该表还是空的（DXCC 数据在应用启动时由 cty.txt 导入，且解析已修正），
-- 因此这两条 UPDATE 影响 0 行，不会造成二次翻转。
-- ============================================================

UPDATE qso
   SET lon = -lon
 WHERE lon IS NOT NULL
   AND EXISTS (SELECT 1
                 FROM dxcc_prefix p
                WHERE p.longitude = qso.lon
                  AND p.latitude = qso.lat);

UPDATE dxcc_prefix
   SET longitude = -longitude
 WHERE longitude IS NOT NULL;
