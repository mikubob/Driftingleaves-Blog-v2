<script setup>
/**
 * 图形验证码表单项组件 - 负责拉取、展示和刷新后台六位数字图形验证码
 * 挂载时自动获取验证码并对外暴露刷新、取值及就绪状态，卸载时中止未完成请求。
 */
import { computed, onBeforeUnmount, onMounted, ref, useId } from 'vue'

import { getCaptcha } from '@/api/auth.js'

// 组件入参：disabled 控制输入框与刷新按钮是否禁用
defineProps({ disabled: Boolean })

// 表单控件无障碍关联 ID 与验证码运行时状态
const inputId = useId()
const challenge = ref(null)
const code = ref('')
const loading = ref(false)
const error = ref('')

// 验证码就绪判定：已成功取图、输入为六位数字且未处于刷新加载中
const ready = computed(() => !!challenge.value && /^\d{6}$/.test(code.value) && !loading.value)
let controller

/**
 * 刷新图形验证码并重置当前输入
 * 发起刷新后立即丢弃上一张验证码及对应输入值，确保提交的答案与最新图片严格匹配。
 *
 * @returns {Promise<void>} 刷新请求执行结果
 */
async function refresh() {
  if (loading.value) {
    return
  }
  // 1. 立即丢弃旧验证码和输入值，进入加载状态
  challenge.value = null
  code.value = ''
  error.value = ''
  loading.value = true
  controller = new AbortController()
  try {
    // 2. 拉取新图形验证码；页面卸载导致的中止不作为异常展示
    const { data } = await getCaptcha(controller.signal)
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
 * 读取当前验证码标识与用户输入的六位数字
 * 供父表单在提交时收集参数，最终格式与有效性交由统一请求层和服务端校验。
 *
 * @returns {{ captchaId: (string | undefined), code: string }} 验证码标识与输入值对象
 */
function getValue() {
  return { captchaId: challenge.value?.captchaId, code: code.value }
}

// 对外暴露刷新方法、取值方法与就绪计算属性，由父表单控制提交时机
defineExpose({ refresh, getValue, ready })
onMounted(refresh)
onBeforeUnmount(() => controller?.abort())
</script>

<template>
  <div class="captcha-field" :aria-busy="loading">
    <label :for="inputId">图形验证码</label>
    <div class="captcha-controls">
      <input
        :id="inputId"
        v-model="code"
        aria-label="六位数字验证码"
        inputmode="numeric"
        autocomplete="off"
        pattern="[0-9]{6}"
        maxlength="6"
        required
        placeholder="六位数字"
        :disabled="disabled || loading || !challenge"
      />
      <button
        type="button"
        :disabled="disabled || loading"
        aria-label="刷新验证码"
        title="两分钟内有效，点击刷新验证码"
        @click="refresh"
      >
        <img v-if="challenge" :src="challenge.imageBase64" alt="六位数字图形验证码，点击刷新" width="200" height="80" />
        <span v-else>{{ loading ? '加载中…' : '重新获取' }}</span>
      </button>
    </div>
    <p v-if="error" class="captcha-error" role="alert">{{ error }}</p>
  </div>
</template>

<style scoped>
html.dark .captcha-field {
  --el-border-color: var(--admin-control-border);
}

.captcha-field {
  display: grid;
  gap: 8px;
  margin: 12px 0;
  min-width: 0;
  font-size: 14px;
}
.captcha-controls {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
}
.captcha-controls input {
  box-sizing: border-box;
  flex: 1;
  min-width: 100px;
  width: 120px;
  padding: 12px 12px;
  border: 1px solid var(--el-border-color, #c5c8ce);
  border-radius: 8px;
  color: var(--el-text-color-primary, #303133);
  background: var(--el-bg-color, #fff);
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
  border: 1px solid var(--el-border-color, #c5c8ce);
  border-radius: 8px;
  color: var(--el-text-color-primary, #303133);
  background: var(--el-bg-color, #fff);
  cursor: pointer;
  overflow: hidden;
}
.captcha-controls img {
  display: block;
  width: 125px;
  height: 50px;
}
.captcha-error {
  margin: 0;
  color: var(--admin-danger);
}
</style>
