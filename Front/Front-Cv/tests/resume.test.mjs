import assert from 'node:assert/strict'
import { after, before, test } from 'node:test'
import { chromium } from 'playwright-core'
import { createServer } from 'vite'

const code = `  const longLine = '${'文字'.repeat(80)}';`
const htmlContent = `<h2>正文开头</h2>
<p>第一行<br>第二行包含<strong>粗体</strong>、<code>inline</code>和<a href="https://example.test/" rel="nofollow noopener noreferrer">链接</a>。</p>
<ol start="3"><li>外层<ul><li>内层</li></ul></li></ol>
<blockquote><p>引用</p></blockquote>
<pre><code class="language-js">${code}\n</code></pre>
<table><thead><tr><th>字段</th></tr></thead><tbody><tr><td>值</td></tr></tbody></table>
${'<p>正文段落</p>'.repeat(18)}<p>正文结尾</p>`

let server
let browser

before(async () => {
  server = await createServer({ server: { host: '127.0.0.1', port: 0 } })
  await server.listen()
  browser = await chromium.launch({ channel: process.env.CV_TEST_BROWSER || 'chrome' })
})

after(async () => {
  await browser?.close()
  await server?.close()
})

function pageData(records) {
  return { page: 1, pageSize: 100, total: String(records.length), totalPages: '1', records }
}

async function openResume(t, { width = 1280, totals = [12, 11, 8, 12] } = {}) {
  const page = await browser.newPage({ viewport: { width, height: 720 }, colorScheme: 'light' })
  t.after(() => page.close())
  const experiences = totals.slice(0, 3).flatMap((total, experienceType) => Array.from({ length: total }, (_, index) => ({
    experienceId: String(experienceType * 100 + index + 1), experienceType, title: `经历 ${index + 1}`,
    subtitle: null, logoUrl: null, startDate: '2020-01-01', endDate: null, sortOrder: index,
    htmlContent: experienceType === 0 && index === 0 ? htmlContent : '',
  })))
  const skills = Array.from({ length: totals[3] }, (_, index) => ({
    skillId: String(index + 1), name: `技能 ${index + 1}`, description: null, icon: null, sortOrder: index,
  }))
  const responses = new Map([
    ['profile', null], ['social-links', []], ['experiences', pageData(experiences)], ['skills', pageData(skills)],
    ['analytics/page-views', { recorded: true }],
  ])

  await page.route('**/api/v1/cv/**', async (route) => {
    const endpoint = new URL(route.request().url()).pathname.slice('/api/v1/cv/'.length)
    if (!responses.has(endpoint)) {
      await route.fulfill({ status: 400, json: { code: 'VALIDATION_ERROR' } })
      return
    }
    await route.fulfill({ json: { code: 'OK', data: responses.get(endpoint) } })
  })
  await page.goto(server.resolvedUrls.local[0])
  await page.locator('#projects-list').waitFor()
  await page.locator('#skills-list').waitFor()
  return page
}

test('四个区块各自分批展开，打印展示全部条目', async (t) => {
  const page = await openResume(t)
  const groups = [
    ['education', [5, 10, 12]], ['work', [5, 10, 11]],
    ['projects', [3, 6, 8]], ['skills', [5, 10, 12]],
  ]
  await page.emulateMedia({ media: 'print' })
  assert.equal(await page.locator('.more-button:visible').count(), 0)
  for (const [id, counts] of groups) {
    assert.equal(await page.locator(`#${id}-list > li:visible`).count(), counts.at(-1), id)
  }
  await page.emulateMedia({ media: 'screen' })
  for (const [id, counts] of groups) {
    const items = page.locator(`#${id}-list > li:visible`)
    const more = page.locator(`#${id} .more-button`)
    assert.equal(await items.count(), counts[0], id)
    for (const count of counts.slice(1)) {
      await more.click()
      assert.equal(await items.count(), count, id)
    }
    assert.equal(await more.count(), 0, id)
    assert.equal(await items.last().locator('h3').textContent(), `${id === 'skills' ? '技能' : '经历'} ${counts.at(-1)}`)
  }
})

test('正好等于或低于上限的区块不显示展开按钮', async (t) => {
  const page = await openResume(t, { totals: [5, 4, 3, 1] })
  assert.equal(await page.locator('.more-button').count(), 0)
})

for (const width of [1280, 320]) {
  test(`${width}px 视口支持完整 Markdown 和吸顶锚点`, async (t) => {
    const page = await openResume(t, { width })
    const markdown = page.locator('.markdown-body')
    assert.equal(await markdown.locator('h2').textContent(), '正文开头')
    assert.equal(await markdown.locator('p').last().textContent(), '正文结尾')
    assert.equal(await markdown.locator('ol').getAttribute('start'), '3')
    assert.equal(await markdown.locator('ol ul li').textContent(), '内层')
    assert.equal(await markdown.locator('strong').textContent(), '粗体')
    assert.equal(await markdown.locator('p > code').textContent(), 'inline')
    assert.equal(await markdown.locator('p br').count(), 1)
    assert.equal(await markdown.locator('a').getAttribute('href'), 'https://example.test/')
    assert.equal(await markdown.locator('blockquote p').textContent(), '引用')
    assert.equal(await markdown.locator('pre code').textContent(), `${code}\n`)
    assert.equal(await markdown.locator('td').textContent(), '值')
    assert.ok(await markdown.evaluate((element) => element.clientHeight > 520 && element.scrollHeight === element.clientHeight))
    assert.ok(await markdown.locator('pre').evaluate((element) => element.scrollWidth > element.clientWidth))
    assert.ok(await markdown.locator('td').evaluate((element) => getComputedStyle(element).borderTopWidth === '1px'))
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth === innerWidth))

    const themeButton = page.getByRole('button', { name: '切换深色主题' })
    await themeButton.click()
    assert.equal(await markdown.evaluate((element) => getComputedStyle(element).colorScheme), 'dark')

    await page.evaluate(() => window.scrollTo({ top: document.body.scrollHeight, behavior: 'instant' }))
    const nav = page.getByRole('navigation', { name: '简历章节' })
    await page.waitForFunction(() => Math.abs(document.querySelector('.section-nav').getBoundingClientRect().top) < 1)
    assert.equal(await nav.getByRole('link').count(), 4)
    await nav.getByRole('link', { name: '专业技能' }).click({ trial: true })
    const link = nav.getByRole('link', { name: '教育经历' })
    await link.click()
    await page.waitForFunction(() => {
      const navBottom = document.querySelector('.section-nav').getBoundingClientRect().bottom
      const headingTop = document.querySelector('#education-title').getBoundingClientRect().top
      return location.hash === '#education' && headingTop >= navBottom && headingTop < navBottom + 56
    })
  })
}
