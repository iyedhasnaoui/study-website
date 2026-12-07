import tailwindcss from '@tailwindcss/vite'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react(), tailwindcss()],
  // One set of env files for the whole project, in the repository root. Only VITE_* variables reach the browser bundle.
  envDir: '..',
  server: {
    host: '0.0.0.0',
    port: 5173,
    strictPort: true
  }
})
