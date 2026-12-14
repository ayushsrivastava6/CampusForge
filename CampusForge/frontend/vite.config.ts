import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

const backend = process.env.CAMPUSFORGE_BACKEND_URL ?? 'http://localhost:8080'

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    proxy: {
      '/actuator': backend,
      '/api/v1': backend,
    },
  },
  preview: {
    proxy: {
      '/actuator': backend,
      '/api/v1': backend,
    },
  },
})
