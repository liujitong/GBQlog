-- 台站 POTA 激活编号；使用该台站的 QSO 可自动继承
ALTER TABLE station ADD COLUMN pota_ref VARCHAR(24);

-- 老库象湖台站备注里带 CN-0954，直接归位；使用该台站的 QSO 同步继承
UPDATE station SET pota_ref = 'CN-0954' WHERE note LIKE '%CN-0954%' AND pota_ref IS NULL;
UPDATE qso SET pota_ref = (
    SELECT s.pota_ref FROM station s WHERE s.id = qso.station_id
)
WHERE qso.pota_ref IS NULL
  AND qso.station_id IN (SELECT id FROM station WHERE pota_ref IS NOT NULL);