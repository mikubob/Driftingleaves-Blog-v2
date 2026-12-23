/**
 * 互动表单组合式模块 - 封装文章评论与留言板输入框的通用表单状态与编辑交互
 * 提供按 Unicode 码点统计的字数计算、正文长度校验、光标处插入表情以及表单重置功能。
 */
import { computed, nextTick, ref } from 'vue'

/**
 * 管理评论和留言表单的输入状态、字数统计与表情插入
 *
 * @param {import('vue').Ref} textarea 文本输入框 DOM 引用
 * @param {object} [options] 额外表单字段初始值（如留言板专属选项）
 * @returns {object} 表单状态、错误提示、当前字数及校验/编辑/重置方法
 */
export function useDiscussionForm(textarea, options = {}) {
  const form = ref({ content: '', ...options })
  const errors = ref({ content: '' })
  const contentLength = computed(() => [...form.value.content].length)

  /**
   * 校验正文去除首尾空白后的字符数是否在允许范围内（1 到 2000 字）
   *
   * @returns {boolean} 校验通过返回 true，否则写入错误提示并返回 false
   */
  function validateContent() {
    const length = [...form.value.content.trim()].length
    errors.value.content = length >= 1 && length <= 2000 ? '' : '正文需为 1 到 2000 个字符'
    return !errors.value.content
  }

  /**
   * 在当前输入框选区处插入表情字符，并在 DOM 更新后恢复聚焦与光标位置
   *
   * @param {string} char 待插入的表情字符
   * @returns {Promise<void>} 恢复光标选区后完成
   */
  async function insertEmoji(char) {
    // 1. 计算当前选区起止位置，未聚焦时默认追加到末尾
    const element = textarea.value
    const start = element?.selectionStart ?? form.value.content.length
    const end = element?.selectionEnd ?? start
    // 2. 替换选区内容为目标表情
    form.value.content = form.value.content.slice(0, start) + char + form.value.content.slice(end)
    // 3. 等待输入值同步到 DOM 后恢复焦点并将光标移至表情之后
    await nextTick()
    element?.focus()
    element?.setSelectionRange(start + char.length, start + char.length)
  }

  /**
   * 重置表单内容为初始值并清空校验错误提示
   *
   * @returns {void}
   */
  function resetForm() {
    form.value = { content: '', ...options }
    errors.value.content = ''
  }

  return { form, errors, contentLength, validateContent, insertEmoji, resetForm }
}
