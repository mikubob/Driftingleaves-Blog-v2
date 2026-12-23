<script setup>
/**
 * 验证码输入组件 - 按表单需求加载图形验证码或算术题验证码并管理刷新与就绪状态
 * 向父表单暴露 refresh、getValue 与 ready 能力，避免父组件直接接触验证码获取细节。
 */
import { computed, onBeforeUnmount, onMounted, ref, useId } from 'vue'
import { getCaptcha } from '@/api/auth.js'

// 组件入参：控制禁用态以及是否启用算术题验证码模式
const props = defineProps({
  disabled: Boolean,
  arithmetic: Boolean,
})

// 表单控件唯一标识与验证码拉取状态
const inputId = useId()
const challenge = ref(null)
const code = ref('')
const loading = ref(false)
const error = ref('')

// 按验证码类型推导输入正则与可提交就绪状态
const answerPattern = computed(() => props.arithmetic ? '[0-9]{1,2}' : '[0-9]{6}')
const ready = computed(() => !!challenge.value && new RegExp(`^${answerPattern.value}$`).test(code.value) && !loading.value)
let controller

/**
 * 刷新验证码题目并清空历史输入
 * 发起新请求前立即作废旧题目与旧答案，确保提交的始终是最新验证码对应的结果。
 *
 * @returns {Promise<void>}
 */
async function refresh() {
  if (loading.value) {
    return
  }
  // 1. 清空旧题目、旧输入与错误提示并进入加载态
  challenge.value = null
  code.value = ''
  error.value = ''
  loading.value = true
  controller = new AbortController()
  try {
    // 2. 拉取最新验证码挑战数据
    const { data } = await getCaptcha(props.arithmetic, controller.signal)
    challenge.value = data
  } catch (failure) {
    if (failure.name !== 'AbortError') {
      error.value = failure.message
    }
  } finally {
    loading.value = false
  }
}

/**
 * 获取当前验证码标识与用户输入值，供父表单在提交时一并携带
 *
 * @returns {{ captchaId: string | undefined, code: string }} 验证码标识与原始答案
 */
function getValue() {
  return { captchaId: challenge.value?.captchaId, code: code.value }
}

/**
 * 暴露给父表单的验证码操作与状态接口
 * 包含手动刷新、读取凭据及输入格式就绪标识。
 */
defineExpose({ refresh, getValue, ready })

// 挂载时自动获取首个验证码，卸载时中止未完成请求
onMounted(refresh)
onBeforeUnmount(() => controller?.abort())
</script>

<template>
  <div class="captcha-field" :aria-busy="loading">
    <label :for="inputId">{{ arithmetic ? '数字题目验证' : '图形验证码' }}</label>
    <div class="captcha-controls">
      <input
        :id="inputId"
        v-model="code"
        :aria-label="arithmetic ? '算术题答案' : '六位数字验证码'"
        inputmode="numeric"
        autocomplete="off"
        :pattern="answerPattern"
        :maxlength="arithmetic ? 2 : 6"
        required
        :placeholder="arithmetic ? '输入计算结果' : '六位数字'"
        :disabled="disabled || loading || !challenge"
      />
      <button
        type="button"
        :disabled="disabled || loading"
        aria-label="刷新验证码"
        title="两分钟内有效，点击刷新验证码"
        @click="refresh"
      >
        <span v-if="challenge && arithmetic" class="captcha-question">{{ challenge.question }}</span>
        <img v-else-if="challenge" :src="challenge.imageBase64" alt="六位数字图形验证码，点击刷新" width="200" height="80" />
        <span v-else>{{ loading ? '加载中…' : '重新获取' }}</span>
      </button>
    </div>
    <p v-if="error" class="captcha-error" role="alert">{{ error }}</p>
  </div>
</template>

<style scoped>
.captcha-field {
  display: grid;
  gap: 6px;
  margin: 12px 0;
  min-width: 0;
  font-size: 14px;
}
.captcha-controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}
html.dark .captcha-controls {
  --el-border-color: var(--blog-control-border);
}
.captcha-controls input {
  box-sizing: border-box;
  flex: 1;
  min-width: 100px;
  width: 120px;
  padding: 10px 12px;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  color: var(--el-text-color-primary);
  background: var(--el-bg-color);
  font: inherit;
}
.captcha-controls input:focus,
.captcha-controls button:focus-visible {
  border-color: currentColor;
  outline: none;
}
.captcha-controls button {
  padding: 0;
  min-width: 125px;
  min-height: 50px;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  color: var(--el-text-color-primary);
  background: var(--el-bg-color);
  cursor: pointer;
  overflow: hidden;
}
.captcha-question {
  padding: 10px;
  font-size: 18px;
}
.captcha-controls img {
  display: block;
  width: 125px;
  height: 50px;
}
.captcha-error {
  margin: 0;
  color: var(--blog-error-text);
}
</style>
