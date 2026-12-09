/** 打包文章离线预览页面所需的脚本、样式与 HTML 到指定 Android assets 目录。 */
import { build } from 'esbuild'
import { copyFile, mkdir } from 'node:fs/promises'
import { resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

if (!process.argv[2]) throw new Error('请指定预览资源输出目录')
const output = resolve(process.argv[2])
const source = fileURLToPath(new URL('../preview/', import.meta.url))
await mkdir(output, { recursive: true })
await build({
  absWorkingDir: source,
  entryPoints: ['preview.mjs', 'preview.css'],
  outdir: output,
  bundle: true,
  minify: true,
  target: 'chrome80',
  define: { 'process.env.NODE_ENV': '"production"' },
})
await copyFile(new URL('../preview/index.html', import.meta.url), `${output}/index.html`)
