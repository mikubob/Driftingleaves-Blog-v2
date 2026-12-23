/**
 * 简历页面测试
 * 检查各区块独立展开、全部收起及打印时的完整内容。
 */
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
  // 仅测试允许端口占用时自动顺延，页面始终使用本次服务器实际监听的地址。
  server = await createServer({ server: { host: '127.0.0.1', strictPort: false } })
  await server.listen()
  browser = await chromium.launch({ channel: process.env.CV_TEST_BROWSER || 'chrome' })
})

after(async () => {
  await browser?.close()
  await server?.close()
})

function pageData(records) {
  return {
    page: 1,
    pageSize: 100,
    total: String(records.length),
    totalPages: records.length ? '1' : '0',
    records
  }
}

async function openResume(
  t,
  {
    width = 1280,
    height = 720,
    totals = [12, 11, 8, 12],
    colorScheme = 'light',
    blockStorage = false,
    profile = null,
    socials = [],
    failSkills = false
  } = {}
) {
  const page = await browser.newPage({ viewport: { width, height }, colorScheme })
  t.after(() => page.close())
  if (blockStorage) {
    await page.addInitScript(() => {
      Object.defineProperty(window, 'localStorage', {
        get() {
          throw new DOMException('Storage is blocked', 'SecurityError')
        }
      })
    })
  }
  const experiences = totals.slice(0, 3).flatMap((total, experienceType) =>
    Array.from(Array(total).keys(), (index) => ({
      experienceId: String(experienceType * 100 + index + 1),
      experienceType,
      title: `经历 ${index + 1}`,
      subtitle: null,
      logoUrl: null,
      startDate: '2020-01-01',
      endDate: null,
      sortOrder: index,
      htmlContent: experienceType === 2 && index === 0 ? htmlContent : ''
    }))
  )
  const skills = Array.from(Array(totals[3]).keys(), (index) => ({
    skillId: String(index + 1),
    name: `技能 ${index + 1}`,
    description: null,
    icon: null,
    sortOrder: index
  }))
  const responses = new Map([
    ['profile', profile],
    ['social-links', socials],
    ['experiences', pageData(experiences)],
    ['skills', pageData(skills)],
    ['analytics/page-views', { recorded: true }]
  ])

  await page.route('**/api/v1/cv/**', async (route) => {
    const endpoint = new URL(route.request().url()).pathname.slice('/api/v1/cv/'.length)
    if (endpoint === 'skills' && failSkills) {
      failSkills = false
      await route.fulfill({ status: 400, json: { code: 'VALIDATION_ERROR', msg: '' } })
      return
    }
    if (!responses.has(endpoint)) {
      await route.fulfill({
        status: 400,
        json: { code: 'VALIDATION_ERROR', msg: '参数无效', errors: [], data: null }
      })
      return
    }
    await route.fulfill({
      json: { code: 'OK', msg: '成功', errors: [], data: responses.get(endpoint) }
    })
  })
  await page.goto(server.resolvedUrls.local[0])
  await page.locator('#projects-list').waitFor()
  await page.locator('#skills-list, #skills [role=alert]').waitFor()
  return page
}

const groups = [
  ['education', [5, 10, 12]],
  ['work', [5, 10, 11]],
  ['projects', [3, 6, 8]],
  ['skills', [5, 10, 12]]
]

test('展开更多和收起按钮默认使用透明背景和边框', async (t) => {
  const page = await openResume(t)
  const projects = page.locator('#projects')
  const more = projects.getByRole('button', { name: /^展开更多/ })
  const collapse = projects.getByRole('button', { name: /^收起/ })
  await more.press('Enter')
  for (const button of [more, collapse]) {
    const colors = await button.evaluate((element) => {
      const { backgroundColor, borderColor } = getComputedStyle(element)
      return { backgroundColor, borderColor }
    })
    assert.deepEqual(colors, {
      backgroundColor: 'rgba(0, 0, 0, 0)',
      borderColor: 'rgba(0, 0, 0, 0)'
    })
  }
})

