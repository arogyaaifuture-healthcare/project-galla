/// <reference types="vitest/config" />
import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'
export default defineConfig({
  plugins: [react()],
  server: { proxy: { '/api': 'http://localhost:8080' } },
  preview: { proxy: { '/api': 'http://localhost:8080' } },
  test: { environment: 'jsdom', setupFiles: ['./src/setupTests.ts'], globals: true,
    coverage: { provider: 'v8', include: ['src/**/*.{ts,tsx}'], exclude: ['src/**/*.test.tsx', 'src/lib/api-types.ts', 'src/main.tsx', 'src/setupTests.ts', 'src/ui/Hero3D.tsx'], reporter: ['text-summary', 'text'], thresholds: { lines: 75, statements: 65, functions: 60, branches: 59 } } },
})
