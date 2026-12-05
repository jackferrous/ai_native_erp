import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import { resolve } from 'path';

export default defineConfig({
  plugins: [react()],
  server: {
    // 0.0.0.0：监听所有网卡，允许局域网内其他机器访问
    host: '0.0.0.0',
    port: 5173,
    strictPort: true,
    proxy: {
      // API 代理到本机后端；后端已绑定 0.0.0.0:8766
      '/api': {
        target: 'http://127.0.0.1:8766',
        changeOrigin: true
      }
    }
  },
  preview: {
    // 生产预览同样允许局域网访问
    host: '0.0.0.0',
    port: 5173,
    strictPort: true
  },
  build: {
    outDir: 'dist',
    sourcemap: true,
    // antd + Ant Design X 全量约 1 MB（gzip 328 KB），属预期体积
    chunkSizeWarningLimit: 1200,
    rollupOptions: {
      // 多页面入口：主控制台 index.html + 独立 3D 工厂 factory.html
      input: {
        main: resolve(__dirname, 'index.html'),
        factory: resolve(__dirname, 'factory.html')
      },
      output: {
        manualChunks: {
          react: ['react', 'react-dom'],
          antd: ['antd', '@ant-design/x'],
          three: ['three', '@react-three/fiber', '@react-three/drei']
        }
      }
    }
  }
});