test('四个区块按各自数量分批展开并能单独收起', async (t) => {
  const page = await openResume(t)
  const collapseAll = page.getByRole('button', { name: '全部收起' })
  assert.equal(await collapseAll.count(), 0)
  for (const [id, counts] of groups) {
    const items = page.locator(`#${id}-list > li:visible`)
    const section = page.locator(`#${id}`)
    const more = section.getByRole('button', { name: /^展开更多/ })
    const collapse = section.getByRole('button', { name: /^收起/ })
    assert.equal(await items.count(), counts[0], id)
    assert.equal(await collapse.count(), 0, id)
    await more.press('Enter')
    assert.equal(await items.count(), counts[1], id)
    assert.equal(
      await items.nth(counts[0]).evaluate((item) => item === document.activeElement),
      true,
      id
    )
    assert.equal(await collapseAll.count(), 1)
    await collapse.click()
    assert.equal(await items.count(), counts[0], id)
    assert.equal(await more.evaluate((button) => button === document.activeElement), true, id)
    await more.click()
    await more.click()
    assert.equal(await items.count(), counts[2], id)
    assert.equal(await more.count(), 0, id)
    assert.equal(
      await items.last().locator('h3').textContent(),
      `${id === 'skills' ? '技能' : '经历'} ${counts.at(-1)}`
    )
    await collapse.click()
    assert.equal(await items.count(), counts[0], id)
    assert.equal(await collapseAll.count(), 0)
  }
})

test('全部收起适用于单个或多个区块，打印始终展示全部条目', async (t) => {
  const page = await openResume(t)
  const collapseAll = page.getByRole('button', { name: '全部收起' })
  await page
    .locator('#education')
    .getByRole('button', { name: /^展开更多/ })
    .click()
  await collapseAll.click()
  assert.equal(await page.locator('#education-list > li:visible').count(), 5)
  assert.equal(await collapseAll.count(), 0)

  for (const [id, counts] of groups) {
    await page
      .locator(`#${id}`)
      .getByRole('button', { name: /^展开更多/ })
      .click()
    assert.equal(await page.locator(`#${id}-list > li:visible`).count(), counts[1], id)
  }
  await page.getByRole('button', { name: '切换深色主题' }).click()
  await page.emulateMedia({ media: 'print' })
  assert.equal(await page.locator('.resume-bar:visible, .batch-controls:visible').count(), 0)
  for (const [id, counts] of groups) {
    assert.equal(await page.locator(`#${id}-list > li:visible`).count(), counts.at(-1), id)
  }
  assert.equal(
    await page.locator('html').evaluate((root) => getComputedStyle(root).colorScheme),
    'light'
  )
  assert.equal(
    await page.locator('body').evaluate((body) => getComputedStyle(body).backgroundColor),
    'rgb(255, 255, 255)'
  )
  assert.equal(
    await page
      .locator('#projects .experience-card')
      .first()
      .evaluate((card) => getComputedStyle(card).breakInside),
    'avoid'
  )
  assert.equal(
    await page
      .locator('#projects-title')
      .evaluate((heading) => getComputedStyle(heading).breakAfter),
    'avoid'
  )
  const printedContent = await page.locator('#projects .experience-content').evaluate((element) => {
    const { overflow, maxHeight, paddingRight } = getComputedStyle(element)
    return {
      overflow,
      maxHeight,
      paddingRight,
      cardMaxHeight: getComputedStyle(element.closest('.experience-card')).maxHeight,
      fullyExpanded: element.clientHeight > 520 && element.clientHeight === element.scrollHeight
    }
  })
  assert.deepEqual(printedContent, {
    overflow: 'visible',
    maxHeight: 'none',
    paddingRight: '0px',
    cardMaxHeight: 'none',
    fullyExpanded: true
  })
  await page.emulateMedia({ media: 'screen' })
  await collapseAll.click()
  assert.equal(await collapseAll.count(), 0)
  for (const [id, counts] of groups) {
    assert.equal(await page.locator(`#${id}-list > li:visible`).count(), counts[0], id)
  }
})

