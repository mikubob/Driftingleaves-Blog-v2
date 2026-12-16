import { readFileSync } from 'node:fs'
import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'
import { fileURLToPath, URL } from 'node:url'
import vueDevTools from 'vite-plugin-vue-devtools'
import AutoImport from 'unplugin-auto-import/vite'
import Components from 'unplugin-vue-components/vite'
import { ElementPlusResolver } from 'unplugin-vue-components/resolvers'
import Icons from 'unplugin-icons/vite'
import IconsResolver from 'unplugin-icons/resolver'

export default defineConfig(({ command, mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const https =
    command === 'serve' && env.DEV_HTTPS_KEY && env.DEV_HTTPS_CERT
      ? {
          key: readFileSync(env.DEV_HTTPS_KEY),
          cert: readFileSync(env.DEV_HTTPS_CERT)
        }
      : undefined
  return {
    plugins: [
      vue(),
      command === 'serve' ? vueDevTools() : null,
      AutoImport({
        imports: ['vue', 'vue-router', 'pinia'],
        resolvers: [
          ElementPlusResolver(),
          IconsResolver({ prefix: 'Icon', enabledCollections: ['ep'] })
        ],
        eslintrc: {
          enabled: true,
          filepath: './.eslintrc-auto-import.json',
          globalsPropValue: true
        },
        dts: false
      }),
      Components({
        dirs: ['src/components'],
        resolvers: [ElementPlusResolver(), IconsResolver({ enabledCollections: ['ep'] })],
        dts: false
      }),
      Icons({ autoInstall: false, compiler: 'vue3' })
    ].filter(Boolean),
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url))
      }
    },
    build: {
      minify: 'terser',
      terserOptions: {
        compress: { drop_console: true, drop_debugger: true, pure_funcs: ['console.log'] },
        format: { comments: false }
      },
      rollupOptions: {
        output: {
          manualChunks(id) {
            if (!id.includes('node_modules')) {
              return
            }
            if (id.includes('highlight.js')) {
              return 'highlight'
            }
            if (
              id.includes('vue-router') ||
              id.includes('pinia') ||
              id.includes('/vue/') ||
              id.includes('\\vue\\') ||
              id.includes('@vue/')
            ) {
              return 'vue-vendor'
            }
          }
        }
      }
    },
    server: {
      host: '127.0.0.1',
      cors: false,
      https,
      port: 5174,
      strictPort: true,
      proxy: {
        '/api/v1/blog/': {
          target: env.API_PROXY_TARGET || 'http://localhost:5922',
          changeOrigin: true,
          ws: true,
          configure(proxy) {
            // 在线握手只使用一次性票据，代理不转发 Cookie。
            proxy.on('proxyReqWs', (request) => request.removeHeader('cookie'))
          }
        }
      }
    }
  }
})
