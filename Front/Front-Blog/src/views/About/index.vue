<script setup>
import { safeLink } from '@/utils/links.mjs'
import { inject, onMounted, computed, reactive } from 'vue'
import { useBlogStore } from '@/stores'
import SidebarCard from '@/components/layout/SidebarCard.vue'

const blogStore = useBlogStore()
const { articleTitle, articleMeta } = inject('setHero')

const info = computed(() => blogStore.personalInfo)
const failedSocialIcons = reactive(new Set())
const isMailto = (url) => /^mailto:/i.test(url || '')
const isImageIcon = (icon) => /^https?:\/\//i.test(icon || '')

/** 社交链接图标白名单路径，与主页端保持一致。 */
const socialIconPaths = {
  link: 'm10 13 4-4M8 16l-2 2a4 4 0 0 1-6-6l5-5a4 4 0 0 1 6 0m2 1 2-2a4 4 0 0 1 6 6l-5 5a4 4 0 0 1-6 0',
  github: 'M9 19c-5 2-5-2-7-2m14 5v-4c0-1-.3-2-1-2 4-.5 6-2 6-6 0-1.5-.5-2.5-1-3 .2-1 .2-2-0.3-3-2-.1-3 1-3 1-3-.8-5-.8-8 0 0 0-1-1.1-3-1-.5 1-.5 2-.3 3-.5.5-1 1.5-1 3 0 4 2 5.5 6 6-.7 0-1 1-1 2v4',
  mail: 'M3 5h18v14H3V5Zm0 1 9 7 9-7',
  globe: 'M2 12h20M12 2c5 5 5 15 0 20-5-5-5-15 0-20Zm10 10a10 10 0 1 1-20 0 10 10 0 0 1 20 0Z',
  document: 'M5 2h9l5 5v15H5V2Zm9 0v6h5M8 12h8m-8 4h8',
  blog: 'M4 3h16v18H4V3Zm4 5h8m-8 4h8m-8 4h5',
  code: 'm8 5-6 7 6 7m8-14 6 7-6 7m-3-16-2 18',
  bilibili: 'm8 2 4 4 4-4M3 6h18v15H3V6Zm4 5v3m10-3v3m-8 3h6',
}
const socialIconAliases = {
  youxiang: 'mail',
  email: 'mail',
  jianli: 'document',
  cv: 'document',
  boke: 'blog',
  'bilibili-line': 'bilibili',
  csdn1: 'code',
}

function resolveSocialIconPath(name) {
  const key = Object.hasOwn(socialIconAliases, name) ? socialIconAliases[name] : name
  return Object.hasOwn(socialIconPaths, key) ? socialIconPaths[key] : socialIconPaths.link
}

/**
 * 加载站长的社交链接。
 * @returns {void}
 */
function loadSocialLinks() {
  void blogStore.ensureSocialLinks().catch(() => {})
}

onMounted(() => {
  articleTitle.value = '关于'
  articleMeta.value = '关于我和这个博客'
  loadSocialLinks()
})
</script>

