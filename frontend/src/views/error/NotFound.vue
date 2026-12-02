<template>
  <div class="nf">
    <div class="code num">404</div>
    <h1>页面不存在</h1>
    <p>地址可能已变更，或者你没有访问该页面的入口。</p>
    <div class="actions">
      <el-button type="primary" @click="$router.replace('/overview')">回到监测概览</el-button>
      <el-button @click="$router.back()">返回上一页</el-button>
    </div>
  </div>
</template>

<script setup>
</script>

<style scoped>
.nf {
  min-height: 100%;
  display: grid;
  place-content: center;
  justify-items: center;
  gap: 10px;
  padding: 60px 24px;
  text-align: center;
  background: var(--bg-page);
}

.code {
  font-size: 84px;
  font-weight: 700;
  line-height: 1;
  letter-spacing: 4px;
  background: linear-gradient(135deg, #2b6cff, #7fd4ff);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

h1 {
  margin: 8px 0 0;
  font-size: 20px;
  color: var(--ink-900);
}

p {
  margin: 0;
  color: var(--ink-500);
  font-size: 13.5px;
}

.actions {
  margin-top: 18px;
  display: flex;
  gap: 10px;
}
</style>
