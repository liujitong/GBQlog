-- ============================================================
-- V18: QSO 的「地区」（DXCC 实体之下一级）
--
-- 【背景】v1.10.0 把「DXCC 后面紧跟具体省份 / 日本呼号区」做成正式字段。
-- 值由呼号派生，落在 qso.subdivision / qso.subdivision_en 两列；
-- 对外 API 字段为 subdivision / subdivisionEn（决策书 R1）。
--
-- 【为什么不复用 state】state 是 ADIF 的标准州/省字段，历史上已被当成
-- 「中国省名」使用并外泄到 ADIF 导出与 Wavelog 兼容 API。本版不改它的语义
-- （R2：继续双写，中国省名两列同值），只新增派生列，避免把日本「关东」
-- 这类非行政区值塞进 STATE 让第三方工具拿到非法值。
--
-- 【本次回填范围】只做「SQL 能判定」的那部分：
--   country ∈ (China, 中国) 且 state 是 31 个省级行政区之一（中文全称，
--   或大小写不敏感的英文名，如 Jiangxi）→ 写 subdivision + subdivision_en。
-- 不做（留给启动回填 / 管理端按呼号重算）：
--   · state 为 NULL（历史 842 行大多如此，INSERT 列清单里没有 state）；
--   · state 是 2 字母省码（如 'JX'）——那是历史导入残留，与省名对不上，不猜；
--   · 港澳台（state 可能是「中国香港」等）——实体本身就是地区，subdivision 留空（R5）；
--   · 日本及其他实体——呼号区要按第 3 位数字判，SQL 做不了。
--
-- 【幂等】UPDATE 全部带「subdivision IS NULL」，重复执行 0 行受影响；
-- 两列可空，港澳台/未覆盖实体保持 NULL（不用空串，R1）。
-- 长度 64：最长值「新疆维吾尔自治区」8 字、"Inner Mongolia" 14 字符，留足余量。
-- 本版不加索引：没有按地区筛选/统计的需求，加了纯属浪费写放大。
-- H2（MODE=MySQL）与 MySQL 8 双跑通过。
-- ============================================================

ALTER TABLE qso ADD COLUMN subdivision VARCHAR(64) NULL;
ALTER TABLE qso ADD COLUMN subdivision_en VARCHAR(64) NULL;

-- 按 state 兜底回填中国大陆 31 个省级行政区（中文全称优先，英文名兼容老 ADIF 导出）
UPDATE qso SET subdivision = '北京市', subdivision_en = 'Beijing'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '北京市' OR LOWER(state) = 'beijing');

UPDATE qso SET subdivision = '黑龙江省', subdivision_en = 'Heilongjiang'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '黑龙江省' OR LOWER(state) = 'heilongjiang');

UPDATE qso SET subdivision = '吉林省', subdivision_en = 'Jilin'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '吉林省' OR LOWER(state) = 'jilin');

UPDATE qso SET subdivision = '辽宁省', subdivision_en = 'Liaoning'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '辽宁省' OR LOWER(state) = 'liaoning');

UPDATE qso SET subdivision = '天津市', subdivision_en = 'Tianjin'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '天津市' OR LOWER(state) = 'tianjin');

UPDATE qso SET subdivision = '内蒙古自治区', subdivision_en = 'Inner Mongolia'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '内蒙古自治区' OR LOWER(state) = 'inner mongolia');

UPDATE qso SET subdivision = '河北省', subdivision_en = 'Hebei'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '河北省' OR LOWER(state) = 'hebei');

UPDATE qso SET subdivision = '山西省', subdivision_en = 'Shanxi'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '山西省' OR LOWER(state) = 'shanxi');

UPDATE qso SET subdivision = '上海市', subdivision_en = 'Shanghai'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '上海市' OR LOWER(state) = 'shanghai');

UPDATE qso SET subdivision = '山东省', subdivision_en = 'Shandong'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '山东省' OR LOWER(state) = 'shandong');

UPDATE qso SET subdivision = '江苏省', subdivision_en = 'Jiangsu'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '江苏省' OR LOWER(state) = 'jiangsu');

UPDATE qso SET subdivision = '浙江省', subdivision_en = 'Zhejiang'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '浙江省' OR LOWER(state) = 'zhejiang');

UPDATE qso SET subdivision = '江西省', subdivision_en = 'Jiangxi'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '江西省' OR LOWER(state) = 'jiangxi');

UPDATE qso SET subdivision = '福建省', subdivision_en = 'Fujian'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '福建省' OR LOWER(state) = 'fujian');

UPDATE qso SET subdivision = '安徽省', subdivision_en = 'Anhui'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '安徽省' OR LOWER(state) = 'anhui');

UPDATE qso SET subdivision = '河南省', subdivision_en = 'Henan'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '河南省' OR LOWER(state) = 'henan');

UPDATE qso SET subdivision = '湖北省', subdivision_en = 'Hubei'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '湖北省' OR LOWER(state) = 'hubei');

UPDATE qso SET subdivision = '湖南省', subdivision_en = 'Hunan'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '湖南省' OR LOWER(state) = 'hunan');

UPDATE qso SET subdivision = '广东省', subdivision_en = 'Guangdong'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '广东省' OR LOWER(state) = 'guangdong');

UPDATE qso SET subdivision = '广西壮族自治区', subdivision_en = 'Guangxi'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '广西壮族自治区' OR LOWER(state) = 'guangxi');

UPDATE qso SET subdivision = '海南省', subdivision_en = 'Hainan'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '海南省' OR LOWER(state) = 'hainan');

UPDATE qso SET subdivision = '四川省', subdivision_en = 'Sichuan'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '四川省' OR LOWER(state) = 'sichuan');

UPDATE qso SET subdivision = '重庆市', subdivision_en = 'Chongqing'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '重庆市' OR LOWER(state) = 'chongqing');

UPDATE qso SET subdivision = '贵州省', subdivision_en = 'Guizhou'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '贵州省' OR LOWER(state) = 'guizhou');

UPDATE qso SET subdivision = '云南省', subdivision_en = 'Yunnan'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '云南省' OR LOWER(state) = 'yunnan');

UPDATE qso SET subdivision = '陕西省', subdivision_en = 'Shaanxi'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '陕西省' OR LOWER(state) = 'shaanxi');

UPDATE qso SET subdivision = '甘肃省', subdivision_en = 'Gansu'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '甘肃省' OR LOWER(state) = 'gansu');

UPDATE qso SET subdivision = '宁夏回族自治区', subdivision_en = 'Ningxia'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '宁夏回族自治区' OR LOWER(state) = 'ningxia');

UPDATE qso SET subdivision = '青海省', subdivision_en = 'Qinghai'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '青海省' OR LOWER(state) = 'qinghai');

UPDATE qso SET subdivision = '新疆维吾尔自治区', subdivision_en = 'Xinjiang'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '新疆维吾尔自治区' OR LOWER(state) = 'xinjiang');

UPDATE qso SET subdivision = '西藏自治区', subdivision_en = 'Tibet'
 WHERE subdivision IS NULL
   AND country IN ('China', '中国')
   AND (state = '西藏自治区' OR LOWER(state) = 'tibet');