<template>
  <div class="about-page">
    <div class="about-layout">
      <div class="about-inner">
        <div class="about-card">
          <!-- 关于我 -->
          <section class="about-section">
            <h3 class="section-title">
              <svg
                viewBox="0 0 24 24"
                width="17"
                height="17"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <path d="M20 21v-2a4 4 0 00-4-4H8a4 4 0 00-4 4v2" />
                <circle cx="12" cy="7" r="4" />
              </svg>
              关于我
            </h3>
            <div class="section-body">
              <p>
                我是 <strong>{{ info.nickname || blogStore.site.title }}</strong>，25 级湖南文理学院计算机科学与技术专业的一名学生。
              </p>
              <p>
                热爱编程与折腾技术，喜欢把脑海里的想法一步步做成看得见、用得上的作品；在写代码与修 Bug 之外，也习惯用文字记录学习笔记、日常思绪和偶尔闪现的小灵感。
              </p>
              <p>这里存放着我的思考、热爱与偶尔的迷茫，愿与你一同探索世界的温柔与深邃。</p>
            </div>
          </section>
          <!-- 关于博客 -->
          <section class="about-section">
            <h3 class="section-title">
              <svg
                viewBox="0 0 24 24"
                width="17"
                height="17"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <path d="M2 3h6a4 4 0 014 4v14a3 3 0 00-3-3H2z" />
                <path d="M22 3h-6a4 4 0 00-4 4v14a3 3 0 013-3h7z" />
              </svg>
              关于博客
            </h3>
            <div class="section-body">
              <p>于我而言，这个博客更像是一方独属于自己的精神自留地。</p>
              <p>它诞生于一个朴素的心愿：想拥有一片专属的天地，来安放那些零散的思绪与成长的足迹，于是便有了这个小小的平台。</p>
              <p>过去也曾动过写日记的念头，却未曾真正付诸行动；后来虽写过一些零散的文字，但始终缺少一个真正属于自己的容器，来承载这些或深或浅的记录。于是，我亲手搭建了这个博客。</p>
              <p>我始终相信，当未来的某一天，我再次翻阅这些文字时，无论是为某个曾让我辗转反侧的技术难题，还是为生活中某件微不足道的小事所引发的感慨，这些记录都会让彼时的我与此刻的我悄然重逢，而后会心一笑。</p>
              <p>感谢你的到访。这里并无特别之处，不过是一个学生记录成长、思考与生活的小小角落。欢迎常来坐坐，愿这些文字能为你带来片刻的共鸣与温暖。</p>
            </div>
          </section>
          <!-- 社交链接 -->
          <section class="about-section">
            <h3 class="section-title">
              <svg
                viewBox="0 0 24 24"
                width="17"
                height="17"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <path d="M10 13a5 5 0 007.54.54l3-3a5 5 0 00-7.07-7.07l-1.72 1.71" />
                <path d="M14 11a5 5 0 00-7.54-.54l-3 3a5 5 0 007.07 7.07l1.71-1.71" />
              </svg>
              社交链接
            </h3>
            <p v-if="blogStore.optionalState.social.loading" class="contact-status" role="status">
              正在加载社交链接…
            </p>
            <p v-else-if="blogStore.optionalState.social.error" class="contact-status" role="alert">
              社交链接加载失败：{{ blogStore.optionalState.social.error }}
              <button type="button" class="contact-retry" @click="loadSocialLinks">重试</button>
            </p>
            <nav v-else-if="blogStore.socialLinks.length" class="social-links-grid" aria-label="社交链接">
              <a
                v-for="link in blogStore.socialLinks"
                :key="link.socialId"
                :href="link.url"
                :target="isMailto(link.url) ? undefined : '_blank'"
                :rel="isMailto(link.url) ? undefined : 'noopener noreferrer'"
                class="social-link-card"
              >
                <img
                  v-if="isImageIcon(link.icon) && !failedSocialIcons.has(link.icon)"
                  :src="link.icon"
                  alt=""
                  class="social-link-icon"
                  loading="lazy"
                  referrerpolicy="strict-origin-when-cross-origin"
                  @error="failedSocialIcons.add(link.icon)"
                />
                <svg
                  v-else
                  viewBox="0 0 24 24"
                  width="18"
                  height="18"
                  fill="none"
                  stroke="currentColor"
                  stroke-width="1.6"
                  stroke-linecap="round"
                  stroke-linejoin="round"
                  class="social-link-icon"
                  aria-hidden="true"
                >
                  <path :d="resolveSocialIconPath(link.icon)" />
                </svg>
                <span>{{ link.name }}</span>
              </a>
            </nav>
            <p v-else class="contact-status" role="status">暂无公开社交链接。</p>
          </section>
          <!-- 联系我 -->
          <section class="about-section">
            <h3 class="section-title">
              <svg
                viewBox="0 0 24 24"
                width="17"
                height="17"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <path d="M4 4h16c1.1 0 2 .9 2 2v12c0 1.1-.9 2-2 2H4c-1.1 0-2-.9-2-2V6c0-1.1.9-2 2-2z" />
                <polyline points="22,6 12,13 2,6" />
              </svg>
              联系我
            </h3>
            <div class="contact-list">
              <div class="contact-item">
                <span class="contact-label">QQ</span>
                <span class="contact-value">2386782347</span>
              </div>
              <div v-if="info.email" class="contact-item">
                <span class="contact-label">邮箱</span>
                <a :href="`mailto:${info.email}`" class="contact-link">
                  {{
                  info.email
                }}
                </a>
              </div>
              <div class="contact-item">
                <span class="contact-label">留言板</span>
                <router-link to="/message" class="contact-link">去留言板看看 →</router-link>
              </div>
            </div>
          </section>
          <!-- 关于这个网站 -->
          <section class="about-section">
            <h3 class="section-title">
              <svg
                viewBox="0 0 24 24"
                width="17"
                height="17"
                fill="none"
                stroke="currentColor"
                stroke-width="2"
                stroke-linecap="round"
                stroke-linejoin="round"
              >
                <rect x="2" y="3" width="20" height="14" rx="2" ry="2" />
                <line x1="8" y1="21" x2="16" y2="21" />
                <line x1="12" y1="17" x2="12" y2="21" />
              </svg>
              关于这个网站
            </h3>
            <div class="section-body">
              <p>
                本网站由
                <strong>主页 Home</strong>
                、
                <strong>博客 Blog</strong>
                、
                <strong>简历 CV</strong>
                、
                <strong>管理 Admin</strong>
                四个 Web 端与独立的
                <strong>Android 移动管理端</strong>
                组成，延续黑白简约风格，支持在桌面与移动端随时记录内容与管理站点。
              </p>
              <div class="tech-stack">
                <h4 class="tech-label">前端 Vue 3.5.22</h4>
                <h4 class="tech-label">后端 Spring Boot 4.1.2（Java 21）</h4>
                <h4 class="tech-label">移动端 Expo 58.1.3 / React Native 0.88.2</h4>
              </div>
              <p v-if="info.github" class="github-hint">
                如果你喜欢这样的风格或对部分功能感兴趣，欢迎去
                <a :href="safeLink(info.github)" target="_blank" rel="noopener noreferrer" class="inline-link">
                  <svg
                    viewBox="0 0 24 24"
                    width="14"
                    height="14"
                    fill="currentColor"
                    style="vertical-align: -2px; margin-right: 2px"
                  >
                    <path
                      d="M12 .3a12 12 0 00-3.8 23.38c.6.12.83-.26.83-.57L9 21.07c-3.34.72-4.04-1.61-4.04-1.61-.55-1.39-1.34-1.76-1.34-1.76-1.08-.74.08-.73.08-.73 1.2.08 1.84 1.24 1.84 1.24 1.07 1.83 2.81 1.3 3.5 1 .1-.78.42-1.3.76-1.6-2.67-.3-5.47-1.33-5.47-5.93 0-1.31.47-2.38 1.24-3.22-.13-.3-.54-1.52.12-3.18 0 0 1-.33 3.3 1.23a11.5 11.5 0 016.02 0c2.28-1.56 3.29-1.23 3.29-1.23.66 1.66.25 2.88.12 3.18a4.65 4.65 0 011.23 3.22c0 4.61-2.81 5.63-5.48 5.93.43.37.81 1.1.81 2.22l-.01 3.29c0 .31.22.69.83.57A12 12 0 0012 .3"
                    />
                  </svg>
                  GitHub
                </a>
                拿代码。
              </p>
            </div>
          </section>
          <!-- 版权 -->
          <section class="about-section about-section--last">
            <h4 class="copyright-title">版权声明</h4>
            <p class="copyright-text">
              本博客所有原创文章采用
              <strong>CC BY-NC-SA 4.0</strong>
              协议进行许可。转载请注明出处，禁止商业使用，演绎作品需以相同方式共享。
            </p>
          </section>
        </div>
      </div>
      <SidebarCard />
    </div>
  </div>
