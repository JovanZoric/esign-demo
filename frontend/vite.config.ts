import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import fs from 'fs'
import path from 'path'

// Copy pdfjs worker for compatibility with v3.x
const copyPdfjsWorker = () => {
  return {
    name: 'copy-pdfjs-worker',
    writeBundle() {
      const source = path.resolve('node_modules/pdfjs-dist/build/pdf.worker.min.js')
      const dest = path.resolve('esign/pdfjs_worker.js')
      
      try {
        if (fs.existsSync(source)) {
          fs.copyFileSync(source, dest)
          console.log('Copied PDF.js worker to build output')
        }
      } catch (e) {
        console.warn('Warning: Could not copy PDF.js worker, build may fail at runtime')
      }
    }
  }
}

// https://vitejs.dev/config/
export default defineConfig({
  base: '/esign/',
  plugins: [react(), copyPdfjsWorker()],
  build: {
    outDir: 'esign'
  },
  server: {
    port: 5174,
    proxy: {
      '/api': {
        target: 'http://localhost:8082',
        changeOrigin: true,
        rewrite: (path) => path.replace(/^\/api/, ''),
      }
    }
  },
  optimizeDeps: {
    include: ['pdfjs-dist']
  }
})
