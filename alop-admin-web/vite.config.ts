import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import path from 'node:path';

export default defineConfig({
  plugins: [react()],
  resolve: {
    alias: {
      '@': path.resolve(__dirname, 'src'),
    },
  },
  build: {
    target: 'es2022',
    // Ant Design 5 + rc-* + @ant-design/* share internal circular references and must remain
    // in a single acyclic vendor chunk (~330 kB gzip) to prevent Rollup TDZ init errors;
    // all 16 business consoles stay code-split via React.lazy (7–69 kB each).
    chunkSizeWarningLimit: 1200,
    rollupOptions: {
      output: {
        manualChunks(id) {
          if (id.includes('node_modules')) {
            const norm = id.replace(/\\/g, '/');
            if (norm.includes('/echarts/') || norm.includes('/zrender/')) return 'vendor-echarts';
            if (norm.includes('/antd/') || norm.includes('/@ant-design/') || norm.includes('/rc-')) {
              return 'vendor-antd';
            }
            if (norm.includes('/@phosphor-icons/')) return 'vendor-icons';
            if (
              norm.includes('/react/') ||
              norm.includes('/react-dom/') ||
              norm.includes('/scheduler/')
            ) {
              return 'vendor-react';
            }
          }
          return undefined;
        },
      },
    },
  },
  server: {
    port: 5173,
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:48080',
        changeOrigin: true,
      },
      '/.well-known': {
        target: 'http://127.0.0.1:48080',
        changeOrigin: true,
      },
    },
  },
});
