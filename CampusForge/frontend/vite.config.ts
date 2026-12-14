import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'
export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    proxy: {
      '/actuator': process.env.CAMPUSFORGE_BACKEND_URL ?? 'http://localhost:8080',
    },
  },
})
