import * as THREE from 'three'
import landData from '@/assets/geo/land-110m.json'

/**
 * 三维地球渲染器（QSO 弧线图）。
 *
 * <p><b>为什么自己画纹理</b>：地球贴图通常靠外部 CDN 的 NASA 图片，
 * 一旦断网或内网部署就白屏。这里用 Natural Earth 110m 陆地轮廓
 * （{@code assets/geo/land-110m.json}，66 KB，公有领域）在浏览器里用 Canvas
 * 现画一张等矩圆柱投影贴图 —— 离线可用、体积小、风格也和深色界面一致。</p>
 *
 * <p><b>为什么用 ShaderMaterial 而不是现成材质</b>：参考图那种「大陆偏灰、
 * 海洋压暗、边缘一圈蓝光」的效果靠 Basic 材质做不出来。这里用一层自写的
 * 球面着色（半球光照 + 菲涅尔边缘光），外面再套一层加色混合的大气层。</p>
 */

/** 经纬度 → 单位球坐标。必须与 THREE.SphereGeometry 的 UV 对齐，否则贴图会歪。 */
export function latLonToVec3(lat, lon, radius = 1, target = new THREE.Vector3()) {
  const phi = (90 - lat) * (Math.PI / 180)
  const theta = (lon + 180) * (Math.PI / 180)
  return target.set(
    -radius * Math.sin(phi) * Math.cos(theta),
    radius * Math.cos(phi),
    radius * Math.sin(phi) * Math.sin(theta)
  )
}

/** 波段配色：整体压在蓝—青—紫区间，避免花花绿绿破坏深空氛围。 */
export const BAND_COLORS = {
  '160m': '#8b5cf6',
  '80m': '#6366f1',
  '60m': '#4f7cf7',
  '40m': '#3b82f6',
  '30m': '#0ea5e9',
  '20m': '#22d3ee',
  '17m': '#2dd4bf',
  '15m': '#34d399',
  '12m': '#a3e635',
  '10m': '#fbbf24',
  '6m': '#fb923c',
  '2m': '#f472b6',
  '70cm': '#e879f9'
}
const FALLBACK_COLOR = '#4f8cff'
const HOT_COLOR = '#ff5a3c'

/** 计算过程复用的临时向量，避免每帧/每条弧线都 new 一堆 Vector3 把 GC 拖垮。 */
const _v1 = new THREE.Vector3()
const _v2 = new THREE.Vector3()
const _v3 = new THREE.Vector3()
const _p0 = new THREE.Vector3()
const _p1 = new THREE.Vector3()

export const colorOfBand = (band) => BAND_COLORS[band] || FALLBACK_COLOR

/** 画一张等矩圆柱投影的陆地贴图（含 1 圈暗色海岸线）。 */
function buildEarthTexture(width = 2048) {
  const height = width / 2
  const canvas = document.createElement('canvas')
  canvas.width = width
  canvas.height = height
  const ctx = canvas.getContext('2d')

  // 海洋：从赤道向两极略亮的深蓝，避免整块死黑
  const ocean = ctx.createLinearGradient(0, 0, 0, height)
  ocean.addColorStop(0, '#0b1a28')
  ocean.addColorStop(0.5, '#122b40')
  ocean.addColorStop(1, '#0b1a28')
  ctx.fillStyle = ocean
  ctx.fillRect(0, 0, width, height)

  const toX = (lon) => ((lon + 180) / 360) * width
  const toY = (lat) => ((90 - lat) / 180) * height

  const tracePath = (rings) => {
    const path = new Path2D()
    rings.forEach((ring) => {
      for (let i = 0; i < ring.length; i += 2) {
        const x = toX(ring[i])
        const y = toY(ring[i + 1])
        if (i === 0) path.moveTo(x, y)
        else path.lineTo(x, y)
      }
      path.closePath()
    })
    return path
  }

  // 陆地先铺一层比海洋亮一档的底色，再描一层冷色海岸线
  ctx.fillStyle = '#46555f'
  ctx.strokeStyle = '#5c7a8f'
  ctx.lineWidth = 1
  landData.polygons.forEach((rings) => {
    const path = tracePath(rings)
    ctx.fill(path)
    ctx.stroke(path)
  })

  // 极地冰盖稍稍提亮，让球顶不至于一片死黑
  const polar = ctx.createLinearGradient(0, 0, 0, height * 0.12)
  polar.addColorStop(0, 'rgba(180, 205, 225, 0.28)')
  polar.addColorStop(1, 'rgba(180, 205, 225, 0)')
  ctx.fillStyle = polar
  ctx.fillRect(0, 0, width, height * 0.12)

  const texture = new THREE.CanvasTexture(canvas)
  texture.colorSpace = THREE.SRGBColorSpace
  texture.anisotropy = 4
  return texture
}

