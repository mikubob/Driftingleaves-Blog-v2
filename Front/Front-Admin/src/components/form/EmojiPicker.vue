<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import emojiList from '@/assets/emoji/emoji.json'

/** 表情选择面板，无输入参数，选中时触发 select(char)，卸载时移除外部点击监听。 */

const emit = defineEmits(['select'])
const show = ref(false)
const pickerRef = ref(null)
const triggerRef = ref(null)

/**
 * 切换表情面板的显示状态。
 * @returns {void}
 */
const toggle = () => {
  show.value = !show.value
}

/**
 * 将选中的表情字符交给编辑器。
 * @param {Object} emoji 表情条目
 * @returns {void}
 */
const pickEmoji = (emoji) => {
  emit('select', emoji.char)
}

/**
 * 关闭表情面板。
 * @returns {void}
 */
function closePicker() {
  show.value = false
  triggerRef.value?.focus()
}

/**
 * 点击面板及触发按钮以外的区域时收起面板。
 * @param {MouseEvent} e 点击事件
 * @returns {void}
 */
const onClickOutside = (e) => {
  if (
    pickerRef.value &&
    !pickerRef.value.contains(e.target) &&
    triggerRef.value &&
    !triggerRef.value.contains(e.target)
  ) {
    show.value = false
  }
}

onMounted(() => document.addEventListener('click', onClickOutside))
onBeforeUnmount(() => document.removeEventListener('click', onClickOutside))
</script>

<template>
  <div class="emoji-picker-wrap">
    <button
      type="button"
      ref="triggerRef"
      class="emoji-trigger"
      title="插入表情"
      :aria-expanded="show"
      @keydown.esc="show = false"
      @click="toggle"
    >
      <slot name="trigger">
        <span aria-hidden="true">😊</span>
      </slot>
    </button>
    <Transition name="emoji-fade">
      <div v-show="show" ref="pickerRef" class="emoji-panel" @keydown.esc="closePicker">
        <div class="emoji-grid">
          <button
            type="button"
            v-for="e in emojiList"
            :key="e.codes"
            class="emoji-item"
            @click="pickEmoji(e)"
          >
            {{ e.char }}
          </button>
        </div>
      </div>
    </Transition>
  </div>
</template>

<style scoped>
.emoji-picker-wrap {
  position: relative;
  display: inline-flex;
  align-items: center;
}
.emoji-trigger {
  border: 0;
  background: transparent;
  cursor: pointer;
  font-size: 20px;
  color: var(--admin-text-3);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  border-radius: 8px;
  transition:
    color 0.15s,
    background 0.15s;
}
.emoji-trigger:hover {
  color: var(--admin-text-1);
  background: var(--admin-bg);
}
.emoji-trigger :slotted(.iconfont) {
  font-size: 20px;
}
.emoji-panel {
  position: absolute;
  bottom: 40px;
  left: 0;
  width: 320px;
  max-height: 220px;
  overflow-y: auto;
  background: var(--admin-card);
  border: 1px solid var(--admin-border);
  border-radius: 8px;
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.1);
  padding: 8px;
  z-index: 50;
  overscroll-behavior: contain;
}
.emoji-grid {
  display: grid;
  grid-template-columns: repeat(8, 1fr);
  gap: 2px;
}
.emoji-item {
  border: 0;
  background: transparent;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  font-size: 22px;
  border-radius: 8px;
  cursor: pointer;
  transition: background 0.12s;
  user-select: none;
}
.emoji-item:hover {
  background: var(--admin-hover);
}

/* 过渡动画 */
.emoji-fade-enter-active,
.emoji-fade-leave-active {
  transition:
    opacity 0.15s,
    transform 0.15s;
}
.emoji-fade-enter-from,
.emoji-fade-leave-to {
  opacity: 0;
  transform: translateY(6px);
}

/* 手机端适配 */
@media (max-width: 600px) {
  .emoji-panel {
    width: 280px;
    max-height: 200px;
    left: 50%;
    transform: translateX(-50%);
  }
  .emoji-grid {
    grid-template-columns: repeat(7, 1fr);
  }
  .emoji-item {
    border: 0;
    background: transparent;
    width: 34px;
    height: 34px;
    font-size: 20px;
  }
}
</style>