</template>

<style scoped>
.about-page {
  width: 100%;
}
.about-layout {
  display: flex;
  gap: 24px;
  align-items: flex-start;
}
.about-inner {
  flex: 1;
  min-width: 0;
}

.about-card {
  background: var(--blog-card);
  border-radius: 10px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.04);
  border: 1px solid var(--blog-border-light);
  overflow: hidden;
}

.about-section {
  padding: 24px 28px;
  border-bottom: 1px solid var(--blog-border-light);
}
.about-section--last {
  border-bottom: none;
  background: var(--blog-hover);
}

/* 标题 */
.section-title {
  font-size: 15px;
  font-weight: 700;
  margin: 0 0 14px;
  color: var(--blog-text);
  display: flex;
  align-items: center;
  gap: 7px;
}

/* 正文 */
.section-body {
  font-size: 14px;
  color: var(--blog-text2);
  line-height: 1.85;
}
.section-body p {
  margin: 0 0 10px;
}
.section-body p:last-child {
  margin-bottom: 0;
}
.section-body strong {
  color: var(--blog-text);
  font-weight: 600;
}

/* 社交链接 */
.social-links-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(120px, 1fr));
  gap: 12px;
}
.social-link-card {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 10px 12px;
  border: 1px solid var(--blog-border);
  border-radius: 12px;
  color: var(--blog-text);
  background: transparent;
  font-size: 14px;
  font-weight: 500;
  text-decoration: none;
  transition:
    background-color 0.2s ease,
    border-color 0.2s ease,
    transform 0.2s ease;
}
.social-link-card:hover {
  background: var(--blog-hover);
  border-color: currentColor;
  transform: translateY(-2px);
}
.social-link-icon {
  width: 18px;
  height: 18px;
  flex-shrink: 0;
  object-fit: contain;
}

