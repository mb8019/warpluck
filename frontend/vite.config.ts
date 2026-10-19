import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  server: {
    // 개발 중에는 Spring Boot(8080)로 API를 넘긴다
    proxy: { '/api': 'http://localhost:8080' },
  },
})
