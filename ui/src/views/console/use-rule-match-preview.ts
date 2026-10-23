import { onScopeDispose, ref, watch, type Ref } from 'vue'
import { previewSafeBoxRuleMatch, type SafeBoxRuleMatchPreview } from '../../api'

/** 查询具体路径的全部匹配结果，不受列表筛选和分页影响。 */
export function useRuleMatchPreview(path: Readonly<Ref<string>>) {
  const preview = ref<SafeBoxRuleMatchPreview | null>(null)
  const loading = ref(false)
  const error = ref('')
  let requestId = 0

  async function refresh() {
    const currentRequestId = ++requestId
    const currentPath = path.value.trim()
    preview.value = null
    error.value = ''
    loading.value = !!currentPath
    if (!currentPath) return

    try {
      const result = await previewSafeBoxRuleMatch(currentPath)
      if (currentRequestId === requestId) preview.value = result
    } catch (cause) {
      if (currentRequestId !== requestId) return
      const response = (cause as { response?: { data?: { detail?: string; message?: string } } })
        ?.response
      error.value =
        response?.data?.detail ||
        response?.data?.message ||
        (cause instanceof Error ? cause.message : '加载实际匹配结果失败')
    } finally {
      if (currentRequestId === requestId) loading.value = false
    }
  }

  watch(
    path,
    () => {
      void refresh()
    },
    { immediate: true, flush: 'sync' },
  )
  onScopeDispose(() => {
    requestId += 1
  })

  return { preview, loading, error, refresh }
}
