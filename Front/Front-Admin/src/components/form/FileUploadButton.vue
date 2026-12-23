<script setup>
/**
 * 文件上传触发按钮组件 - 封装隐藏原生文件选择器与统一按钮触发交互
 * 按文件类别自动配置 accept 过滤规则，并在每次选完文件后重置输入框值，允许重复选择同一文件。
 */
import { ref } from 'vue'
import { fileAccept } from '@/api/file.js'

// 组件入参：文件类型标识（用于匹配 fileAccept）、禁用态及上传加载态
defineProps({ kind: { type: String, required: true }, disabled: Boolean, loading: Boolean })

// 对外事件：select 在用户选中有效文件后回传单个 File 对象
const emit = defineEmits(['select'])

// 隐藏的原生 file input 引用
const input = ref(null)

/**
 * 处理原生文件框的变更事件并派发所选文件
 * 先提取首个文件再立即清空 input.value，确保下次仍可选中同一个文件触发 change。
 *
 * @param {Event} event 文件选择框 change 事件对象
 * @returns {void}
 */
function select(event) {
  const file = event.target.files[0]
  event.target.value = ''
  if (file) {
    emit('select', file)
  }
}
</script>

<template>
  <input ref="input" type="file" :accept="fileAccept[kind]" :disabled="disabled || loading" hidden @change="select" />
  <el-button :disabled="disabled" :loading="loading" @click="input.click()">
    <slot />
  </el-button>
</template>
