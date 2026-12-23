<script setup>
/**
 * 经历时间线
 * 教育、工作和项目经历共用同一布局，正文使用服务端清理后的内容。
 */
import { reactive } from 'vue'
import BatchControls from './BatchControls.vue'
import CvIcon from './CvIcon.vue'
import { vReveal } from '../directives/reveal.js'

/** 同一时间线用于教育、工作和项目；正文仅接收后端清理后的 htmlContent。 */
defineProps({
  id: { type: String, required: true },
  title: { type: String, required: true },
  icon: { type: String, required: true },
  items: { type: Array, required: true },
  batchSize: { type: Number, required: true }
})
const failedLogos = reactive(new Set())
const visibleCount = defineModel('visibleCount', { type: Number, required: true })

/**
 * 将有效经历日期显示为年月。
 * @param {string} date 接口日期
 * @returns {string} 时间线日期文案
 */
function formatDate(date) {
  return date.slice(0, 7).replace('-', '.')
}
</script>

<template>
  <section :id="id" class="resume-section" :aria-labelledby="`${id}-title`">
    <h2 :id="`${id}-title`" v-reveal class="section-title"><CvIcon :name="icon" />{{ title }}</h2>
    <ol :id="`${id}-list`" class="timeline">
      <li
        v-for="(item, index) in items"
        :key="item.experienceId"
        v-reveal
        class="timeline-item"
        :class="{ 'batch-hidden': index >= visibleCount }"
        :style="{ '--reveal-index': index % batchSize }"
        :tabindex="index >= batchSize ? -1 : undefined"
      >
        <article class="experience-card">
          <div class="experience-heading">
            <img
              v-if="item.logoUrl && !failedLogos.has(item.logoUrl)"
              :src="item.logoUrl"
              alt=""
              class="experience-logo"
              loading="lazy"
              referrerpolicy="strict-origin-when-cross-origin"
              @error="failedLogos.add(item.logoUrl)"
            />
            <div class="experience-info">
              <h3>{{ item.title }}</h3>
              <p v-if="item.subtitle" class="subtitle">{{ item.subtitle }}</p>
            </div>
            <p class="date-range">
              <time :datetime="item.startDate">{{ formatDate(item.startDate) }}</time>
              <span aria-hidden="true">—</span><span class="sr-only"> 至 </span>
              <time v-if="item.endDate" :datetime="item.endDate">{{
                formatDate(item.endDate)
              }}</time>
              <span v-else>至今</span>
            </p>
          </div>
          <!-- htmlContent 的安全清理由后端完成，普通文本不走 HTML 渲染。 -->
          <div
            v-if="item.htmlContent"
            class="experience-content markdown-body"
            v-html="item.htmlContent"
          ></div>
        </article>
      </li>
    </ol>
    <BatchControls
      v-model="visibleCount"
      :list-id="`${id}-list`"
      :title="title"
      :total="items.length"
      :batch-size="batchSize"
    />
  </section>
</template>
