import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { PUBLIC_LANGUAGES, PUBLIC_MESSAGES } from '@/i18n/public'
import i18n from '@/i18n'

const STORAGE_KEY = 'gbq_public_locale'
function detectLanguage() {
  const list = navigator.languages || [navigator.language || 'zh-CN']
  for (const raw of list) {
    const l = String(raw).toLowerCase()
    if (l.includes('-mo')) return 'zh-MO'
    if (l.includes('zh-hant') || l.includes('-tw') || l.includes('-hk')) return 'zh-HK'
    if (l.startsWith('zh')) return 'zh-CN'
    if (l.startsWith('ja')) return 'ja'
    if (l.startsWith('es')) return 'es'
    if (l.startsWith('en')) return 'en'
  }
  return 'zh-CN'
}

const lang = ref(localStorage.getItem(STORAGE_KEY) || detectLanguage())

const NORMALIZED = {}
for (const [code, dict] of Object.entries(PUBLIC_MESSAGES)) {
  const n = {}
  for (const [k, v] of Object.entries(dict)) n[k.replace(/\s+/g, '')] = v
  NORMALIZED[code] = n
}

function lookup(text) {
  const dict = PUBLIC_MESSAGES[lang.value]
  if (!dict) return null
  return dict[text] ?? NORMALIZED[lang.value]?.[text.replace(/\s+/g, '')] ?? null
}

/** 保留原文首尾空白，只翻译核心文本。 */
function translateText(text) {
  const m = /^(\s*)([\s\S]*?)(\s*)$/.exec(text)
  if (!m) return text
  const core = m[2]
  const hit = lookup(core)
  if (!hit) return text
  return m[1] + hit + m[3]
}

const SKIP = new Set(['SCRIPT', 'STYLE', 'NOSCRIPT', 'TEXTAREA'])
let observer = null

function translateNode(root) {
  if (!root || root.nodeType !== 1) return
  const walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, {
    acceptNode(node) {
      if (!node.nodeValue || !node.nodeValue.trim()) return NodeFilter.FILTER_REJECT
      let p = node.parentElement
      while (p) {
        if (SKIP.has(p.tagName) || p.classList.contains('pub-lang-bar')) return NodeFilter.FILTER_REJECT
        p = p.parentElement
      }
      return NodeFilter.FILTER_ACCEPT
    }
  })
  const nodes = []
  while (walker.nextNode()) nodes.push(walker.currentNode)
  for (const node of nodes) {
    const next = translateText(node.nodeValue)
    if (next !== node.nodeValue) node.nodeValue = next
  }
  // placeholder / title / aria-label
  for (const el of root.querySelectorAll('[placeholder], [title], [aria-label]')) {
    for (const attr of ['placeholder', 'title', 'aria-label']) {
      const v = el.getAttribute(attr)
      if (v) {
        const next = translateText(v)
        if (next !== v) el.setAttribute(attr, next)
      }
    }
  }
}

function apply() {
  for (const el of document.querySelectorAll('.pub-wrap')) translateNode(el)
  document.documentElement.lang = lang.value
  // 让 CountryTag 等组件也切换语言：非中文统一用英文实体名
  const global = ['zh-CN', 'zh-HK', 'zh-MO'].includes(lang.value) ? 'zh-CN' : 'en'
  if (i18n.global.locale.value !== global) i18n.global.locale.value = global
}

export function usePublicLang() {
  const languages = PUBLIC_LANGUAGES
  const locale = computed(() => lang.value)
  const isTranslated = computed(() => lang.value !== 'zh-CN')

  function t(zh) {
    return lookup(zh) || zh
  }

  function setLang(code) {
    lang.value = code
    localStorage.setItem(STORAGE_KEY, code)
    apply()
  }

  onMounted(() => {
    apply()
    observer = new MutationObserver(() => apply())
    observer.observe(document.body, { subtree: true, childList: true, characterData: true })
  })
  onBeforeUnmount(() => {
    if (observer) observer.disconnect()
    observer = null
  })

  return { languages, locale, isTranslated, t, setLang, apply }
}