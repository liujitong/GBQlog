/**
 * 梅登海德网格与经纬度互转、浏览器定位。
 *
 * 与后端 GridUtil 保持同一套算法（6 位网格），前端表单、地图与导入工具都复用这里，
 * 避免「台站表单一套、地图一套」算出不同结果。
 */

const A = 'A'.charCodeAt(0)

/** 6 位网格（也接受 4/8 位），返回该格中心。格式不对返回 null。 */
export function gridToLatLon(grid) {
  const g = String(grid || '').trim().toUpperCase()
  if (![2, 4, 6, 8].includes(g.length)) return null
  if (g[0] < 'A' || g[0] > 'R' || g[1] < 'A' || g[1] > 'R') return null
  let lon = (g.charCodeAt(0) - A) * 20 - 180
  let lat = (g.charCodeAt(1) - A) * 10 - 90
  let cellLon = 20
  let cellLat = 10
  if (g.length >= 4) {
    if (!/^\d$/.test(g[2]) || !/^\d$/.test(g[3])) return null
    lon += Number(g[2]) * 2
    lat += Number(g[3])
    cellLon = 2
    cellLat = 1
    if (g.length >= 6) {
      if (g[4] < 'A' || g[4] > 'X' || g[5] < 'A' || g[5] > 'X') return null
      lon += (g.charCodeAt(4) - A) * (2 / 24)
      lat += (g.charCodeAt(5) - A) * (1 / 24)
      cellLon = 2 / 24
      cellLat = 1 / 24
      if (g.length >= 8) {
        if (!/^\d$/.test(g[6]) || !/^\d$/.test(g[7])) return null
        lon += Number(g[6]) * (2 / 240)
        lat += Number(g[7]) * (1 / 240)
        cellLon = 2 / 240
        cellLat = 1 / 240
      }
    }
  }
  return { lat: lat + cellLat / 2, lon: lon + cellLon / 2 }
}

/** 经纬度 → 6 位网格；超出范围返回 null。 */
export function latLonToGrid(lat, lon) {
  const la = Number(lat)
  const lo = Number(lon)
  if (!Number.isFinite(la) || !Number.isFinite(lo)) return null
  if (la < -90 || la > 90 || lo < -180 || lo > 180) return null
  let y = Math.min(la, 89.999999) + 90
  let x = Math.min(lo, 179.999999) + 180
  const lonField = Math.floor(x / 20)
  const latField = Math.floor(y / 10)
  x -= lonField * 20
  y -= latField * 10
  const lonSquare = Math.floor(x / 2)
  const latSquare = Math.floor(y)
  x -= lonSquare * 2
  y -= latSquare
  const lonSub = Math.floor(x / (2 / 24))
  const latSub = Math.floor(y / (1 / 24))
  return String.fromCharCode(A + lonField) + String.fromCharCode(A + latField)
    + lonSquare + latSquare
    + String.fromCharCode(A + lonSub) + String.fromCharCode(A + latSub)
}

/** 网格方格的西南/东北角，供地图画矩形（4/6/8 位）。 */
export function gridBounds(grid) {
  const g = String(grid || '').trim().toUpperCase()
  if (g.length < 4) return null
  let lon0 = (g.charCodeAt(0) - A) * 20 - 180
  let lat0 = (g.charCodeAt(1) - A) * 10 - 90
  let w = 20
  let h = 10
  if (g.length >= 4) {
    lon0 += Number(g[2]) * 2
    lat0 += Number(g[3])
    w = 2
    h = 1
    if (g.length >= 6) {
      lon0 += (g.charCodeAt(4) - A) * (2 / 24)
      lat0 += (g.charCodeAt(5) - A) * (1 / 24)
      w = 2 / 24
      h = 1 / 24
      if (g.length >= 8) {
        lon0 += Number(g[6]) * (2 / 240)
        lat0 += Number(g[7]) * (1 / 240)
        w = 2 / 240
        h = 1 / 240
      }
    }
  }
  return [[lat0, lon0], [lat0 + h, lon0 + w]]
}

/**
 * 浏览器当前位置（WGS84）。
 *
 * 需要 HTTPS 或 localhost；用户拒绝授权/超时会 reject 一个带中文提示的 Error。
 */
export function locateCurrent(options = {}) {
  return new Promise((resolve, reject) => {
    if (typeof navigator === 'undefined' || !navigator.geolocation) {
      reject(new Error('当前浏览器不支持定位'))
      return
    }
    navigator.geolocation.getCurrentPosition(
      (pos) => resolve({
        lat: pos.coords.latitude,
        lon: pos.coords.longitude,
        accuracy: pos.coords.accuracy
      }),
      (err) => {
        const map = {
          1: '定位权限被拒绝，请在浏览器设置里允许本站定位',
          2: '无法获取当前位置（信号/网络不可用）',
          3: '定位超时，请重试'
        }
        reject(new Error(map[err.code] || '定位失败'))
      },
      { enableHighAccuracy: true, timeout: 15000, maximumAge: 60000, ...options }
    )
  })
}

export function formatCoord(v, digits = 4) {
  const n = Number(v)
  return Number.isFinite(n) ? n.toFixed(digits) : ''
}