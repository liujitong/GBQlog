import dayjs from 'dayjs'
import utc from 'dayjs/plugin/utc'

dayjs.extend(utc)

export function utcToLocal(value, format = 'YYYY-MM-DD HH:mm') {
  if (!value) return '-'
  return dayjs.utc(value).local().format(format)
}

export function localToUtc(value) {
  if (!value) return null
  return dayjs(value).utc().format('YYYY-MM-DDTHH:mm:ss')
}

export function nowLocalInput() {
  return dayjs().format('YYYY-MM-DDTHH:mm:ss')
}

export function toDateString(value) {
  if (!value) return ''
  return dayjs(value).format('YYYY-MM-DD')
}

export function bandTagType(band) {
  if (!band) return 'info'
  const short = ['160m', '80m', '40m', '30m', '20m', '17m', '15m', '12m', '10m', '6m', '2m', '70cm']
  return short.includes(band) ? 'success' : 'info'
}

export function qslText(value) {
  return value === 'Y' ? '已收/已发' : '未完成'
}
