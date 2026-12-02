-- 老库导入时设备只写了 rig 文本；按设备名称回填 device_id，便于编辑 QSO 时保持设备选择
UPDATE qso
SET device_id = (SELECT d.id FROM device d WHERE d.name = qso.rig LIMIT 1)
WHERE qso.device_id IS NULL
  AND qso.rig IS NOT NULL
  AND EXISTS (SELECT 1 FROM device d WHERE d.name = qso.rig);