/** 圆形光点贴图（点精灵用），比 PointsMaterial 的方块好看出一个量级。 */
function buildDotTexture(size = 64) {
  const canvas = document.createElement('canvas')
  canvas.width = size
  canvas.height = size
  const ctx = canvas.getContext('2d')
  const g = ctx.createRadialGradient(size / 2, size / 2, 0, size / 2, size / 2, size / 2)
  g.addColorStop(0, 'rgba(255,255,255,1)')
  g.addColorStop(0.35, 'rgba(255,255,255,0.85)')
  g.addColorStop(0.7, 'rgba(255,255,255,0.25)')
  g.addColorStop(1, 'rgba(255,255,255,0)')
  ctx.fillStyle = g
  ctx.fillRect(0, 0, size, size)
  const texture = new THREE.CanvasTexture(canvas)
  texture.colorSpace = THREE.SRGBColorSpace
  return texture
}

export class QsoGlobeScene {
  constructor(canvas, { onHover } = {}) {
    this.canvas = canvas
    this.onHover = onHover
    this.points = []
    this.stations = []
    this.options = { showArcs: true, autoRotate: true, showPoints: true }
    this.disposed = false
    this.reveal = 0
    this.time = 0
    this.hovered = -1
    this.pinned = -1
    this.dragging = false
    this.spinVelocity = 0
    this.pointer = new THREE.Vector2(-10, -10)
    this.raycaster = new THREE.Raycaster()
    this.raycaster.params.Points.threshold = 0.02
    this.clock = new THREE.Clock()

    this.init()
    this.bindEvents()
    this.animate()
  }

