import { fileURLToPath, URL } from 'node:url'
import AutoImport from 'unplugin-auto-import/vite'
import IconsResolver from 'unplugin-icons/resolver'
import Icons from 'unplugin-icons/vite'
import Components from 'unplugin-vue-components/vite'
import vueDevTools from 'vite-plugin-vue-devtools'
import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ command, mode }) => {
  const env = loadEnv(mode, process.cwd(), '')

  return {
    plugins: [
      vue(),
      command === 'serve' ? vueDevTools() : null,
      AutoImport({
        imports: ['vue', 'pinia'],
        resolvers: [IconsResolver({ prefix: 'Icon' })],
        eslintrc: {
          enabled: true,
          filepath: './.eslintrc-auto-import.json',
          globalsPropValue: true
        },
        dts: false
      }),
      Components({
        dirs: ['src/components'],
        resolvers: [IconsResolver()],
        dts: false
      }),
      Icons({ autoInstall: false, compiler: 'vue3' })
    ].filter(Boolean),
    resolve: {
      alias: { '@': fileURLToPath(new URL('./src', import.meta.url)) }
    },
    build: {
      minify: 'terser',
      terserOptions: {
        compress: { drop_console: true, drop_debugger: true, pure_funcs: ['console.log'] },
        format: { comments: false }
      }
    },
    server: {
      host: '127.0.0.1',
      cors: false,
      port: 5173,
      strictPort: true,
      proxy: {
        '/api/v1/home/': {
          target: env.API_PROXY_TARGET || 'http://localhost:5922',
          changeOrigin: true,
          ws: true,
          configure(proxy) {
            // 在线握手只转发票据流程所需的请求，不转发同一回环主机上的 Cookie。
            proxy.on('proxyReqWs', (request) => request.removeHeader('cookie'))
          }
        }
      }
    }
  }
})
