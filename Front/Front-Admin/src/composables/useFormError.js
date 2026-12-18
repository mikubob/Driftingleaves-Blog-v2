import { ref } from 'vue'

/** 字段校验留在当前表单，网络、权限及版本错误交给全局提示。 */
export function useFormError() {
  const formError = ref('')

  function reportFormError(failure) {
    const messages = failure.errors?.map((item) => item.message).filter(Boolean)
    if (messages?.length) {
      formError.value = [...new Set(messages)].join(' ')
      return
    }
    ElMessage.error(failure.message)
  }

  return { formError, reportFormError }
}
