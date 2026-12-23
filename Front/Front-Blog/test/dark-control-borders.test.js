/**
 * 暗色表单样式测试
 * 检查输入框和下拉框在默认、错误与聚焦状态下的边框。
 */
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import { compileStyle, parse } from 'vue/compiler-sfc'

function compileScopedStyles(path) {
  const filename = new URL(path, import.meta.url)
  const { descriptor, errors } = parse(readFileSync(filename, 'utf8'))
  assert.deepEqual(errors, [])
  const result = compileStyle({
    filename: filename.pathname,
    source: descriptor.styles[0].content,
    id: 'data-v-test',
    scoped: true
  })
  assert.deepEqual(result.errors, [])
  return result.code
}

test('评论正文框和友链表单字段使用控件边框，并保留错误态', () => {
  const article = compileScopedStyles('../src/views/Article/index.vue')
  assert.match(article, /\.form-textarea\[data-v-test\]\s*\{[^}]*border: 1px solid var\(--blog-control-border\)/)
  assert.match(article, /\.form-textarea-error\[data-v-test\]:focus\s*\{[^}]*border-color: var\(--blog-error-text\)/)

  const links = compileScopedStyles('../src/views/Links/index.vue')
  assert.match(links, /\.form-input\[data-v-test\],\s*\.form-textarea\[data-v-test\]\s*\{[^}]*border: 1px solid var\(--blog-control-border\)/)
  assert.match(links, /\.form-input-error\[data-v-test\]:focus\s*\{[^}]*border-color: var\(--blog-error-text\)/)
})

test('阅读主题下拉框使用暗色控件边框，并保留焦点描边', () => {
  const markdown = compileScopedStyles('../src/components/article/MarkdownPreview.vue')
  assert.match(markdown, /html\.dark \.reader-theme-select\[data-v-test\]\s*\{[^}]*--el-border-color: var\(--blog-control-border\)/)
  assert.match(markdown, /\.el-select__wrapper\s*\{[^}]*box-shadow: 0 0 0 1px var\(--el-border-color\) inset/)
  assert.match(markdown, /\.el-select__wrapper\.is-focused\s*\{[^}]*box-shadow: 0 0 0 1px var\(--blog-text\) inset/)
})
