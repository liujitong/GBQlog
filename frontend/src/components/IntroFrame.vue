<template>
  <iframe
    ref="frame"
    class="intro-frame"
    title="首页自定义内容"
    sandbox="allow-scripts allow-popups allow-popups-to-escape-sandbox"
    :style="{ height: height + 'px' }"
    :srcdoc="doc"
    @load="fit"
  />
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'

const props = defineProps({
  html: { type: String, default: '' }
})

const frame = ref(null)
const height = ref(120)

const END = '<' + '/script>'

/**
 * 首页自定义内容：支持完整 HTML / CSS / JS。
 *
 * <p>放在 sandbox iframe 里执行，拿不到父页面的 DOM、localStorage、Cookie 和登录态，
 * 所以站点配置里写脚本也不会把管理端会话暴露出去；需要改样式直接在内容里写
 * {@code <style>} 即可。</p>
 */
const doc = computed(() => `<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
<style>
  html,body{margin:0;padding:0;background:transparent;color:#303133;
    font:14px/1.75 -apple-system,BlinkMacSystemFont,"Segoe UI","PingFang SC","Microsoft YaHei",sans-serif;
    word-break:break-word}
  img,iframe,video{max-width:100%}
  a{color:#2563eb}
  h1,h2,h3{line-height:1.35;margin:.6em 0 .4em}
  p{margin:.4em 0}
  ul,ol{padding-left:1.4em}
  table{border-collapse:collapse}
  td,th{border:1px solid #e5e7eb;padding:4px 8px}
  pre,code{font-family:ui-monospace,Consolas,monospace}
  pre{overflow:auto;background:#f6f8fa;padding:10px;border-radius:6px}
</style></head>
<body>${props.html || ''}
<script>
  function gbqlogFit(){
    var h = Math.max(document.body.scrollHeight, document.documentElement.scrollHeight);
    parent.postMessage({ gbqlogIntroHeight: h }, '*');
  }
  addEventListener('load', gbqlogFit);
  if (window.ResizeObserver) { new ResizeObserver(gbqlogFit).observe(document.documentElement); }
  [80, 300, 1000, 2500].forEach(function (t) { setTimeout(gbqlogFit, t); });
  gbqlogFit();
${END}
</body></html>`)

function fit() {
  const el = frame.value
  if (!el) return
  try {
    const h = el.contentDocument?.documentElement?.scrollHeight
    if (h) height.value = clamp(h)
  } catch (e) {
    // sandbox 下拿不到 contentDocument，交给 postMessage 的高度
  }
}

function clamp(v) {
  return Math.min(Math.max(Number(v) || 0, 80), 4000)
}

function onMessage(e) {
  if (e?.data && typeof e.data.gbqlogIntroHeight === 'number') {
    height.value = clamp(e.data.gbqlogIntroHeight)
  }
}

onMounted(() => window.addEventListener('message', onMessage))
onBeforeUnmount(() => window.removeEventListener('message', onMessage))
</script>

<style scoped>
.intro-frame {
  width: 100%;
  border: 0;
  display: block;
  overflow: hidden;
  background: transparent;
}
</style>