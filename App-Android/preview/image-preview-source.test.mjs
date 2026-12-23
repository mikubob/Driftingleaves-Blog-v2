/**
 * 图片来源测试
 * 区分站内附件与外链，确保只有需要授权的附件走后台下载。
 */
import assert from 'node:assert/strict'
import { test } from 'node:test'

import { coverAttachment, resolveImageUrl } from '../src/lib/image-preview-source.ts'

const site = 'https://example.test'

test('识别文章草稿的站内封面及后台附件地址', () => {
  const url = resolveImageUrl(' /api/v1/blog/articles/24/files/42/content ', site + '/')
  assert.equal(url, `${site}/api/v1/blog/articles/24/files/42/content`)
  assert.deepEqual(coverAttachment(url, site, 'article'), { articleId: '24', fileId: '42' })
  assert.deepEqual(coverAttachment(url.replace('/blog/', '/admin/') + '?v=2', site, 'article'),
    { articleId: '24', fileId: '42' })
})

test('支持旧曲目附件，公开展示图和外站地址不走后台下载', () => {
  const path = '/api/v1/blog/music/files/38/content'
  assert.deepEqual(coverAttachment(resolveImageUrl(path, site), site, 'music'), { fileId: '38' })
  assert.equal(coverAttachment(resolveImageUrl(path, site), site, 'article'), undefined)
  assert.equal(coverAttachment(`${site}.invalid${path}`, site, 'music'), undefined)
  assert.equal(coverAttachment(`${site}/api/v1/blog/display-images/38`, site, 'music'), undefined)
})

test('空链接和图标键使用默认占位', () => {
  assert.equal(resolveImageUrl(' ', site), undefined)
  assert.equal(resolveImageUrl('icon-github', site), undefined)
  assert.equal(resolveImageUrl('//elsewhere.test/image.png', site), undefined)
})
