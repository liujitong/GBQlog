<template>
  <div class="nf-wrap">
    <div class="nf-card">
      <div class="nf-code">404</div>
      <h1>页面不存在</h1>
      <p class="muted">你访问的地址可能已被删除，或者链接有误。</p>
      <div class="nf-actions">
        <el-button type="primary" @click="$router.push('/dashboard')">返回仪表盘</el-button>
        <el-button @click="$router.back()">返回上一页</el-button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.nf-wrap {
  min-height: 100vh;
  display: grid;
  place-items: center;
  padding: 24px;
  background:
    radial-gradient(900px 380px at 50% -10%, #e8f1ff 0%, transparent 60%),
    var(--bg);
}

.nf-card {
  text-align: center;
  max-width: 420px;
}

.nf-code {
  font-size: 84px;
  font-weight: 800;
  letter-spacing: -0.05em;
  line-height: 1;
  background: linear-gradient(135deg, #1f6feb, #0f9d94);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.nf-card h1 {
  margin: 10px 0 6px;
  font-size: 20px;
}

.nf-card p {
  margin: 0 0 20px;
  font-size: 13.5px;
}

.nf-actions {
  display: flex;
  gap: 10px;
  justify-content: center;
}
</style>