test('正好等于或低于上限的区块不显示展开按钮', async (t) => {
  const page = await openResume(t, { totals: [5, 4, 3, 1] })
  assert.equal(await page.locator('.batch-controls, .collapse-all').count(), 0)
})

test('头部展示联系方式与社交胶囊，保留后台 GitHub 和博客链接，不显示冗余简介', async (t) => {
  const profile = {
    nickname: '测试站长',
    tagline: '前端开发',
    description: '你好',
    avatar: null,
    location: '长沙',
    publicEmail: 'hello@example.test',
    githubUrl: 'https://github.com/example',
    website: 'https://example.test'
  }
  const socials = [
    ['GitHub', 'https://github.com/example/'],
    ['博客', 'https://example.test/'],
    ['重复邮箱', 'mailto:hello@example.test'],
    ['简历', 'https://cv.example.test/'],
    ['项目主页', 'https://example.test/project']
  ].map(([name, url], index) => ({
    name,
    url,
    icon: null,
    socialId: String(index + 1),
    sortOrder: index
  }))
  const page = await openResume(t, { width: 1440, height: 900, profile, socials })
  assert.equal(await page.getByText('你好', { exact: true }).count(), 0)
  const contacts = page.getByRole('list', { name: '公开联系方式' })
  await contacts.getByRole('link', { name: 'hello@example.test' }).waitFor()
  assert.deepEqual(await contacts.locator('li').allTextContents(), [
    'QQ 2386782347',
    'hello@example.test',
    'example',
    'example.test'
  ])
  const socialList = page.getByRole('list', { name: '社交链接' })
  await socialList.getByRole('link', { name: '项目主页' }).waitFor()
  assert.deepEqual(await socialList.getByRole('link').allTextContents(), [
    'GitHub',
    '博客',
    '项目主页'
  ])
  assert.equal(await page.getByText('CURRICULUM VITAE').count(), 0)

  const firstItems = page.locator('#education .timeline-item').filter({ visible: true })
  await firstItems.nth(1).and(page.locator('.is-visible')).waitFor()
  const dates = await firstItems.evaluateAll(async (elements) => {
    const items = elements.slice(0, 2)
    await Promise.all(
      items.flatMap((item) => item.getAnimations().map((animation) => animation.finished))
    )
    return items.map((item) => {
      const element = item.querySelector('.date-range')
      const { left, width } = element.getBoundingClientRect()
      const { bottom } = item.getBoundingClientRect()
      return { left, bottom, width, numerals: getComputedStyle(element).fontVariantNumeric }
    })
  })
  assert.ok(dates[0].bottom < 900)
  assert.equal(dates[0].numerals, 'tabular-nums')
  assert.equal(dates[0].width, dates[1].width)
  assert.equal(dates[0].left, dates[1].left)
})

async function assertBarLayout(page, { stacked, sticky }) {
  const layout = await page.locator('.resume-bar').evaluate((bar) => {
    const nav = bar.querySelector('.section-nav')
    const toolbar = bar.querySelector('.toolbar')
    const rect = (element) => element.getBoundingClientRect().toJSON()
    return {
      width: innerWidth,
      scrollWidth: document.documentElement.scrollWidth,
      bar: rect(bar),
      nav: rect(nav),
      toolbar: rect(toolbar),
      controls: Array.from(bar.querySelectorAll('a, button'), rect),
      heroBorder: getComputedStyle(document.querySelector('.hero')).borderBottomWidth,
      navBorder: getComputedStyle(nav).borderBottomWidth
    }
  })
  const { bar, nav, toolbar, controls } = layout
  assert.equal(layout.scrollWidth, layout.width)
  assert.equal(layout.heroBorder, '0px')
  assert.equal(layout.navBorder, '0px')
  assert.ok(bar.left >= 0 && bar.right <= layout.width)
  assert.equal(Math.abs(bar.top - 8) < 1, sticky)
  if (stacked) {
    assert.ok(nav.bottom < toolbar.top)
  } else {
    assert.ok(nav.right < toolbar.left)
    assert.equal(nav.top, toolbar.top)
  }
  for (const [index, control] of controls.entries()) {
    assert.ok(control.left >= bar.left && control.right <= bar.right)
    assert.ok(control.top >= bar.top && control.bottom <= bar.bottom)
    for (const other of controls.slice(index + 1)) {
      assert.ok(
        control.right <= other.left ||
          other.right <= control.left ||
          control.bottom <= other.top ||
          other.bottom <= control.top
      )
    }
  }
}

