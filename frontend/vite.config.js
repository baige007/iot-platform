import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'

export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url))
    }
  },
  server: {
    port: 5173,
    // 本地开发用代理把 /api 转到网关，而不是直连认证服务。
    // 好处：前端代码里的路径与生产完全一致（都是 /api/v1/...），
    // 且同源请求不触发 CORS，省掉一类只在开发期出现的问题。
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:9000',
        changeOrigin: true
      }
    }
  },
  build: {
    // 关掉 sourcemap 的体积开销；需要排查线上问题时临时打开
    sourcemap: false,
    chunkSizeWarningLimit: 1500,
    rollupOptions: {
      output: {
        // 把体积大且不常变的库拆出去，改业务代码时用户不用重新下载整个包。
        // echarts 暂不列入：现在还没有页面用它，列进来会生成一个空 chunk 并告警，
        // 等监测概览/详情接入图表后由 Vite 自动拆成共享包即可。
        manualChunks: {
          vue: ['vue', 'vue-router', 'pinia'],
          element: ['element-plus', '@element-plus/icons-vue']
        }
      }
    }
  }
})