/* 联系 */
.contact-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.contact-item {
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 14px;
}
.contact-label {
  flex-shrink: 0;
  width: 48px;
  font-size: 12px;
  color: var(--blog-text3);
  font-weight: 500;
}
.contact-value {
  color: var(--blog-text);
  font-family: var(--blog-serif);
}
.contact-link {
  color: var(--blog-text);
  text-decoration: none;
  font-weight: 500;
  border-bottom: 1px dashed var(--blog-border);
  transition:
    border-color 0.2s,
    color 0.2s;
}
.contact-link:hover {
  border-bottom-style: solid;
}
.contact-status {
  margin: 0;
  font-size: 13px;
  color: var(--blog-text3);
}
.contact-retry {
  margin-left: 8px;
  padding: 2px 10px;
  border: 1px solid var(--blog-border);
  border-radius: 4px;
  background: transparent;
  color: var(--blog-text);
  font-size: 12px;
  cursor: pointer;
}

/* 技术栈 */
.tech-stack {
  margin-top: 14px;
}
.tech-label {
  font-size: 13px;
  font-weight: 600;
  color: var(--blog-text3);
  margin: 0 0 8px;
  letter-spacing: 0.5px;
}

.github-hint {
  margin-top: 14px;
  margin-bottom: 0;
}
.inline-link {
  color: var(--blog-text);
  font-weight: 600;
  text-decoration: none;
  border-bottom: 1px solid var(--blog-border);
  transition: border-color 0.2s;
}
.inline-link:hover {
  border-bottom-color: var(--blog-text);
}

/* 版权 */
.copyright-title {
  font-size: 13px;
  font-weight: 600;
  margin: 0 0 6px;
  color: var(--blog-text3);
}
.copyright-text {
  font-size: 13px;
  color: var(--blog-text3);
  margin: 0;
  line-height: 1.7;
}
.copyright-text strong {
  color: var(--blog-text2);
  font-weight: 600;
}

@media (max-width: 1220px) {
  .about-layout {
    display: grid;
    grid-template-columns: minmax(0, 1fr) minmax(236px, 280px);
    align-items: start;
  }
}

@media (max-width: 960px) {
  .about-layout {
    flex-direction: column;
    display: flex;
  }
  .about-inner {
    width: 100%;
  }
}
@media (max-width: 600px) {
  .about-section {
    padding: 16px;
  }
}
</style>