for (const width of [1280, 375, 320]) {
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
    const height = await markdown.evaluate((element) => {
      const card = element.closest('.experience-card')
      const shortCard = card.closest('li').nextElementSibling.querySelector('.experience-card')
      element.scrollTop = element.scrollHeight
      const scrollTop = element.scrollTop
      element.scrollTop = 0
      return {
        limit: Math.min(innerHeight * 0.65, 520),
        card: card.offsetHeight,
        shortCard: shortCard.offsetHeight,
        scrollTop,
        clientHeight: element.clientHeight,
        scrollHeight: element.scrollHeight,
        overflowY: getComputedStyle(element).overflowY
      }
    })
    assert.ok(Math.abs(height.card - height.limit) < 1)
    assert.ok(height.shortCard < height.limit)
    assert.equal(height.overflowY, 'auto')
    assert.ok(height.scrollHeight > height.clientHeight)
    assert.ok(height.scrollTop > 0)
    assert.ok(
      await markdown.locator('pre').evaluate((element) => element.scrollWidth > element.clientWidth)
    )
    assert.ok(
      await markdown
        .locator('td')
        .evaluate((element) => getComputedStyle(element).borderTopWidth === '1px')
    )
    const bar = page.locator('.resume-bar')
    await bar.evaluate((element) =>
      Promise.all(element.getAnimations().map((animation) => animation.finished))
    )
    await assertBarLayout(page, { stacked: width < 640, sticky: false })

    const themeButton = page.getByRole('button', { name: '切换深色主题' })
    await themeButton.click()
    assert.equal(
      await markdown.evaluate((element) => getComputedStyle(element).colorScheme),
      'dark'
    )

    await page
      .locator('#projects')
      .getByRole('button', { name: /^展开更多/ })
      .click()
    await page.evaluate(() =>
      window.scrollTo({ top: document.body.scrollHeight, behavior: 'instant' })
    )
    const nav = page.getByRole('navigation', { name: '简历章节' })
    await page.waitForFunction(
      () => Math.abs(document.querySelector('.resume-bar').getBoundingClientRect().top - 8) < 1
    )
    await page.getByRole('button', { name: '全部收起' }).click({ trial: true })
    await assertBarLayout(page, { stacked: width < 640, sticky: true })
    assert.equal(await nav.getByRole('link').count(), 4)
    await page.getByRole('button', { name: '打印 / 导出 PDF' }).click({ trial: true })
    for (const [id] of groups) {
      await nav.locator(`a[href="#${id}"]`).click()
      await page.waitForFunction((id) => {
        const barBottom = document.querySelector('.resume-bar').getBoundingClientRect().bottom
        const sectionTop = document.getElementById(id).getBoundingClientRect().top
        const headingTop = document.getElementById(`${id}-title`).getBoundingClientRect().top
        const atPageEnd =
          Math.abs(scrollY + innerHeight - document.documentElement.scrollHeight) < 2
        return (
          location.hash === `#${id}` &&
          headingTop >= barBottom &&
          headingTop < innerHeight &&
          (Math.abs(sectionTop - barBottom - 16) < 2 || (atPageEnd && sectionTop > barBottom + 16))
        )
      }, id)
    }
  })
}

