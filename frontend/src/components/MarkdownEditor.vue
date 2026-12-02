<template>
  <div class="md-editor">
    <div class="md-toolbar">
      <el-button size="small" @click="prefix('## ')">标题</el-button>
      <el-button size="small" @click="wrap('**', '**', '粗体')">粗体</el-button>
      <el-button size="small" @click="wrap('*', '*', '斜体')">斜体</el-button>
      <el-button size="small" @click="prefix('- ')">列表</el-button>
      <el-button size="small" @click="insertLink">链接</el-button>
      <el-button size="small" @click="insertImage">图片</el-button>
      <el-button size="small" @click="wrap('`', '`', '代码')">代码</el-button>
    </div>
    <div class="md-body">
      <el-input ref="inputRef" v-model="text" type="textarea" :rows="8" resize="vertical"
                placeholder="支持 Markdown：标题、列表、粗体、链接、图片、代码等" />
      <div class="md-preview" v-html="html"></div>
    </div>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { marked } from 'marked'
import DOMPurify from 'dompurify'

const props = defineProps({ modelValue: { type: String, default: '' } })
const emit = defineEmits(['update:modelValue'])
const inputRef = ref(null)

const text = computed({
  get: () => props.modelValue || '',
  set: (v) => emit('update:modelValue', v)
})
const html = computed(() => DOMPurify.sanitize(marked.parse(text.value || '')))

function apply(fn) {
  const el = inputRef.value?.textarea
  const value = text.value || ''
  const start = el?.selectionStart ?? value.length
  const end = el?.selectionEnd ?? value.length
  const next = fn(value, start, end)
  text.value = next.value
  requestAnimationFrame(() => {
    if (el) {
      el.focus()
      el.selectionStart = next.start
      el.selectionEnd = next.end
    }
  })
}

function wrap(before, after, placeholder) {
  apply((value, start, end) => {
    const selected = value.slice(start, end) || placeholder
    return {
      value: value.slice(0, start) + before + selected + after + value.slice(end),
      start: start + before.length,
      end: start + before.length + selected.length
    }
  })
}

function prefix(mark) {
  apply((value, start, end) => {
    const lineStart = value.lastIndexOf('\n', start - 1) + 1
    return {
      value: value.slice(0, lineStart) + mark + value.slice(lineStart),
      start: start + mark.length,
      end: end + mark.length
    }
  })
}

function insertLink() {
  apply((value, start, end) => {
    const label = value.slice(start, end) || '链接文字'
    const snippet = `[${label}](https://)`
    return {
      value: value.slice(0, start) + snippet + value.slice(end),
      start: start + label.length + 3,
      end: start + snippet.length - 1
    }
  })
}

function insertImage() {
  apply((value, start, end) => {
    const snippet = '![图片说明](https://)'
    return {
      value: value.slice(0, start) + snippet + value.slice(end),
      start: start + snippet.length - 1,
      end: start + snippet.length
    }
  })
}
</script>

<style scoped>
.md-toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 8px;
}
.md-body {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  gap: 12px;
}
.md-preview {
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  padding: 10px 12px;
  min-height: 180px;
  max-height: 320px;
  overflow: auto;
  background: #f8fafc;
  line-height: 1.7;
}
.md-preview :deep(h1), .md-preview :deep(h2), .md-preview :deep(h3) {
  margin: 0.4em 0;
}
.md-preview :deep(img) {
  max-width: 100%;
}
@media (max-width: 900px) {
  .md-body { grid-template-columns: 1fr; }
}
</style>