  // ------------------------------------------------------------------
  // 场景搭建
  // ------------------------------------------------------------------
  init() {
    const { clientWidth: w, clientHeight: h } = this.canvas
    this.renderer = new THREE.WebGLRenderer({
      canvas: this.canvas,
      antialias: true,
      alpha: true,
      powerPreference: 'high-performance'
    })
    this.renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 2))
    this.renderer.setSize(w || 1, h || 1, false)
    this.renderer.outputColorSpace = THREE.SRGBColorSpace

    this.scene = new THREE.Scene()
    this.camera = new THREE.PerspectiveCamera(42, (w || 1) / (h || 1), 0.1, 200)
    this.camera.position.set(0, 0.55, 3.35)
    // 不 lookAt 的话，抬高相机只会让地球缩到画面下半部
    this.camera.lookAt(0, 0, 0)

    // pivot 管俯仰，spin 管自转；弧线与点都挂在 spin 下，跟着地球一起转
    this.pivot = new THREE.Group()
    this.pivot.rotation.x = 0.16
    this.spin = new THREE.Group()
    this.pivot.add(this.spin)
    this.scene.add(this.pivot)

    this.buildStars()
    this.buildEarth()
    this.buildAtmosphere()
    this.buildLayers()
  }

  buildStars() {
    const count = 1800
    const positions = new Float32Array(count * 3)
    const sizes = new Float32Array(count)
    for (let i = 0; i < count; i++) {
      // 均匀撒在球壳上：方向和半径都随机，近的亮、远的暗
      const u = Math.random() * 2 - 1
      const theta = Math.random() * Math.PI * 2
      const r = 12 + Math.random() * 26
      const s = Math.sqrt(1 - u * u)
      positions[i * 3] = r * s * Math.cos(theta)
      positions[i * 3 + 1] = r * u
      positions[i * 3 + 2] = r * s * Math.sin(theta)
      sizes[i] = 0.6 + Math.random() * 1.8
    }
    const geo = new THREE.BufferGeometry()
    geo.setAttribute('position', new THREE.BufferAttribute(positions, 3))
    geo.setAttribute('aSize', new THREE.BufferAttribute(sizes, 1))

    const mat = new THREE.ShaderMaterial({
      transparent: true,
      depthWrite: false,
      blending: THREE.AdditiveBlending,
      uniforms: { uTime: { value: 0 }, uPixelRatio: { value: this.renderer.getPixelRatio() } },
      vertexShader: /* glsl */ `
        attribute float aSize;
        varying float vSize;
        void main() {
          vSize = aSize;
          vec4 mv = modelViewMatrix * vec4(position, 1.0);
          gl_Position = projectionMatrix * mv;
          gl_PointSize = aSize * 1.6;
        }
      `,
      fragmentShader: /* glsl */ `
        uniform float uTime;
        varying float vSize;
        void main() {
          vec2 d = gl_PointCoord - vec2(0.5);
          float r = length(d);
          if (r > 0.5) discard;
          float core = smoothstep(0.5, 0.0, r);
          // 缓慢呼吸，避免整片星空像死像素
          float twinkle = 0.65 + 0.35 * sin(uTime * 1.7 + vSize * 40.0);
          gl_FragColor = vec4(vec3(0.78, 0.86, 1.0), core * core * twinkle * 0.9);
        }
      `
    })
    this.starField = new THREE.Points(geo, mat)
    this.scene.add(this.starField)
  }

  buildEarth() {
    this.earthTexture = buildEarthTexture(2048)
    const geo = new THREE.SphereGeometry(1, 96, 64)
    this.earthMaterial = new THREE.ShaderMaterial({
      uniforms: {
        uMap: { value: this.earthTexture },
        uLightDir: { value: new THREE.Vector3(-0.42, 0.38, 0.92).normalize() },
        uRim: { value: new THREE.Color('#3f7dff') }
      },
      vertexShader: /* glsl */ `
        varying vec2 vUv;
        varying vec3 vNormalW;
        varying vec3 vPosW;
        void main() {
          vUv = uv;
          vNormalW = normalize(mat3(modelMatrix) * normal);
          vec4 wp = modelMatrix * vec4(position, 1.0);
          vPosW = wp.xyz;
          gl_Position = projectionMatrix * viewMatrix * wp;
        }
      `,
      fragmentShader: /* glsl */ `
        uniform sampler2D uMap;
        uniform vec3 uLightDir;
        uniform vec3 uRim;
        varying vec2 vUv;
        varying vec3 vNormalW;
        varying vec3 vPosW;
        void main() {
          vec3 n = normalize(vNormalW);
          vec3 v = normalize(cameraPosition - vPosW);
          // 柔和的昼夜过渡：光源固定在屏幕侧，地球自转时明暗区不动，像棚拍
          float lit = smoothstep(-0.45, 0.85, dot(n, normalize(uLightDir)));
          vec3 base = texture2D(uMap, vUv).rgb;
          vec3 col = base * mix(1.0, 1.22, lit);
          // 菲涅尔边缘光，给球体一圈冷色轮廓
          float rim = pow(1.0 - max(dot(n, v), 0.0), 3.0);
          col += uRim * rim * 0.55;
          gl_FragColor = vec4(col, 1.0);
        }
      `
    })
    this.earth = new THREE.Mesh(geo, this.earthMaterial)
    this.spin.add(this.earth)

    // 只用于射线遮挡判断：地球后面的点不该被 hover 到
    this.occluder = new THREE.Mesh(
      new THREE.SphereGeometry(0.999, 48, 32),
      new THREE.MeshBasicMaterial({ visible: false })
    )
    this.spin.add(this.occluder)
  }

  buildAtmosphere() {
    const geo = new THREE.SphereGeometry(1.14, 64, 48)
    const mat = new THREE.ShaderMaterial({
      transparent: true,
      side: THREE.BackSide,
      depthWrite: false,
      blending: THREE.AdditiveBlending,
      uniforms: { uColor: { value: new THREE.Color('#2f6bff') } },
      vertexShader: /* glsl */ `
        varying vec3 vNormalV;
        void main() {
          vNormalV = normalize(normalMatrix * normal);
          gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.0);
        }
      `,
      fragmentShader: /* glsl */ `
        uniform vec3 uColor;
        varying vec3 vNormalV;
        void main() {
          float intensity = pow(0.62 - dot(vNormalV, vec3(0.0, 0.0, 1.0)), 4.0);
          gl_FragColor = vec4(uColor, 1.0) * clamp(intensity, 0.0, 1.4) * 0.85;
        }
      `
    })
    this.atmosphere = new THREE.Mesh(geo, mat)
    this.scene.add(this.atmosphere)
  }

  buildLayers() {
    this.arcGeometry = new THREE.BufferGeometry()
    this.arcMaterial = new THREE.ShaderMaterial({
      transparent: true,
      depthWrite: false,
      side: THREE.DoubleSide,
      blending: THREE.AdditiveBlending,
      uniforms: {
        uTime: { value: 0 },
        uReveal: { value: 0 },
        uOpacity: { value: 1 },
        // 半宽按「屏幕像素」换算成世界单位，缩放时线宽才不会跟着变粗变细
        uHalfWidth: { value: 0.003 }
      },
      vertexShader: /* glsl */ `
        attribute float aT;
        attribute float aSeed;
        attribute vec3 aColor;
        attribute float aSide;
        attribute vec3 aSideDir;
        uniform float uHalfWidth;
        varying float vT;
        varying float vSeed;
        varying vec3 vColor;
        varying vec3 vWorld;
        varying float vSide;
        void main() {
          vT = aT;
          vSeed = aSeed;
          vColor = aColor;
          vSide = aSide;
          // 顶点沿「曲线切线 × 径向」的垂直方向撑开，形成一条带子
          vec3 p = position + aSideDir * (aSide * uHalfWidth);
          vec4 wp = modelMatrix * vec4(p, 1.0);
          vWorld = wp.xyz;
          gl_Position = projectionMatrix * viewMatrix * wp;
        }
      `,
      fragmentShader: /* glsl */ `
        uniform float uTime;
        uniform float uReveal;
        uniform float uOpacity;
        varying float vT;
        varying float vSeed;
        varying vec3 vColor;
        varying vec3 vWorld;
        varying float vSide;
        void main() {
          // 逐条错峰生长：seed 越大起步越晚，整体像"依次点亮"
          float p = clamp((uReveal - vSeed * 0.45) / 0.55, 0.0, 1.0);
          float drawn = step(vT, p);
          // 一道光沿弧线跑，形成通信流向
          float head = fract(uTime * 0.18 + vSeed);
          float pulse = smoothstep(0.09, 0.0, abs(vT - head));
          // 背面压暗，避免前后弧线糊成一片
          vec3 v = normalize(cameraPosition - vWorld);
          float facing = smoothstep(-0.15, 0.55, dot(normalize(vWorld), v));
          // 带子两侧做软化，边缘不会出现硬锯齿
          float edge = 1.0 - abs(vSide);
          float soft = smoothstep(0.0, 0.75, edge);
          float alpha = (0.30 + 0.95 * pulse) * drawn * mix(0.16, 1.0, facing) * uOpacity * soft;
          gl_FragColor = vec4(vColor * (0.9 + 1.5 * pulse), alpha);
        }
      `
    })
    this.arcs = new THREE.Mesh(this.arcGeometry, this.arcMaterial)
    this.arcs.frustumCulled = false
    this.spin.add(this.arcs)

    this.dotTexture = buildDotTexture()
    this.pointGeometry = new THREE.BufferGeometry()
    this.pointMaterial = new THREE.PointsMaterial({
      size: 0.032,
      map: this.dotTexture,
      transparent: true,
      depthWrite: false,
      blending: THREE.AdditiveBlending,
      sizeAttenuation: true,
      vertexColors: true
    })
    this.dots = new THREE.Points(this.pointGeometry, this.pointMaterial)
    this.dots.frustumCulled = false
    this.spin.add(this.dots)

    // 悬停高亮：一个跟着鼠标点的光晕
    this.hoverSprite = new THREE.Sprite(
      new THREE.SpriteMaterial({
        map: this.dotTexture,
        color: new THREE.Color(HOT_COLOR),
        transparent: true,
        depthWrite: false,
        blending: THREE.AdditiveBlending
      })
    )
    this.hoverSprite.scale.setScalar(0.13)
    this.hoverSprite.visible = false
    this.spin.add(this.hoverSprite)

    // 台站（弧线起点）：一个常亮的光点 + 一圈缓慢扩散的环
    this.stationGroup = new THREE.Group()
    this.spin.add(this.stationGroup)
  }

  // ------------------------------------------------------------------
  // 数据
  // ------------------------------------------------------------------
  setData({ points = [], stations = [] } = {}) {
    this.points = points
    this.stations = stations
    this.hovered = -1
    this.pinned = -1
    this.reveal = 0
    this.buildPoints()
    this.buildArcs()
    this.buildStations()
    this.arcMaterial.uniforms.uOpacity.value = this.options.showArcs ? 1 : 0
    this.arcs.visible = this.options.showArcs
    this.dots.visible = this.options.showPoints !== false
  }

  /** 同一呼号在图上只用一个点，避免几千条记录把地球糊成一团白。 */
  buildPoints() {
    const seen = new Map()
    const list = []
    this.points.forEach((p, idx) => {
      const key = p.call
      if (!seen.has(key)) {
        seen.set(key, true)
        list.push({ ...p, index: idx })
      }
    })
    this.visiblePoints = list

    const positions = new Float32Array(list.length * 3)
    const colors = new Float32Array(list.length * 3)
    const c = new THREE.Color()
    list.forEach((p, i) => {
      latLonToVec3(p.lat, p.lon, 1.002, _v1)
      positions[i * 3] = _v1.x
      positions[i * 3 + 1] = _v1.y
      positions[i * 3 + 2] = _v1.z
      c.set(p.confirmed ? '#5eead4' : colorOfBand(p.band))
      colors[i * 3] = c.r
      colors[i * 3 + 1] = c.g
      colors[i * 3 + 2] = c.b
    })
    this.dots.geometry?.dispose()
    this.pointGeometry = new THREE.BufferGeometry()
    this.pointGeometry.setAttribute('position', new THREE.BufferAttribute(positions, 3))
    this.pointGeometry.setAttribute('color', new THREE.BufferAttribute(colors, 3))
    this.dots.geometry = this.pointGeometry
  }

  /**
   * 每条 QSO 一道弧线。
   *
   * <p>用三角形带而不是 {@code LineSegments}：WebGL 的线宽在绝大多数驱动上被锁死在 1px，
   * 想做出参考图那种「有厚度的光束」只能自己撑开宽度。带子沿「切线 × 径向」方向展开，
   * 宽度由着色器按屏幕像素换算，缩放时保持稳定。</p>
   */
  buildArcs() {
    const stationMap = new Map(this.stations.map((s) => [s.id, s]))
    const fallback = this.stations[0]
    const valid = this.points.filter((p) => {
      const s = stationMap.get(p.stationId) || fallback
      return s && s.lat != null && s.lon != null
    })
    // 条数越多分得越粗，避免几千条弧线时顶点数爆炸（每条 = 段数 × 6 个顶点）
    const segments = valid.length > 1500 ? 12 : valid.length > 600 ? 18 : 32

    const vertexCount = valid.length * segments * 6
    const positions = new Float32Array(vertexCount * 3)
    const colors = new Float32Array(vertexCount * 3)
    const sideDirs = new Float32Array(vertexCount * 3)
    const sides = new Float32Array(vertexCount)
    const tArr = new Float32Array(vertexCount)
    const seedArr = new Float32Array(vertexCount)

    const start = new THREE.Vector3()
    const end = new THREE.Vector3()
    const mid = new THREE.Vector3()
    const dir = new THREE.Vector3()
    const radial = new THREE.Vector3()
    const sideDir = new THREE.Vector3()
    const color = new THREE.Color()
    const arcPoint = (t, out, a, b, omega, sinOmega) => {
      // 大圆插值（slerp）：跨半球/接近对跖点时不会像二次贝塞尔那样把控制点
      // 归一化成零向量，导致整条弧线塌进地心
      const wa = Math.sin((1 - t) * omega) / sinOmega
      const wb = Math.sin(t * omega) / sinOmega
      out.copy(a).multiplyScalar(wa).addScaledVector(b, wb).normalize()
      const lift = 1 + (0.10 + omega * 0.20) * Math.sin(Math.PI * t)
      out.multiplyScalar(lift)
      return out
    }

    let v = 0
    const emit = (x, y, z, side, t, seed, c, sd) => {
      positions[v * 3] = x
      positions[v * 3 + 1] = y
      positions[v * 3 + 2] = z
      sideDirs[v * 3] = sd.x
      sideDirs[v * 3 + 1] = sd.y
      sideDirs[v * 3 + 2] = sd.z
      sides[v] = side
      tArr[v] = t
      seedArr[v] = seed
      colors[v * 3] = c.r
      colors[v * 3 + 1] = c.g
      colors[v * 3 + 2] = c.b
      v++
    }

    valid.forEach((p, idx) => {
      const s = stationMap.get(p.stationId) || fallback
      latLonToVec3(s.lat, s.lon, 1.0, start)
      latLonToVec3(p.lat, p.lon, 1.0, end)
      const angle = start.angleTo(end)
      if (angle < 0.004) return
      const sinOmega = Math.sin(angle)
      if (sinOmega < 1e-6) return
      color.set(colorOfBand(p.band))
      const seed = (idx * 0.6180339887) % 1

      arcPoint(0, _p0, start, end, angle, sinOmega)
      let px = _p0.x
      let py = _p0.y
      let pz = _p0.z
      for (let i = 1; i <= segments; i++) {
        const t = i / segments
        arcPoint(t, _p1, start, end, angle, sinOmega)
        // 该段的展开方向：切线 × 半径方向，归一化后由着色器按 uHalfWidth 缩放
        dir.set(_p1.x - px, _p1.y - py, _p1.z - pz)
        radial.set(px + _p1.x, py + _p1.y, pz + _p1.z).normalize()
        sideDir.copy(dir).cross(radial)
        if (sideDir.lengthSq() < 1e-10) sideDir.set(0, 1, 0)
        sideDir.normalize()

        const t0 = (i - 1) / segments
        // 两个三角形拼一段：(-,t0) (-,t1) (+,t0) / (+,t0) (-,t1) (+,t1)
        emit(px, py, pz, -1, t0, seed, color, sideDir)
        emit(_p1.x, _p1.y, _p1.z, -1, t, seed, color, sideDir)
        emit(px, py, pz, 1, t0, seed, color, sideDir)

        emit(px, py, pz, 1, t0, seed, color, sideDir)
        emit(_p1.x, _p1.y, _p1.z, -1, t, seed, color, sideDir)
        emit(_p1.x, _p1.y, _p1.z, 1, t, seed, color, sideDir)

        px = _p1.x
        py = _p1.y
        pz = _p1.z
      }
    })

    this.arcGeometry.dispose()
    this.arcGeometry = new THREE.BufferGeometry()
    this.arcGeometry.setAttribute('position', new THREE.BufferAttribute(positions.subarray(0, v * 3), 3))
    this.arcGeometry.setAttribute('aColor', new THREE.BufferAttribute(colors.subarray(0, v * 3), 3))
    this.arcGeometry.setAttribute('aSideDir', new THREE.BufferAttribute(sideDirs.subarray(0, v * 3), 3))
    this.arcGeometry.setAttribute('aSide', new THREE.BufferAttribute(sides.subarray(0, v), 1))
    this.arcGeometry.setAttribute('aT', new THREE.BufferAttribute(tArr.subarray(0, v), 1))
    this.arcGeometry.setAttribute('aSeed', new THREE.BufferAttribute(seedArr.subarray(0, v), 1))
    this.arcs.geometry = this.arcGeometry
  }

  buildStations() {
    this.stationGroup.clear()
    const dot = new THREE.SpriteMaterial({
      map: this.dotTexture,
      color: new THREE.Color('#ffb26b'),
      transparent: true,
      depthWrite: false,
      blending: THREE.AdditiveBlending
    })
    this.stations.forEach((s) => {
      if (s.lat == null || s.lon == null) return
      const pos = latLonToVec3(s.lat, s.lon, 1.004)
      const sprite = new THREE.Sprite(dot.clone())
      sprite.position.copy(pos)
      sprite.scale.setScalar(0.085)
      this.stationGroup.add(sprite)

      const ring = new THREE.Sprite(
        new THREE.SpriteMaterial({
          map: this.dotTexture,
          color: new THREE.Color('#ff7a45'),
          transparent: true,
          opacity: 0.55,
          depthWrite: false,
          blending: THREE.AdditiveBlending
        })
      )
      ring.position.copy(pos)
      ring.scale.setScalar(0.13)
      ring.userData.pulse = Math.random() * Math.PI * 2
      this.stationGroup.add(ring)
    })
  }

  setOptions(options = {}) {
    this.options = { ...this.options, ...options }
    if (this.arcs) {
      this.arcs.visible = this.options.showArcs !== false
      this.arcMaterial.uniforms.uOpacity.value = this.options.showArcs === false ? 0 : 1
    }
    if (this.dots) {
      this.dots.visible = this.options.showPoints !== false
    }
  }

  /** 把某个经纬度转到正对镜头，带一点缓动（不超过一圈，避免长时间旋转）。 */
  flyTo(lat, lon) {
    const target = Math.PI / 2 - (lon + 180) * (Math.PI / 180)
    const current = this.spin.rotation.y
    let delta = ((target - current) % (Math.PI * 2) + Math.PI * 3) % (Math.PI * 2) - Math.PI
    this.flyTarget = { y: current + delta, x: 0.16 - (lat * Math.PI) / 180 * 0.5 }
    this.flyProgress = 0
  }

  setHovered(index) {
    this.hovered = index
    if (index >= 0 && this.visiblePoints && this.visiblePoints[index]) {
      const p = this.visiblePoints[index]
      latLonToVec3(p.lat, p.lon, 1.01, this.hoverSprite.position)
      this.hoverSprite.visible = true
    } else {
      this.hoverSprite.visible = false
    }
    if (this.onHover) {
      this.onHover(index >= 0 && this.visiblePoints ? this.visiblePoints[index] : null)
    }
  }

  // ------------------------------------------------------------------
  // 交互
  // ------------------------------------------------------------------
  bindEvents() {
    this._onPointerDown = (e) => {
      this.dragging = true
      this.lastX = e.clientX
      this.lastY = e.clientY
      this.spinVelocity = 0
      this.canvas.setPointerCapture?.(e.pointerId)
      this.canvas.style.cursor = 'grabbing'
    }
    this._onPointerMove = (e) => {
      const rect = this.canvas.getBoundingClientRect()
      this.pointer.x = ((e.clientX - rect.left) / rect.width) * 2 - 1
      this.pointer.y = -((e.clientY - rect.top) / rect.height) * 2 + 1
      if (this.dragging) {
        const dx = e.clientX - this.lastX
        const dy = e.clientY - this.lastY
        this.lastX = e.clientX
        this.lastY = e.clientY
        this.spin.rotation.y += dx * 0.005
        this.pivot.rotation.x = Math.max(-1.1, Math.min(1.1, this.pivot.rotation.x + dy * 0.004))
        this.spinVelocity = dx * 0.005
      }
    }
    this._onPointerUp = () => {
      this.dragging = false
      this.canvas.style.cursor = 'grab'
    }
    this._onWheel = (e) => {
      e.preventDefault()
      const next = this.camera.position.z + e.deltaY * 0.0016
      this.camera.position.z = Math.max(1.55, Math.min(5.2, next))
    }
    this._onLeave = () => {
      this.dragging = false
      this.pointer.set(-10, -10)
      this.setHovered(-1)
    }
    this._onResize = () => this.resize()

    this.canvas.addEventListener('pointerdown', this._onPointerDown)
    this.canvas.addEventListener('pointermove', this._onPointerMove)
    window.addEventListener('pointerup', this._onPointerUp)
    this.canvas.addEventListener('pointerleave', this._onLeave)
    this.canvas.addEventListener('wheel', this._onWheel, { passive: false })
    this.canvas.style.cursor = 'grab'
    this.resizeObserver = new ResizeObserver(() => this.resize())
    this.resizeObserver.observe(this.canvas)
  }

  resize() {
    const w = this.canvas.clientWidth
    const h = this.canvas.clientHeight
    if (!w || !h) return
    this.renderer.setSize(w, h, false)
    this.camera.aspect = w / h
    this.camera.updateProjectionMatrix()
  }

  pick() {
    if (!this.visiblePoints || !this.visiblePoints.length) return -1
    this.raycaster.setFromCamera(this.pointer, this.camera)
    const hits = this.raycaster.intersectObject(this.dots, false)
    if (!hits.length) return -1
    const point = hits[0].point.clone()
    // 背面的点不该被拾取：法线与视线同向即认为在球背面
    const normal = point.clone().normalize()
    const view = this.camera.position.clone().sub(point).normalize()
    if (normal.dot(view) < 0) return -1
    return hits[0].index
  }

  // ------------------------------------------------------------------
  // 主循环
  // ------------------------------------------------------------------
  animate = () => {
    if (this.disposed) return
    this.frameId = requestAnimationFrame(this.animate)
    const dt = Math.min(this.clock.getDelta(), 0.05)
    this.time += dt
    this.reveal = Math.min(1, this.reveal + dt * 0.85)

    if (!this.dragging) {
      // 松手后保留一点惯性，再回到匀速自转
      this.spin.rotation.y += this.spinVelocity
      this.spinVelocity *= 0.94
      if (this.options.autoRotate) this.spin.rotation.y += dt * 0.035
    }

    if (this.flyTarget) {
      this.flyProgress = Math.min(1, (this.flyProgress || 0) + dt * 1.6)
      const k = 1 - Math.pow(1 - this.flyProgress, 3)
      this.spin.rotation.y += (this.flyTarget.y - this.spin.rotation.y) * k * 0.25
      this.pivot.rotation.x += (this.flyTarget.x - this.pivot.rotation.x) * k * 0.25
      if (this.flyProgress >= 1) this.flyTarget = null
    }

    this.arcMaterial.uniforms.uTime.value = this.time
    this.arcMaterial.uniforms.uReveal.value = this.reveal
    // 把「屏幕上约 2px」换算成世界单位，缩放时弧线粗细保持一致
    const visibleH = 2 * Math.tan((this.camera.fov * Math.PI) / 360) * this.camera.position.z
    this.arcMaterial.uniforms.uHalfWidth.value =
      (1.15 * visibleH) / (this.canvas.clientHeight || 1)
    this.starField.material.uniforms.uTime.value = this.time
    this.starField.rotation.y = -this.spin.rotation.y * 0.06

    // 台站扩散环
    this.stationGroup.children.forEach((child, i) => {
      if (!child.userData || child.userData.pulse === undefined) return
      const phase = (this.time * 0.55 + child.userData.pulse) % 1
      child.scale.setScalar(0.12 + phase * 0.28)
      child.material.opacity = (1 - phase) * 0.5
    })

    if (this.pointer.x > -5) {
      const idx = this.pick()
      if (idx !== this.hovered) this.setHovered(idx)
    }

    this.renderer.render(this.scene, this.camera)
  }

  dispose() {
    this.disposed = true
    cancelAnimationFrame(this.frameId)
    this.resizeObserver?.disconnect()
    this.canvas.removeEventListener('pointerdown', this._onPointerDown)
    this.canvas.removeEventListener('pointermove', this._onPointerMove)
    window.removeEventListener('pointerup', this._onPointerUp)
    this.canvas.removeEventListener('pointerleave', this._onLeave)
    this.canvas.removeEventListener('wheel', this._onWheel)
    this.scene.traverse((obj) => {
      if (obj.geometry) obj.geometry.dispose()
      const mat = obj.material
      if (Array.isArray(mat)) mat.forEach((m) => m.dispose())
      else if (mat) {
        Object.values(mat).forEach((v) => {
          if (v && v.isTexture) v.dispose()
        })
        mat.dispose()
      }
    })
    this.earthTexture?.dispose()
    this.dotTexture?.dispose()
    this.renderer.dispose()
  }
}