async function assertTheme(page, theme) {
  await page.waitForFunction((theme) => document.documentElement.dataset.theme === theme, theme)
  await page
    .getByRole('button', { name: theme === 'dark' ? '切换浅色主题' : '切换深色主题' })
    .waitFor()
}

async function assertThemeOnReload(page, theme, background) {
  const mainScript = '**/src/main.js'
  const { promise: appMayLoad, resolve: allowApp } = Promise.withResolvers()
  await page.route(
    mainScript,
    async (route) => {
      await appMayLoad
      await route.continue()
    },
    { times: 1 }
  )
  try {
    await page.reload({ waitUntil: 'commit' })
    const loader = page.locator('.boot-loader')
    await loader.waitFor()
    assert.equal(await page.locator('#app').textContent(), '')
    assert.equal(await page.locator('html').getAttribute('data-theme'), theme)
    assert.equal(
      await loader.evaluate((element) => getComputedStyle(element).backgroundColor),
      background
    )
  } finally {
    allowApp()
  }
  await assertTheme(page, theme)
  await page.waitForFunction(
    (background) => getComputedStyle(document.body).backgroundColor === background,
    background
  )
}

test('主题初始跟随系统，手动选择在刷新前后覆盖系统主题和首屏加载背景', async (t) => {
  const page = await openResume(t, { colorScheme: 'dark' })
  await assertTheme(page, 'dark')
  await page.emulateMedia({ colorScheme: 'light' })
  await assertTheme(page, 'light')
  await page.getByRole('button', { name: '切换深色主题' }).click()
  await assertThemeOnReload(page, 'dark', 'rgb(24, 24, 24)')

  await page.getByRole('button', { name: '切换浅色主题' }).click()
  await page.emulateMedia({ colorScheme: 'dark' })
  await assertThemeOnReload(page, 'light', 'rgb(245, 247, 250)')
  await page.emulateMedia({ colorScheme: 'light' })
  await page.evaluate(() => {
    matchMedia('(prefers-color-scheme: dark)').addEventListener(
      'change',
      () => {
        document.documentElement.dataset.testSystemChanged = 'true'
      },
      { once: true }
    )
  })
  await page.emulateMedia({ colorScheme: 'dark' })
  await page.waitForFunction(() => document.documentElement.dataset.testSystemChanged === 'true')
  await assertTheme(page, 'light')
})

test('禁用存储时按系统绘制首屏，仍可在当前页面切换主题', async (t) => {
  const page = await openResume(t, { colorScheme: 'dark', blockStorage: true })
  await assertThemeOnReload(page, 'dark', 'rgb(24, 24, 24)')
  await page.getByRole('button', { name: '切换浅色主题' }).click()
  await assertTheme(page, 'light')
})

test('无效主题值跟随系统，手动切换后只保存纯字符串', async (t) => {
  const page = await openResume(t, { colorScheme: 'dark' })
  await page.evaluate(() => localStorage.setItem('dl-cv-theme', '{"preferredTheme":"light"}'))
  await page.reload()
  await assertTheme(page, 'dark')
  await page.emulateMedia({ colorScheme: 'light' })
  await assertTheme(page, 'light')
  await page.getByRole('button', { name: '切换深色主题' }).click()
  assert.equal(await page.evaluate(() => localStorage.getItem('dl-cv-theme')), 'dark')
})

test('技能加载失败原位重试，其他章节仍可读，成功后开放打印', async (t) => {
  const page = await openResume(t, { failSkills: true })
  const skills = page.locator('#skills')
  assert.match(await skills.getByRole('alert').textContent(), /请求失败（HTTP 400）/)
  assert.equal(await page.locator('#projects-list').isVisible(), true)
  const print = page.getByRole('button', { name: '打印 / 导出 PDF' })
  assert.equal(await print.isDisabled(), true)
  await skills.getByRole('button', { name: '重新加载专业技能' }).press('Enter')
  await skills.locator('#skills-list').waitFor()
  assert.equal(await skills.getByRole('alert').count(), 0)
  assert.equal(await print.isEnabled(), true)
})
