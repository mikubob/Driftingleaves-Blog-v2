/**
 * 图片预览地址测试
 * 区分公开图片、需登录的附件和不可预览的图标键。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { imagePreviewSource } from '../src/utils/markdown.js'

test('保留图片外链和站内路径，忽略图标键及不支持的协议', () => {
  assert.equal(imagePreviewSource(' https://example.test/cover.webp '), 'https://example.test/cover.webp')
  assert.equal(imagePreviewSource('/images/logo.png'), '/images/logo.png')
  assert.equal(imagePreviewSource('//example.test/logo.png'), '')
  assert.equal(imagePreviewSource('github'), '')
  assert.equal(imagePreviewSource('javascript:alert(1)'), '')
  assert.equal(imagePreviewSource('   '), '')
})

test('文章和音乐附件使用后台鉴权地址', () => {
  assert.equal(
    imagePreviewSource('https://example.test/api/v1/blog/articles/27/files/123/content'),
    '/api/v1/admin/articles/27/files/123/content',
  )
  assert.equal(
    imagePreviewSource('/api/v1/blog/music/files/123/content'),
    '/api/v1/admin/files/123/content',
  )
  assert.equal(
    imagePreviewSource('/api/v1/admin/files/123/content'),
    '/api/v1/admin/files/123/content',
  )
})
