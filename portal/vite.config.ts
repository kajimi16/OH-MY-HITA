import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
import tailwindcss from '@tailwindcss/vite'

const basePath = process.env.VITE_BASE_PATH || '/OH-MY-HITA/'

export default defineConfig({
  base: basePath,
  plugins: [react(), tailwindcss()],
})
