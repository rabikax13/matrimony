import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

const securityHeaders = {
  'X-Content-Type-Options': 'nosniff',
  'X-Frame-Options': 'DENY',
  'Referrer-Policy': 'no-referrer',
  'Permissions-Policy': 'camera=(self), microphone=(self), geolocation=(), payment=()',
  'Cross-Origin-Resource-Policy': 'same-origin',
}

function contentPolicy(development: boolean) {
  const inline = development ? " 'unsafe-inline'" : ''
  return [
    "default-src 'self'",
    "object-src 'none'",
    "frame-ancestors 'none'",
    "base-uri 'self'",
    "form-action 'self'",
    "media-src 'self' blob:",
    "img-src 'self' blob: data:",
    "connect-src 'self' ws://localhost:* ws://127.0.0.1:*",
    "script-src 'self'" + inline,
    "style-src 'self'" + inline,
  ].join('; ')
}

const apiProxy = {
  target: process.env.MATRIMONY_API_TARGET || 'http://127.0.0.1:8080',
  changeOrigin: false,
}

// The React development preamble and Vite-injected CSS need inline content.
export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1',
    cors: false,
    headers: { ...securityHeaders, 'Content-Security-Policy': contentPolicy(true) },
    proxy: {
      '^/api/chats/[^/]+/socket$': {
        ...apiProxy,
        ws: true,
      },
      '/api': apiProxy,
    },
  },
  preview: {
    host: '0.0.0.0',
    cors: false,
    allowedHosts: ['finger-mini-pond-bridges.trycloudflare.com'],
    headers: { ...securityHeaders, 'Content-Security-Policy': contentPolicy(false) },
  },
})
