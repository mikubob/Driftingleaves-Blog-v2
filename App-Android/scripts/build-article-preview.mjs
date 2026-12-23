/**
 * 构建文章离线预览资源
 * 将脚本和样式打包到 Gradle 指定的目录，再复制预览页入口。
 */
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
