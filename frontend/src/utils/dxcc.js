/**
 * DXCC 实体名展示：后端同时给 country（库内写法）、countryZh（标准中文名）、
 * countryEn（英文名），这里按当前语言挑一个，缺字段时逐级回落。
 *
 * 统计接口的对象用的是 name / nameZh / nameEn，也一并兼容。
 */
export function isZhLocale(locale) {
  return String(locale || '').toLowerCase().startsWith('zh')
}

export function countryName(item, locale) {
  if (item == null) return ''
  if (typeof item === 'string') return item
  if (isZhLocale(locale)) {
    return item.countryZh || item.nameZh || item.country || item.name || ''
  }
  return item.countryEn || item.nameEn || item.country || item.name || ''
}