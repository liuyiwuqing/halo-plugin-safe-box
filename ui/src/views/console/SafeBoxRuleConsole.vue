<script setup lang="ts">
import {
  Dialog,
  IconAddCircle,
  IconDeleteBin,
  IconEye,
  IconEyeOff,
  IconFolder,
  IconLink,
  IconLockPasswordLine,
  IconRefreshLine,
  IconRiPencilFill,
  IconSearch,
  Toast,
  VButton,
  VCard,
  VEmpty,
  VLoading,
  VModal,
  VPagination,
  VStatusDot,
  VSwitch,
} from '@halo-dev/components'
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import {
  createSafeBoxRule,
  createSafeBoxUrlPwd,
  deleteSafeBoxRule,
  fetchUrlPwdEnabled,
  listSafeBoxRules,
  previewSafeBoxRuleMatch,
  type ListResult,
  type SafeBoxRuleMatchPreview,
  type SafeBoxRuleMatchPreviewItem,
  type SafeBoxRule,
  type SafeBoxRuleRequest,
  type SafeBoxRuleTargetType,
} from '@/api'
import { updateSafeBoxRule } from '@/api'
import {
  buildRouteBreadcrumbs,
  buildRouteTreeRows,
  displayPatterns,
  normalizeRoutePattern,
  ruleTargetType,
  routePathFromPattern,
  targetTypeLabel,
  type RouteBreadcrumbItem,
  type RouteTreeRow,
} from './route-tree'
import { useRuleMatchPreview } from './use-rule-match-preview'
import SafeBoxRuleAccessActions from './SafeBoxRuleAccessActions.vue'

type EnabledFilter = '' | 'true' | 'false'
type TargetTypeFilter = '' | SafeBoxRuleTargetType

const RULE_LIST_SIZE = 500
const initialQuery = new URLSearchParams(window.location.search)
let requestedRuleName = initialQuery.get('edit') || ''
const ROUTE_RULE_PAGE_SIZE_OPTIONS = [5, 10, 20]
const TARGET_TYPE_OPTIONS: Array<{ label: string; value: SafeBoxRuleTargetType }> = [
  { label: '附件', value: 'ATTACHMENT' },
  { label: '指定路由', value: 'ROUTE' },
  { label: '全站私密', value: 'SITE' },
]

interface RuleFormState {
  name: string
  displayName: string
  description: string
  enabled: boolean
  targetType: SafeBoxRuleTargetType
  pathPatternsText: string
  excludePathPatternsText: string
  password: string
  priority: number
  ttlSeconds: number
}

const defaultListResult = (): ListResult<SafeBoxRule> => ({
  first: true,
  hasNext: false,
  hasPrevious: false,
  page: 1,
  size: RULE_LIST_SIZE,
  total: 0,
  totalPages: 0,
  last: true,
  items: [],
})

const rules = ref<ListResult<SafeBoxRule>>(defaultListResult())
const loading = ref(false)
const saving = ref(false)
const deletingName = ref('')
const togglingName = ref('')
const batchDeleting = ref(false)
const previewPath = ref('')
const preview = ref<SafeBoxRuleMatchPreview | null>(null)
const previewLoading = ref(false)
const previewError = ref('')
const modalVisible = ref(false)
const passwordVisible = ref(false)
const editingRule = ref<SafeBoxRule | null>(null)
const selectedRouteKey = ref('')
const selectedRuleNames = ref<Set<string>>(new Set())
const collapsedRouteKeys = ref<Set<string>>(new Set())
const routeRulePage = ref(1)
const routeRulePageSize = ref(ROUTE_RULE_PAGE_SIZE_OPTIONS[0])
let previewTimer: ReturnType<typeof setTimeout> | undefined
let previewRequestId = 0
let listRequestId = 0

const permanentLinkLoadingName = ref('')
const urlPwdEnabled = ref(false)

const query = reactive({
  keyword: initialQuery.get('keyword') || '',
  enabled: '' as EnabledFilter,
  targetType: '' as TargetTypeFilter,
})

const form = reactive<RuleFormState>({
  name: '',
  displayName: '',
  description: '',
  enabled: true,
  targetType: 'ATTACHMENT',
  pathPatternsText: '/upload/**',
  excludePathPatternsText: '',
  password: '',
  priority: 0,
  ttlSeconds: 0,
})

const isEditing = computed(() => !!editingRule.value)
const rulesTotal = computed(() => rules.value.total || rules.value.items.length)
const enabledRulesCount = computed(
  () => rules.value.items.filter((rule) => rule.spec?.enabled !== false).length,
)
const disabledRulesCount = computed(() => rules.value.items.length - enabledRulesCount.value)
const previewMatches = computed(() => preview.value?.matches || [])
const previewFinalMatch = computed(
  () => previewMatches.value.find((match) => match.finalHit) || null,
)
const hasPreviewInput = computed(() => !!previewPath.value.trim())
const allRouteTreeRows = computed(() =>
  buildRouteTreeRows(rules.value.items, new Set(), query.targetType),
)
const routeTreeRows = computed(() =>
  buildRouteTreeRows(rules.value.items, collapsedRouteKeys.value, query.targetType),
)
const protectedRoutesCount = computed(
  () => allRouteTreeRows.value.filter((row) => row.rules.length).length,
)
const isRuleListTruncated = computed(() => rules.value.total > rules.value.items.length)
const selectedRouteRow = computed(() => {
  if (!routeTreeRows.value.length) {
    return null
  }
  const selectedRow = routeTreeRows.value.find((row) => row.key === selectedRouteKey.value)
  return (
    selectedRow || routeTreeRows.value.find((row) => row.rules.length) || routeTreeRows.value[0]
  )
})
const selectedRouteRules = computed(() => selectedRouteRow.value?.rules || [])
const selectedRouteRuleTotal = computed(() => selectedRouteRules.value.length)
const selectedRoutePreviewPath = computed(() => {
  const path = selectedRouteRow.value?.path || ''
  return /[*?]/.test(path) ? '' : path
})
const {
  preview: selectedRoutePreview,
  loading: selectedRoutePreviewLoading,
  error: selectedRoutePreviewError,
  refresh: refreshSelectedRoutePreview,
} = useRuleMatchPreview(selectedRoutePreviewPath)
const selectedRouteRuleMatches = computed(() => selectedRoutePreview.value?.matches || [])
const selectedRouteFinalMatch = computed(() =>
  selectedRouteRuleMatches.value.find((match) => match.finalHit),
)
const selectedRouteOtherRuleMatches = computed(() =>
  selectedRouteRuleMatches.value.filter(
    (match) => !selectedRouteRules.value.some((rule) => getRuleName(rule) === match.ruleName),
  ),
)
const selectedRouteOtherRuleTotal = computed(() => selectedRouteOtherRuleMatches.value.length)
const selectedRouteEffectiveRuleTotal = computed(() => selectedRouteRuleMatches.value.length)
const selectedRouteRuleNames = computed(() =>
  selectedRouteRules.value.map(getRuleName).filter((name): name is string => !!name),
)
const selectedRouteSelectedNames = computed(() =>
  selectedRouteRuleNames.value.filter((name) => selectedRuleNames.value.has(name)),
)
const selectedRouteSelectedCount = computed(() => selectedRouteSelectedNames.value.length)
const isAllRouteRulesSelected = computed(
  () =>
    !!selectedRouteRuleNames.value.length &&
    selectedRouteRuleNames.value.every((name) => selectedRuleNames.value.has(name)),
)
const selectedRouteChildCount = computed(() => selectedRouteRow.value?.childCount || 0)
const selectedRouteBreadcrumbs = computed(() => buildRouteBreadcrumbs(selectedRouteRow.value))
const selectedRouteStatusText = computed(() =>
  selectedRouteRow.value ? routeRowStatusText(selectedRouteRow.value) : '-',
)
const selectedRouteStatusState = computed(() =>
  selectedRouteRow.value ? routeRowState(selectedRouteRow.value) : 'default',
)
const pagedSelectedRouteRules = computed(() => {
  const start = (routeRulePage.value - 1) * routeRulePageSize.value
  return selectedRouteRules.value.slice(start, start + routeRulePageSize.value)
})

function resetForm() {
  passwordVisible.value = false
  Object.assign(form, {
    name: '',
    displayName: '',
    description: '',
    enabled: true,
    targetType: 'ATTACHMENT',
    pathPatternsText: '/upload/**',
    excludePathPatternsText: '',
    password: '',
    priority: 0,
    ttlSeconds: 0,
  })
}

async function handleCopyPermanentLink(rule: SafeBoxRule) {
  const name = rule.metadata?.name || ''
  if (!name || permanentLinkLoadingName.value) {
    return
  }
  const path =
    selectedRoutePreviewPath.value ||
    rule.spec?.pathPatterns?.find((value) => !/[?*]/.test(value)) ||
    ''
  if (!path) {
    Toast.warning('该规则没有可直接访问的具体路径')
    return
  }
  permanentLinkLoadingName.value = name
  try {
    const result = await createSafeBoxUrlPwd({ path })
    await navigator.clipboard.writeText(result.url)
    Toast.success('免密链接已获取')
  } catch (error) {
    Toast.error(getErrorMessage(error, '获取免密链接失败'))
  } finally {
    permanentLinkLoadingName.value = ''
  }
}

function openCreateRouteRule(row: RouteTreeRow | null = selectedRouteRow.value) {
  editingRule.value = null
  resetForm()
  const targetType = row?.targetType || query.targetType || 'ATTACHMENT'
  form.targetType = targetType
  form.pathPatternsText = defaultPathPatternsText(targetType, row)
  if (row) {
    form.displayName = `${targetTypeLabel(targetType)} ${row.path} 规则`
  } else {
    form.displayName = `${targetTypeLabel(targetType)}规则`
  }
  modalVisible.value = true
}

function openEditModal(rule: SafeBoxRule) {
  const spec = rule.spec || {}
  editingRule.value = rule
  passwordVisible.value = false
  Object.assign(form, {
    name: rule.metadata?.name || '',
    displayName: spec.displayName || '',
    description: spec.description || '',
    enabled: spec.enabled !== false,
    targetType: ruleTargetType(rule),
    pathPatternsText: (spec.pathPatterns || []).join('\n'),
    excludePathPatternsText: (spec.excludePathPatterns || []).join('\n'),
    password: '',
    priority: spec.priority ?? 0,
    ttlSeconds: spec.ttlSeconds ?? 0,
  })
  modalVisible.value = true
}

function closeModal() {
  if (saving.value) {
    return
  }
  modalVisible.value = false
}

function normalizePatterns(value: string) {
  return value
    .split(/\r?\n|,/)
    .map((item) => normalizeRoutePattern(item))
    .filter(Boolean)
    .filter((item, index, items) => items.indexOf(item) === index)
}

function defaultPathPatternsText(targetType: SafeBoxRuleTargetType, row: RouteTreeRow | null) {
  if (targetType === 'SITE') {
    return '/**'
  }
  if (!row || row.path === '/') {
    return targetType === 'ATTACHMENT' ? '/upload/**' : '/'
  }
  return row.path
}

function buildRequest(): SafeBoxRuleRequest {
  const request: SafeBoxRuleRequest = {
    name: form.name || undefined,
    displayName: form.displayName.trim(),
    description: form.description.trim(),
    enabled: form.enabled,
    targetType: form.targetType,
    pathPatterns: normalizePatterns(form.pathPatternsText),
    excludePathPatterns: normalizePatterns(form.excludePathPatternsText),
    priority: Number(form.priority) || 0,
    ttlSeconds: Number(form.ttlSeconds) || undefined,
  }
  if (form.password.trim()) {
    request.password = form.password.trim()
  }
  return request
}

function validateForm(request: SafeBoxRuleRequest) {
  const pathPatterns = request.pathPatterns || []
  if (!request.displayName) {
    Toast.warning('规则名称不能为空')
    return false
  }
  if (!pathPatterns.length) {
    Toast.warning('至少填写一个路径模式')
    return false
  }
  if (!isEditing.value && !request.password) {
    Toast.warning('创建规则时必须设置访问密码')
    return false
  }
  const ttlSeconds = Number(form.ttlSeconds)
  if (
    ttlSeconds !== 0 &&
    (!Number.isInteger(ttlSeconds) || ttlSeconds < 60 || ttlSeconds > 604800)
  ) {
    Toast.warning('解锁有效期需为 60 至 604800 秒，或填 0 使用默认值')
    return false
  }
  return true
}

async function fetchRules(options: { excludeNames?: string[] } = {}) {
  const requestId = ++listRequestId
  loading.value = true
  try {
    const result = await listSafeBoxRules({
      page: 1,
      size: RULE_LIST_SIZE,
      keyword: query.keyword.trim() || undefined,
      enabled: query.enabled === '' ? '' : query.enabled === 'true',
      targetType: query.targetType,
    })
    if (requestId !== listRequestId) return
    rules.value = filterRuleListResult(result, options.excludeNames || [])
    syncSelectedRouteState()
    if (requestedRuleName) {
      const requestedRule = rules.value.items.find(
        (rule) => getRuleName(rule) === requestedRuleName,
      )
      if (requestedRule) {
        openEditModal(requestedRule)
        requestedRuleName = ''
      }
    }
  } catch (error) {
    if (requestId === listRequestId) Toast.error(getErrorMessage(error, '加载保险箱规则失败'))
  } finally {
    if (requestId === listRequestId) loading.value = false
  }
}

async function refreshRuleState() {
  await fetchRules()
  await refreshSelectedRoutePreview()
  if (previewPath.value.trim()) await fetchMatchPreview()
}

async function handleSearch() {
  await fetchRules()
}

async function handleReset() {
  query.keyword = ''
  query.enabled = ''
  query.targetType = ''
  await fetchRules()
}

async function handleSubmit() {
  if (saving.value) return
  const request = buildRequest()
  if (!validateForm(request)) {
    return
  }

  saving.value = true
  try {
    if (isEditing.value) {
      await updateSafeBoxRule(request)
      Toast.success('规则已更新')
    } else {
      await createSafeBoxRule(request)
      Toast.success('规则已创建')
    }
    modalVisible.value = false
    await refreshRuleState()
  } catch (error) {
    Toast.error(getErrorMessage(error, '保存规则失败'))
  } finally {
    saving.value = false
  }
}

async function handleToggle(rule: SafeBoxRule, enabled: boolean) {
  const name = rule.metadata?.name
  const spec = rule.spec
  if (!name || !spec?.displayName) {
    Toast.error('规则数据不完整，无法更新启用状态')
    return
  }

  togglingName.value = name
  try {
    await updateSafeBoxRule({
      name,
      displayName: spec.displayName,
      description: spec.description || '',
      enabled,
      targetType: ruleTargetType(rule),
      pathPatterns: spec.pathPatterns || [],
      excludePathPatterns: spec.excludePathPatterns || [],
      priority: spec.priority ?? 0,
      ttlSeconds: spec.ttlSeconds,
    })
    Toast.success(enabled ? '规则已启用' : '规则已停用')
    await refreshRuleState()
  } catch (error) {
    Toast.error(getErrorMessage(error, '更新启用状态失败'))
  } finally {
    togglingName.value = ''
  }
}

function confirmDelete(rule: SafeBoxRule) {
  const name = rule.metadata?.name
  const displayName = rule.spec?.displayName || name
  if (!name) {
    Toast.error('规则资源名不存在，无法删除')
    return
  }

  Dialog.warning({
    title: '删除保险箱规则',
    description: `确认删除「${displayName}」？删除后将重新按剩余规则决定资源是否受保护。`,
    confirmText: '删除',
    cancelText: '取消',
    confirmType: 'danger',
    showCancel: true,
    onConfirm: () => {
      void handleDelete(name)
    },
  })
}

async function handleDelete(name: string) {
  deletingName.value = name
  try {
    await deleteSafeBoxRule(name)
    await refreshRulesAfterDelete([name])
    Toast.success('规则已删除')
  } catch (error) {
    Toast.error(getErrorMessage(error, '删除规则失败'))
  } finally {
    deletingName.value = ''
  }
}

function confirmBatchDelete() {
  const names = selectedRouteSelectedNames.value
  if (!names.length) {
    Toast.warning('请先选择要删除的规则')
    return
  }

  Dialog.warning({
    title: '批量删除保险箱规则',
    description: `确认删除当前路径下选中的 ${names.length} 条规则？删除后将重新按剩余规则决定资源是否受保护。`,
    confirmText: '删除',
    cancelText: '取消',
    confirmType: 'danger',
    showCancel: true,
    onConfirm: () => {
      void handleBatchDelete(names)
    },
  })
}

async function handleBatchDelete(names: string[]) {
  if (!names.length) {
    return
  }

  batchDeleting.value = true
  try {
    const results = await Promise.allSettled(names.map((name) => deleteSafeBoxRule(name)))
    const deletedNames = names.filter((_, index) => results[index]?.status === 'fulfilled')
    await refreshRulesAfterDelete(deletedNames)
    if (deletedNames.length === names.length) {
      Toast.success(`已删除 ${deletedNames.length} 条规则`)
    } else {
      Toast.error(
        `已删除 ${deletedNames.length} 条规则，${names.length - deletedNames.length} 条删除失败`,
      )
    }
  } catch (error) {
    Toast.error(getErrorMessage(error, '批量删除规则失败'))
  } finally {
    batchDeleting.value = false
  }
}

async function refreshRulesAfterDelete(names: string[]) {
  if (!names.length) {
    return
  }
  removeRulesFromList(names)
  removeSelectedRuleNames(names)
  syncSelectedRouteState()
  await fetchRules({ excludeNames: names })
  await refreshSelectedRoutePreview()
  if (previewPath.value.trim()) await fetchMatchPreview()
}

function removeRulesFromList(names: string[]) {
  if (!names.length) {
    return
  }
  rules.value = filterRuleListResult(rules.value, names)
}

function filterRuleListResult(result: ListResult<SafeBoxRule>, names: string[]) {
  if (!names.length) {
    return result
  }

  const nameSet = new Set(names)
  const items = result.items.filter((rule) => !nameSet.has(getRuleName(rule)))
  const removedCount = result.items.length - items.length
  if (!removedCount) {
    return {
      ...result,
      items,
    }
  }

  const size = Math.max(1, result.size || RULE_LIST_SIZE)
  const total = Math.max(items.length, (result.total || result.items.length) - removedCount)
  return {
    ...result,
    items,
    total,
    totalPages: Math.ceil(total / size),
    size,
  }
}

function syncSelectedRouteState() {
  if (
    selectedRouteKey.value &&
    !routeTreeRows.value.some((row) => row.key === selectedRouteKey.value)
  ) {
    selectedRouteKey.value = ''
    routeRulePage.value = 1
    clearSelectedRuleNames()
  }
  normalizeRouteRulePage()
}

function getErrorMessage(error: unknown, fallback: string) {
  if (typeof error === 'object' && error !== null && 'response' in error) {
    const response = (error as { response?: { data?: { detail?: string; message?: string } } })
      .response
    return response?.data?.detail || response?.data?.message || fallback
  }
  if (error instanceof Error) {
    return error.message
  }
  return fallback
}

function formatTtl(seconds?: number) {
  if (!seconds) {
    return '默认'
  }
  if (seconds < 3600) {
    return `${seconds} 秒`
  }
  if (seconds % 3600 === 0) {
    return `${seconds / 3600} 小时`
  }
  return `${Math.round(seconds / 60)} 分钟`
}

function formatTargetType(rule: SafeBoxRule) {
  return targetTypeLabel(ruleTargetType(rule))
}

function primaryPatternForRoute(rule: SafeBoxRule, row: RouteTreeRow | null) {
  const patterns = displayPatterns(rule)
  if (!row) {
    return patterns[0] || '-'
  }
  return (
    patterns.find((pattern) => routePathFromPattern(pattern) === row.path) || patterns[0] || '-'
  )
}

function getRuleName(rule: SafeBoxRule) {
  return rule.metadata?.name || ''
}

function ruleDisplayName(rule: SafeBoxRule) {
  return rule.spec?.displayName || rule.metadata?.name || '未命名规则'
}

function matchForRouteRule(rule: SafeBoxRule) {
  const name = getRuleName(rule)
  if (!name) {
    return null
  }
  return selectedRouteRuleMatches.value.find((match) => match.ruleName === name) || null
}

function routeRuleHitText(rule: SafeBoxRule) {
  if (rule.spec?.enabled === false) {
    return '未参与命中'
  }
  if (!selectedRoutePreviewPath.value) return '请用具体路径预览'
  if (selectedRoutePreviewLoading.value) return '正在核对'
  if (selectedRoutePreviewError.value) return '匹配状态未知'
  const match = matchForRouteRule(rule)
  if (!match) {
    return '未命中'
  }
  return routeRuleMatchHitText(match)
}

function routeRuleMatchHitText(match: SafeBoxRuleMatchPreviewItem) {
  return match.finalHit ? `最终命中 #${match.rank}` : `命中顺位 #${match.rank}`
}

function routeRuleHitClass(rule: SafeBoxRule) {
  const match = matchForRouteRule(rule)
  return {
    'safe-box-route-rule__hit--final': match?.finalHit,
    'safe-box-route-rule__hit--inactive': rule.spec?.enabled === false || !match,
  }
}

function routeRuleMatchHitClass(match: SafeBoxRuleMatchPreviewItem) {
  return {
    'safe-box-route-rule__hit--final': match.finalHit,
  }
}

function previewMatchState(match: SafeBoxRuleMatchPreviewItem) {
  return match.finalHit ? 'success' : 'default'
}

function previewMatchStatusText(match: SafeBoxRuleMatchPreviewItem) {
  return match.finalHit ? '最终命中' : `候选 #${match.rank || '-'}`
}

function previewRuleDisplayName(match: SafeBoxRuleMatchPreviewItem) {
  return match.displayName || match.ruleName || '未命名规则'
}

async function fetchMatchPreview() {
  const path = previewPath.value.trim()
  const requestId = ++previewRequestId
  if (!path) {
    preview.value = null
    previewError.value = ''
    previewLoading.value = false
    return
  }

  previewLoading.value = true
  previewError.value = ''
  try {
    const result = await previewSafeBoxRuleMatch(path)
    if (requestId === previewRequestId) {
      preview.value = result
    }
  } catch (error) {
    if (requestId === previewRequestId) {
      preview.value = null
      previewError.value = getErrorMessage(error, '预览资源路径命中失败')
    }
  } finally {
    if (requestId === previewRequestId) {
      previewLoading.value = false
    }
  }
}

function scheduleMatchPreview() {
  previewRequestId += 1
  preview.value = null
  if (previewTimer) {
    clearTimeout(previewTimer)
  }
  if (!previewPath.value.trim()) {
    previewRequestId += 1
    preview.value = null
    previewError.value = ''
    previewLoading.value = false
    return
  }
  previewTimer = setTimeout(() => {
    void fetchMatchPreview()
  }, 260)
}

function routeRowState(row: RouteTreeRow) {
  if (!row.enabledCount) {
    return 'default'
  }
  return row.enabledCount === row.rules.length ? 'success' : 'warning'
}

function routeRowStatusText(row: RouteTreeRow) {
  if (!row.rules.length) {
    return row.isRoot ? '根目录' : '目录'
  }
  if (!row.enabledCount) {
    return '停用'
  }
  return row.enabledCount === row.rules.length ? '启用' : '部分启用'
}

function routeRowLabel(row: RouteTreeRow) {
  if (row.isRoot) {
    return row.targetType ? `${targetTypeLabel(row.targetType)}根目录` : '全部资源'
  }
  return row.label
}

function routeRowCountText(row: RouteTreeRow) {
  if (row.rules.length) {
    return `${row.rules.length} 条规则`
  }
  if (row.childCount) {
    return `${row.childCount} 个子路径`
  }
  return '空节点'
}

function selectRoute(row: RouteTreeRow) {
  selectedRouteKey.value = row.key
  routeRulePage.value = 1
  clearSelectedRuleNames()
}

function selectRouteByBreadcrumb(crumb: RouteBreadcrumbItem) {
  const row = routeTreeRows.value.find((item) =>
    crumb.key ? item.key === crumb.key : item.path === crumb.path,
  )
  if (row) {
    selectRoute(row)
  }
}

function isRouteRuleSelected(rule: SafeBoxRule) {
  const name = getRuleName(rule)
  return !!name && selectedRuleNames.value.has(name)
}

function toggleRouteRuleSelection(rule: SafeBoxRule, event: Event) {
  const name = getRuleName(rule)
  if (!name) {
    return
  }
  const nextSelectedNames = new Set(selectedRuleNames.value)
  if (getCheckboxChecked(event)) {
    nextSelectedNames.add(name)
  } else {
    nextSelectedNames.delete(name)
  }
  selectedRuleNames.value = nextSelectedNames
}

function toggleSelectAllRouteRules(event: Event) {
  const nextSelectedNames = new Set(selectedRuleNames.value)
  if (getCheckboxChecked(event)) {
    selectedRouteRuleNames.value.forEach((name) => nextSelectedNames.add(name))
  } else {
    selectedRouteRuleNames.value.forEach((name) => nextSelectedNames.delete(name))
  }
  selectedRuleNames.value = nextSelectedNames
}

function removeSelectedRuleNames(names: string[]) {
  if (!names.length) {
    return
  }
  const nextSelectedNames = new Set(selectedRuleNames.value)
  names.forEach((name) => nextSelectedNames.delete(name))
  selectedRuleNames.value = nextSelectedNames
}

function clearSelectedRuleNames() {
  selectedRuleNames.value = new Set()
}

function getCheckboxChecked(event: Event) {
  return (event.target as HTMLInputElement | null)?.checked === true
}

function isSelectedRoute(row: RouteTreeRow) {
  return selectedRouteRow.value?.key === row.key
}

function toggleRouteExpanded(row: RouteTreeRow) {
  if (!row.hasChildren) {
    return
  }

  const nextCollapsedKeys = new Set(collapsedRouteKeys.value)
  if (nextCollapsedKeys.has(row.key)) {
    nextCollapsedKeys.delete(row.key)
  } else {
    nextCollapsedKeys.add(row.key)
    const selectedRow = selectedRouteRow.value
    if (
      selectedRow &&
      selectedRow.key !== row.key &&
      selectedRow.targetType === row.targetType &&
      isRouteDescendant(selectedRow.path, row.path)
    ) {
      selectRoute(row)
    }
  }
  collapsedRouteKeys.value = nextCollapsedKeys
}

function isRouteDescendant(targetPath: string, parentPath: string) {
  if (targetPath === parentPath) {
    return false
  }
  if (parentPath === '/') {
    return targetPath.startsWith('/')
  }
  return targetPath.startsWith(`${parentPath}/`)
}

function normalizeRouteRulePage() {
  const totalPages = Math.max(1, Math.ceil(selectedRouteRuleTotal.value / routeRulePageSize.value))
  if (routeRulePage.value > totalPages) {
    routeRulePage.value = totalPages
  }
  if (routeRulePage.value < 1) {
    routeRulePage.value = 1
  }
}

watch([selectedRouteRuleTotal, routeRulePageSize], () => {
  normalizeRouteRulePage()
})

watch(previewPath, () => {
  scheduleMatchPreview()
})

watch(
  () => form.targetType,
  (targetType) => {
    if (!modalVisible.value || isEditing.value) {
      return
    }
    form.pathPatternsText = defaultPathPatternsText(targetType, selectedRouteRow.value)
    if (targetType !== 'SITE') {
      form.excludePathPatternsText = ''
    }
  },
)

watch(selectedRouteRuleNames, (names) => {
  const routeRuleNameSet = new Set(names)
  const nextSelectedNames = new Set(
    Array.from(selectedRuleNames.value).filter((name) => routeRuleNameSet.has(name)),
  )
  if (nextSelectedNames.size !== selectedRuleNames.value.size) {
    selectedRuleNames.value = nextSelectedNames
  }
})

onMounted(() => {
  void fetchRules()
  void fetchUrlPwdEnabled().then((enabled) => {
    urlPwdEnabled.value = enabled
  })
})

onBeforeUnmount(() => {
  previewRequestId += 1
  listRequestId += 1
  if (previewTimer) {
    clearTimeout(previewTimer)
  }
})
</script>

<template>
  <div class="safe-box-console">
    <header class="safe-box-console__header">
      <div class="safe-box-console__title-wrap">
        <div class="safe-box-console__icon">
          <IconLockPasswordLine />
        </div>
        <div>
          <h1 class="safe-box-console__title">保险箱规则</h1>
          <p class="safe-box-console__subtitle">通过路径模式和访问密码保护 Halo 资源访问。</p>
        </div>
      </div>
      <div class="safe-box-console__actions">
        <VButton :loading="loading" color="neutral" variant="solid" @click="refreshRuleState">
          <template #icon>
            <IconRefreshLine />
          </template>
          刷新
        </VButton>
        <VButton
          v-permission="['plugin:safebox:rule:manage']"
          color="primary"
          @click="openCreateRouteRule(selectedRouteRow)"
        >
          <template #icon>
            <IconAddCircle />
          </template>
          新建规则
        </VButton>
      </div>
    </header>

    <section class="safe-box-console__summary" aria-label="规则概览">
      <VCard>
        <div class="safe-box-stat">
          <span class="safe-box-stat__label">规则总数</span>
          <strong class="safe-box-stat__value">{{ rulesTotal }}</strong>
        </div>
      </VCard>
      <VCard>
        <div class="safe-box-stat">
          <span class="safe-box-stat__label">已启用</span>
          <strong class="safe-box-stat__value safe-box-stat__value--success">
            {{ enabledRulesCount }}
          </strong>
        </div>
      </VCard>
      <VCard>
        <div class="safe-box-stat">
          <span class="safe-box-stat__label">保护路径</span>
          <strong class="safe-box-stat__value safe-box-stat__value--route">
            {{ protectedRoutesCount }}
          </strong>
        </div>
      </VCard>
      <VCard>
        <div class="safe-box-stat">
          <span class="safe-box-stat__label">已停用</span>
          <strong class="safe-box-stat__value safe-box-stat__value--muted">
            {{ disabledRulesCount }}
          </strong>
        </div>
      </VCard>
    </section>

    <VCard class="safe-box-match-preview-card">
      <div class="safe-box-match-preview">
        <div class="safe-box-match-preview__head">
          <div>
            <h2 class="safe-box-section-heading__title">资源路径命中预览</h2>
            <p class="safe-box-section-heading__description">
              输入具体 URL 或路径，按全部规则核对匹配结果，不受下方筛选和分页影响。
            </p>
          </div>
          <VStatusDot
            :state="previewFinalMatch ? 'success' : 'default'"
            :text="previewFinalMatch ? '已命中' : '等待命中'"
          />
        </div>

        <div class="safe-box-match-preview__input-row">
          <label class="safe-box-field safe-box-match-preview__field">
            <span class="safe-box-field__label">URL 或路径</span>
            <input
              v-model="previewPath"
              class="safe-box-input"
              placeholder="/private-page 或 https://example.com/upload/private/report.pdf"
              type="text"
              @keydown.enter.prevent="fetchMatchPreview"
            />
          </label>
          <VButton
            :disabled="!hasPreviewInput"
            :loading="previewLoading"
            color="neutral"
            variant="solid"
            @click="fetchMatchPreview"
          >
            <template #icon>
              <IconSearch />
            </template>
            预览
          </VButton>
        </div>

        <div class="safe-box-match-preview__body" aria-live="polite">
          <div v-if="previewLoading" class="safe-box-match-preview__loading">
            <VLoading />
          </div>

          <p
            v-else-if="previewError"
            class="safe-box-match-preview__notice safe-box-match-preview__notice--error"
          >
            {{ previewError }}
          </p>

          <template v-else-if="preview">
            <div
              class="safe-box-match-preview__summary"
              :class="{ 'safe-box-match-preview__summary--empty': !previewMatches.length }"
            >
              <div>
                <span class="safe-box-match-preview__label">规范化路径</span>
                <code class="safe-box-match-preview__path">{{
                  preview.normalizedPath || '-'
                }}</code>
              </div>
              <div>
                <span class="safe-box-match-preview__label">最终规则</span>
                <strong class="safe-box-match-preview__final">
                  {{ previewFinalMatch ? previewRuleDisplayName(previewFinalMatch) : '未命中' }}
                </strong>
              </div>
              <div>
                <span class="safe-box-match-preview__label">候选数量</span>
                <strong>{{ previewMatches.length }}</strong>
              </div>
            </div>

            <div v-if="previewMatches.length" class="safe-box-match-preview__list">
              <article
                v-for="match in previewMatches"
                :key="`${match.rank}-${match.ruleName}`"
                class="safe-box-match-preview__item"
                :class="{ 'safe-box-match-preview__item--final': match.finalHit }"
              >
                <div class="safe-box-match-preview__item-main">
                  <div class="safe-box-match-preview__item-head">
                    <span class="safe-box-match-preview__rank">#{{ match.rank }}</span>
                    <VStatusDot
                      :state="previewMatchState(match)"
                      :text="previewMatchStatusText(match)"
                    />
                    <h3 class="safe-box-match-preview__name">
                      {{ previewRuleDisplayName(match) }}
                    </h3>
                  </div>
                  <code class="safe-box-route-rule__pattern">
                    {{ match.matchedPattern || '-' }}
                  </code>
                  <p v-if="match.description" class="safe-box-route-rule__description">
                    {{ match.description }}
                  </p>
                </div>

                <dl class="safe-box-match-preview__meta">
                  <div>
                    <dt>来源路径</dt>
                    <dd>{{ match.sourcePath || '-' }}</dd>
                  </div>
                  <div>
                    <dt>priority</dt>
                    <dd>{{ match.priority ?? 0 }}</dd>
                  </div>
                  <div>
                    <dt>specificity</dt>
                    <dd>{{ match.specificity ?? 0 }}</dd>
                  </div>
                  <div>
                    <dt>资源名</dt>
                    <dd>{{ match.ruleName || '-' }}</dd>
                  </div>
                </dl>
              </article>
            </div>

            <p v-else class="safe-box-match-preview__notice">没有启用规则命中该路径。</p>
          </template>

          <p v-else class="safe-box-match-preview__notice">输入 URL 或路径后显示命中结果。</p>
        </div>
      </div>
    </VCard>

    <VCard class="safe-box-route-workspace-card">
      <div class="safe-box-workspace-head">
        <div>
          <h2 class="safe-box-section-heading__title">保护对象路由</h2>
          <p class="safe-box-section-heading__description">选择路径后在右侧维护规则。</p>
        </div>
        <div class="safe-box-toolbar">
          <label class="safe-box-search">
            <IconSearch />
            <input
              v-model="query.keyword"
              class="safe-box-input safe-box-search__input"
              placeholder="搜索规则名称"
              type="search"
              @keydown.enter="handleSearch"
            />
          </label>
          <select
            v-model="query.enabled"
            class="safe-box-input safe-box-select"
            @change="handleSearch"
          >
            <option value="">全部状态</option>
            <option value="true">仅启用</option>
            <option value="false">仅停用</option>
          </select>
          <select
            v-model="query.targetType"
            class="safe-box-input safe-box-select"
            @change="handleSearch"
          >
            <option value="">全部对象</option>
            <option v-for="option in TARGET_TYPE_OPTIONS" :key="option.value" :value="option.value">
              {{ option.label }}
            </option>
          </select>
          <VButton color="neutral" variant="solid" @click="handleReset">重置</VButton>
          <VButton color="primary" @click="handleSearch">查询</VButton>
        </div>
      </div>

      <div v-if="loading" class="safe-box-loading">
        <VLoading />
      </div>

      <template v-else>
        <VEmpty
          v-if="!rules.items.length"
          title="暂无保险箱规则"
          message="创建一条规则后，匹配路径的资源访问会先经过密码校验。"
        >
          <template #actions>
            <VButton
              v-permission="['plugin:safebox:rule:manage']"
              color="primary"
              @click="openCreateRouteRule(null)"
            >
              新建规则
            </VButton>
          </template>
        </VEmpty>

        <template v-else>
          <div class="safe-box-route-workspace">
            <div class="safe-box-route-tree" aria-label="保护对象路由树" role="tree">
              <div class="safe-box-route-tree__head" aria-hidden="true">
                <span>路径节点</span>
                <span>状态</span>
              </div>
              <div
                v-for="row in routeTreeRows"
                :key="row.key"
                class="safe-box-route-row"
                :class="{ 'safe-box-route-row--active': isSelectedRoute(row) }"
                :style="{ '--safe-box-route-depth': row.depth }"
                :aria-expanded="row.hasChildren ? row.expanded : undefined"
                :aria-level="row.depth + 1"
                :aria-selected="isSelectedRoute(row)"
                :title="row.path"
                role="treeitem"
              >
                <button
                  class="safe-box-route-row__toggle"
                  :class="{
                    'safe-box-route-row__toggle--expanded': row.expanded,
                    'safe-box-route-row__toggle--empty': !row.hasChildren,
                  }"
                  :aria-label="row.expanded ? `收起 ${row.path}` : `展开 ${row.path}`"
                  :disabled="!row.hasChildren"
                  type="button"
                  @click.stop="toggleRouteExpanded(row)"
                ></button>
                <button
                  class="safe-box-route-row__select"
                  :aria-current="isSelectedRoute(row) ? 'true' : undefined"
                  :aria-label="`${routeRowLabel(row)}，${row.path}，${routeRowCountText(row)}`"
                  type="button"
                  @click="selectRoute(row)"
                >
                  <span class="safe-box-route-row__path">
                    <span
                      class="safe-box-route-row__rail"
                      :class="{ 'safe-box-route-row__rail--root': row.isRoot }"
                    ></span>
                    <span class="safe-box-route-row__marker">
                      <IconFolder />
                    </span>
                    <span class="safe-box-route-row__label">
                      {{ routeRowLabel(row) }}
                    </span>
                  </span>
                  <span class="safe-box-route-row__meta">
                    <VStatusDot :state="routeRowState(row)" :text="routeRowStatusText(row)" />
                    <span class="safe-box-route-row__count">{{ routeRowCountText(row) }}</span>
                  </span>
                </button>
              </div>
            </div>

            <aside class="safe-box-route-detail">
              <div class="safe-box-route-detail__head">
                <div class="safe-box-route-detail__title-wrap">
                  <span class="safe-box-route-detail__marker">
                    <IconFolder />
                  </span>
                  <div>
                    <span class="safe-box-route-detail__label">当前节点</span>
                    <nav class="safe-box-route-crumbs" aria-label="当前路径">
                      <template
                        v-for="crumb in selectedRouteBreadcrumbs"
                        :key="crumb.key || crumb.path"
                      >
                        <button
                          class="safe-box-route-crumbs__item"
                          :class="{ 'safe-box-route-crumbs__item--current': crumb.current }"
                          :disabled="crumb.current"
                          type="button"
                          @click="selectRouteByBreadcrumb(crumb)"
                        >
                          {{ crumb.label }}
                        </button>
                        <span
                          v-if="!crumb.current"
                          class="safe-box-route-crumbs__separator"
                          aria-hidden="true"
                        >
                          /
                        </span>
                      </template>
                    </nav>
                    <h3 class="safe-box-route-detail__title">
                      {{ selectedRouteRow?.path || '-' }}
                    </h3>
                    <div class="safe-box-route-detail__context" aria-label="当前路径规则概览">
                      <span>对象 {{ targetTypeLabel(selectedRouteRow?.targetType) }}</span>
                      <span>直属规则 {{ selectedRouteRuleTotal }}</span>
                      <span>其他命中 {{ selectedRouteOtherRuleTotal }}</span>
                      <span>命中候选 {{ selectedRouteEffectiveRuleTotal }}</span>
                      <span>子路径 {{ selectedRouteChildCount }}</span>
                      <VStatusDot
                        :state="selectedRouteStatusState"
                        :text="selectedRouteStatusText"
                      />
                    </div>
                  </div>
                </div>
                <VButton
                  v-permission="['plugin:safebox:rule:manage']"
                  color="primary"
                  @click="openCreateRouteRule(selectedRouteRow)"
                >
                  <template #icon>
                    <IconAddCircle />
                  </template>
                  新建规则
                </VButton>
              </div>

              <div class="safe-box-match-preview__notice" aria-live="polite">
                <span v-if="!selectedRoutePreviewPath"
                  >当前节点含通配符，请在上方输入具体资源路径核对保护规则。</span
                >
                <span v-else-if="selectedRoutePreviewLoading">正在核对全部规则的实际匹配结果…</span>
                <span v-else-if="selectedRoutePreviewError">{{ selectedRoutePreviewError }}</span>
                <span v-else-if="selectedRouteFinalMatch">
                  最终匹配：{{ previewRuleDisplayName(selectedRouteFinalMatch) }} （{{
                    targetTypeLabel(selectedRouteFinalMatch.targetType)
                  }}）；其他候选规则不同时生效。
                </span>
                <span v-else>该具体路径未命中启用规则；目录下的其他资源需按实际路径分别核对。</span>
              </div>

              <VEmpty
                v-if="selectedRouteRow && !selectedRouteRuleTotal && !selectedRouteOtherRuleTotal"
                title="当前节点暂无规则"
                message="可以在当前路径上创建独立访问密码，或在父路径上配置继承规则。"
              >
                <template #actions>
                  <VButton
                    v-permission="['plugin:safebox:rule:manage']"
                    color="primary"
                    @click="openCreateRouteRule(selectedRouteRow)"
                  >
                    新建规则
                  </VButton>
                </template>
              </VEmpty>

              <div v-else class="safe-box-route-rule-stack">
                <section class="safe-box-route-rule-section">
                  <div class="safe-box-route-rule-section__head">
                    <div>
                      <h4 class="safe-box-route-rule-section__title">直属规则</h4>
                      <p class="safe-box-route-rule-section__description">
                        仅当前路径直接配置的规则，可在这里启停、编辑或删除。
                      </p>
                    </div>
                    <span class="safe-box-route-rule-section__count">
                      {{ selectedRouteRuleTotal }} 条
                    </span>
                  </div>

                  <template v-if="selectedRouteRuleTotal">
                    <div
                      v-permission="['plugin:safebox:rule:manage']"
                      class="safe-box-route-bulkbar"
                    >
                      <label class="safe-box-check safe-box-route-bulkbar__check">
                        <input
                          :checked="isAllRouteRulesSelected"
                          :disabled="batchDeleting || !selectedRouteRuleNames.length"
                          type="checkbox"
                          @change="toggleSelectAllRouteRules"
                        />
                        <span>全选当前路径</span>
                      </label>
                      <span class="safe-box-route-bulkbar__summary">
                        已选 {{ selectedRouteSelectedCount }} / {{ selectedRouteRuleTotal }}
                      </span>
                      <VButton
                        :disabled="!selectedRouteSelectedCount || batchDeleting"
                        :loading="batchDeleting"
                        size="sm"
                        color="danger"
                        @click="confirmBatchDelete"
                      >
                        <template #icon>
                          <IconDeleteBin />
                        </template>
                        批量删除
                      </VButton>
                    </div>

                    <div class="safe-box-route-rule-list">
                      <article
                        v-for="rule in pagedSelectedRouteRules"
                        :key="rule.metadata?.name"
                        class="safe-box-route-rule"
                      >
                        <div class="safe-box-route-rule__main">
                          <div class="safe-box-route-rule__heading">
                            <label
                              v-permission="['plugin:safebox:rule:manage']"
                              class="safe-box-check safe-box-route-rule__check"
                              @click.stop
                            >
                              <input
                                :checked="isRouteRuleSelected(rule)"
                                :disabled="batchDeleting"
                                type="checkbox"
                                @change="(event) => toggleRouteRuleSelection(rule, event)"
                              />
                              <span class="safe-box-route-rule__check-text">选择规则</span>
                            </label>
                            <VStatusDot
                              :state="rule.spec?.enabled === false ? 'default' : 'success'"
                              :text="rule.spec?.enabled === false ? '停用' : '启用'"
                            />
                            <span class="safe-box-route-rule__hit" :class="routeRuleHitClass(rule)">
                              {{ routeRuleHitText(rule) }}
                            </span>
                            <span class="safe-box-route-rule__target">
                              {{ formatTargetType(rule) }}
                            </span>
                            <h4 class="safe-box-route-rule__title">{{ ruleDisplayName(rule) }}</h4>
                          </div>
                          <p v-if="rule.spec?.description" class="safe-box-route-rule__description">
                            {{ rule.spec.description }}
                          </p>
                          <code class="safe-box-route-rule__pattern">
                            {{ primaryPatternForRoute(rule, selectedRouteRow) }}
                          </code>
                        </div>

                        <dl class="safe-box-route-rule__meta">
                          <div>
                            <dt>优先级</dt>
                            <dd>{{ rule.spec?.priority ?? 0 }}</dd>
                          </div>
                          <div>
                            <dt>有效期</dt>
                            <dd>{{ formatTtl(rule.spec?.ttlSeconds) }}</dd>
                          </div>
                          <div>
                            <dt>更新时间</dt>
                            <dd>{{ rule.spec?.updateTime || '-' }}</dd>
                          </div>
                        </dl>

                        <div
                          v-permission="['plugin:safebox:rule:manage']"
                          class="safe-box-route-rule__ops"
                        >
                          <VSwitch
                            :model-value="rule.spec?.enabled !== false"
                            :loading="togglingName === rule.metadata?.name"
                            @change="(enabled) => handleToggle(rule, enabled)"
                          />
                          <VButton
                            size="sm"
                            color="neutral"
                            variant="solid"
                            @click="openEditModal(rule)"
                          >
                            <template #icon>
                              <IconRiPencilFill />
                            </template>
                            编辑
                          </VButton>
                          <VButton
                            v-if="urlPwdEnabled"
                            :loading="permanentLinkLoadingName === rule.metadata?.name"
                            size="sm"
                            color="neutral"
                            variant="solid"
                            @click="handleCopyPermanentLink(rule)"
                          >
                            <template #icon>
                              <IconLink />
                            </template>
                            获取免密链接
                          </VButton>
                          <SafeBoxRuleAccessActions :rule="rule" @changed="refreshRuleState" />
                          <VButton
                            :loading="deletingName === rule.metadata?.name"
                            size="sm"
                            color="danger"
                            @click="confirmDelete(rule)"
                          >
                            <template #icon>
                              <IconDeleteBin />
                            </template>
                            删除
                          </VButton>
                        </div>
                      </article>
                    </div>

                    <div
                      v-if="selectedRouteRuleTotal > routeRulePageSize"
                      class="safe-box-route-rule-pagination"
                    >
                      <VPagination
                        v-model:page="routeRulePage"
                        v-model:size="routeRulePageSize"
                        :size-options="ROUTE_RULE_PAGE_SIZE_OPTIONS"
                        :total="selectedRouteRuleTotal"
                        :total-label="`共 ${selectedRouteRuleTotal} 条当前路径规则`"
                      />
                    </div>
                  </template>

                  <p v-else class="safe-box-route-rule-empty">当前路径没有直属规则。</p>
                </section>

                <section class="safe-box-route-rule-section">
                  <div class="safe-box-route-rule-section__head">
                    <div>
                      <h4 class="safe-box-route-rule-section__title">其他路径或对象的命中规则</h4>
                      <p class="safe-box-route-rule-section__description">
                        后端返回的全部候选，包含父路径、其他保护对象及当前筛选之外的规则。
                      </p>
                    </div>
                    <span class="safe-box-route-rule-section__count">
                      {{ selectedRouteOtherRuleTotal }} 条
                    </span>
                  </div>

                  <div v-if="selectedRouteOtherRuleTotal" class="safe-box-route-rule-list">
                    <article
                      v-for="match in selectedRouteOtherRuleMatches"
                      :key="`other-${match.ruleName}`"
                      class="safe-box-route-rule safe-box-route-rule--inherited"
                    >
                      <div class="safe-box-route-rule__main">
                        <div class="safe-box-route-rule__heading">
                          <VStatusDot
                            :state="previewMatchState(match)"
                            :text="previewMatchStatusText(match)"
                          />
                          <span
                            class="safe-box-route-rule__hit"
                            :class="routeRuleMatchHitClass(match)"
                          >
                            {{ routeRuleMatchHitText(match) }}
                          </span>
                          <h4 class="safe-box-route-rule__title">
                            {{ previewRuleDisplayName(match) }}
                          </h4>
                        </div>
                        <p v-if="match.description" class="safe-box-route-rule__description">
                          {{ match.description }}
                        </p>
                        <code class="safe-box-route-rule__pattern">
                          {{ match.matchedPattern }}
                        </code>
                      </div>

                      <dl class="safe-box-route-rule__meta">
                        <div>
                          <dt>优先级</dt>
                          <dd>{{ match.priority }}</dd>
                        </div>
                        <div>
                          <dt>来源路径</dt>
                          <dd>{{ match.sourcePath }}</dd>
                        </div>
                        <div>
                          <dt>保护对象</dt>
                          <dd>{{ targetTypeLabel(match.targetType) }}</dd>
                        </div>
                      </dl>
                    </article>
                  </div>

                  <p v-else class="safe-box-route-rule-empty">
                    {{
                      selectedRoutePreviewLoading ||
                      selectedRoutePreviewError ||
                      !selectedRoutePreviewPath
                        ? '暂无可确认的匹配结果。'
                        : '没有其他规则命中该路径。'
                    }}
                  </p>
                </section>
              </div>
            </aside>
          </div>

          <div v-if="rulesTotal > 0" class="safe-box-workspace-footer">
            <span> 共 {{ rulesTotal }} 条规则，{{ protectedRoutesCount }} 个路径节点 </span>
            <span v-if="isRuleListTruncated" class="safe-box-workspace-footer__warning">
              已加载前 {{ rules.items.length }} 条，可用搜索缩小范围
            </span>
          </div>
        </template>
      </template>
    </VCard>

    <VModal
      v-model:visible="modalVisible"
      :title="isEditing ? '编辑保险箱规则' : '新建保险箱规则'"
      :width="780"
      @close="closeModal"
    >
      <form class="safe-box-form safe-box-rule-form" @submit.prevent="handleSubmit">
        <section class="safe-box-rule-form__card">
          <header class="safe-box-rule-form__head">
            <div>
              <h4>基础信息</h4>
              <p>规则名称会展示在控制台；保护对象决定规则的匹配范围。</p>
            </div>
            <span v-if="isEditing" class="safe-box-rule-form__tag">编辑中</span>
          </header>

          <div class="safe-box-form__grid">
            <label class="safe-box-field">
              <span class="safe-box-field__label">规则名称</span>
              <input
                v-model="form.displayName"
                class="safe-box-input"
                maxlength="80"
                placeholder="例如：私密页面"
              />
            </label>

            <label class="safe-box-field">
              <span class="safe-box-field__label">保护对象</span>
              <select v-model="form.targetType" class="safe-box-input safe-box-select">
                <option
                  v-for="option in TARGET_TYPE_OPTIONS"
                  :key="option.value"
                  :value="option.value"
                >
                  {{ option.label }}
                </option>
              </select>
            </label>

            <label class="safe-box-field">
              <span class="safe-box-field__label">优先级</span>
              <input v-model.number="form.priority" class="safe-box-input" min="0" type="number" />
              <span class="safe-box-field__help">数值越大越优先命中该路径。</span>
            </label>

            <label class="safe-box-field">
              <span class="safe-box-field__label">解锁有效期（秒）</span>
              <input
                v-model.number="form.ttlSeconds"
                class="safe-box-input"
                max="604800"
                min="0"
                type="number"
              />
              <span class="safe-box-field__help"
                >{{ isEditing ? '填 0 保留已有有效期。' : '填 0 使用插件全局默认值。' }} 自定义范围
                60–604800 秒。</span
              >
            </label>

            <label class="safe-box-field safe-box-field--switch">
              <span class="safe-box-rule-form__switch-text">
                <span class="safe-box-field__label">启用规则</span>
                <small>关闭后规则保留但不再拦截访问。</small>
              </span>
              <VSwitch v-model="form.enabled" />
            </label>
          </div>
        </section>

        <section class="safe-box-rule-form__card">
          <header class="safe-box-rule-form__head">
            <div>
              <h4>保护范围</h4>
              <p>每行一个路径，按优先级与匹配精度决定最终生效的规则。</p>
            </div>
          </header>

          <label class="safe-box-field">
            <span class="safe-box-field__label">保护路径</span>
            <textarea
              v-model="form.pathPatternsText"
              class="safe-box-textarea safe-box-rule-form__code"
              :readonly="form.targetType === 'SITE'"
              placeholder="/private-page&#10;/upload/private"
              rows="5"
            ></textarea>
            <span class="safe-box-field__help">
              每行一个路径；全站私密固定使用 <code>/**</code>，也支持
              <code>*</code>、<code>**</code>、<code>?</code>。
            </span>
          </label>

          <label v-if="form.targetType === 'SITE'" class="safe-box-field">
            <span class="safe-box-field__label">自定义排除路径</span>
            <textarea
              v-model="form.excludePathPatternsText"
              class="safe-box-textarea safe-box-rule-form__code"
              placeholder="/public/**&#10;/about"
              rows="4"
            ></textarea>
            <span class="safe-box-field__help">
              内置已排除 <code>/safebox/**</code>、<code>/apis/**</code>、<code>/console/**</code>
              等系统路径。
            </span>
          </label>
        </section>

        <section class="safe-box-rule-form__card">
          <header class="safe-box-rule-form__head">
            <div>
              <h4>访问与提示</h4>
              <p>密码用于访客解锁资源；公开说明会显示在解锁页。</p>
            </div>
          </header>

          <label class="safe-box-field">
            <span class="safe-box-field__label">
              访问密码
              <small v-if="isEditing">留空表示保留旧密码</small>
            </span>
            <div class="safe-box-password-input">
              <input
                v-model="form.password"
                autocomplete="new-password"
                class="safe-box-input"
                placeholder="输入访问资源时需要校验的密码"
                :type="passwordVisible ? 'text' : 'password'"
              />
              <button
                class="safe-box-password-input__toggle"
                type="button"
                :aria-label="passwordVisible ? '隐藏访问密码' : '显示访问密码'"
                :title="passwordVisible ? '隐藏访问密码' : '显示访问密码'"
                @click.stop="passwordVisible = !passwordVisible"
              >
                <IconEyeOff v-if="passwordVisible" />
                <IconEye v-else />
              </button>
            </div>
          </label>

          <label class="safe-box-field">
            <span class="safe-box-field__label">公开解锁说明</span>
            <textarea
              v-model="form.description"
              class="safe-box-textarea"
              maxlength="500"
              placeholder="展示给访客的解锁提示，请勿填写内部备注或密码"
              rows="3"
            ></textarea>
            <span class="safe-box-field__help">此内容会显示在公开解锁页。</span>
          </label>
        </section>
      </form>

      <template #footer>
        <div class="safe-box-modal-footer safe-box-rule-form__footer">
          <span class="safe-box-rule-form__footer-hint">
            保存后立即生效，已解锁的访客需要重新验证。
          </span>
          <div class="safe-box-rule-form__footer-actions">
            <VButton color="neutral" variant="solid" @click="closeModal">取消</VButton>
            <VButton :loading="saving" color="primary" @click="handleSubmit">
              {{ isEditing ? '保存修改' : '创建规则' }}
            </VButton>
          </div>
        </div>
      </template>
    </VModal>
  </div>
</template>

<style scoped>
.safe-box-console {
  min-height: 100%;
  padding: 24px;
  color: var(--ui-color-foreground);
}

.safe-box-console__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 18px;
}

.safe-box-console__title-wrap {
  display: flex;
  align-items: center;
  gap: 14px;
  min-width: 0;
}

.safe-box-console__icon {
  display: grid;
  width: 44px;
  height: 44px;
  place-items: center;
  color: var(--ui-color-success);
  background: color-mix(in oklab, var(--ui-color-success) 12%, transparent);
  border: 1px solid color-mix(in oklab, var(--ui-color-success) 12%, transparent);
  border-radius: 8px;
  flex: 0 0 auto;
}

.safe-box-console__icon svg {
  width: 22px;
  height: 22px;
}

.safe-box-console__title {
  margin: 0;
  font-size: 20px;
  font-weight: 650;
  line-height: 1.35;
}

.safe-box-console__subtitle {
  margin: 4px 0 0;
  color: var(--ui-color-foreground-muted);
  font-size: 13px;
  line-height: 1.5;
}

.safe-box-console__actions,
.safe-box-modal-footer {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 10px;
  flex-wrap: wrap;
}

.safe-box-console__summary {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
  margin-bottom: 12px;
}

.safe-box-stat {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.safe-box-stat__label {
  color: var(--ui-color-foreground-muted);
  font-size: 13px;
}

.safe-box-stat__value {
  font-size: 22px;
  font-weight: 700;
}

.safe-box-stat__value--success {
  color: var(--ui-color-success);
}

.safe-box-stat__value--muted {
  color: var(--ui-color-foreground-muted);
}

.safe-box-stat__value--route {
  color: var(--ui-color-primary);
}

.safe-box-match-preview-card {
  margin-bottom: 12px;
}

.safe-box-match-preview {
  display: grid;
  gap: 14px;
}

.safe-box-match-preview__head,
.safe-box-match-preview__input-row,
.safe-box-match-preview__summary,
.safe-box-match-preview__item {
  display: grid;
  gap: 12px;
}

.safe-box-match-preview__head {
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: start;
}

.safe-box-match-preview__input-row {
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: end;
}

.safe-box-match-preview__field {
  min-width: 0;
}

.safe-box-match-preview__body {
  min-width: 0;
}

.safe-box-match-preview__loading {
  display: grid;
  min-height: 120px;
  place-items: center;
}

.safe-box-match-preview__summary {
  grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr) 110px;
  align-items: start;
  padding: 12px;
  color: var(--ui-color-foreground-secondary);
  background: var(--ui-color-surface-subtle);
  border: 1px solid color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
  border-radius: 8px;
}

.safe-box-match-preview__summary--empty {
  background: var(--ui-color-surface-subtle);
  border-color: var(--ui-color-surface-fill);
}

.safe-box-match-preview__label {
  display: block;
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
  line-height: 1.4;
}

.safe-box-match-preview__path,
.safe-box-match-preview__final {
  display: block;
  max-width: 100%;
  margin-top: 4px;
  overflow: hidden;
  color: var(--ui-color-foreground);
  font-size: 13px;
  line-height: 1.5;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.safe-box-match-preview__path {
  font-family:
    ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', 'Courier New',
    monospace;
}

.safe-box-match-preview__list {
  display: grid;
  gap: 10px;
  margin-top: 10px;
}

.safe-box-match-preview__item {
  grid-template-columns: minmax(0, 1fr) minmax(320px, 0.8fr);
  align-items: start;
  padding: 12px;
  background: var(--ui-color-surface);
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 8px;
}

.safe-box-match-preview__item--final {
  background: color-mix(in oklab, var(--ui-color-success) 8%, transparent);
  border-color: color-mix(in oklab, var(--ui-color-success) 12%, transparent);
}

.safe-box-match-preview__item-main {
  min-width: 0;
}

.safe-box-match-preview__item-head {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.safe-box-match-preview__rank {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 30px;
  height: 24px;
  padding: 0 7px;
  color: var(--ui-color-primary);
  background: color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
  border: 1px solid color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
  border-radius: 999px;
  font-size: 12px;
  font-weight: 700;
  line-height: 1;
  flex: 0 0 auto;
}

.safe-box-match-preview__name {
  margin: 0;
  overflow: hidden;
  color: var(--ui-color-foreground);
  font-size: 14px;
  font-weight: 650;
  line-height: 1.45;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.safe-box-match-preview__meta {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin: 0;
}

.safe-box-match-preview__meta div {
  min-width: 0;
}

.safe-box-match-preview__meta dt {
  color: var(--ui-color-foreground-subtle);
  font-size: 12px;
  line-height: 1.4;
}

.safe-box-match-preview__meta dd {
  margin: 4px 0 0;
  overflow: hidden;
  color: var(--ui-color-foreground-secondary);
  font-size: 13px;
  line-height: 1.45;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.safe-box-match-preview__notice {
  margin: 0;
  padding: 12px;
  color: var(--ui-color-foreground-muted);
  background: var(--ui-color-surface-subtle);
  border: 1px dashed var(--ui-color-border-strong);
  border-radius: 8px;
  font-size: 13px;
  line-height: 1.6;
}

.safe-box-match-preview__notice--error {
  color: var(--ui-color-danger);
  background: color-mix(in oklab, var(--ui-color-danger) 12%, transparent);
  border-color: color-mix(in oklab, var(--ui-color-danger) 12%, transparent);
}

.safe-box-route-workspace-card {
  margin-bottom: 12px;
}

.safe-box-workspace-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.safe-box-section-heading__title {
  margin: 0;
  font-size: 15px;
  font-weight: 650;
  line-height: 1.4;
}

.safe-box-section-heading__description {
  margin: 4px 0 0;
  color: var(--ui-color-foreground-muted);
  font-size: 13px;
  line-height: 1.5;
}

.safe-box-route-tree {
  display: grid;
  align-content: start;
  gap: 3px;
  padding: 8px;
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 8px;
  background: var(--ui-color-surface-subtle);
}

.safe-box-route-tree__head {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 10px;
  padding: 2px 10px 6px 54px;
  color: var(--ui-color-foreground-subtle);
  font-size: 11px;
  font-weight: 650;
  line-height: 1.4;
}

.safe-box-route-row {
  display: grid;
  grid-template-columns: 24px minmax(0, 1fr);
  gap: 6px;
  align-items: center;
  min-height: 38px;
  padding: 5px 8px;
  padding-left: calc(8px + var(--safe-box-route-depth) * 20px);
  color: inherit;
  border: 1px solid transparent;
  border-radius: 8px;
  background: transparent;
  transition:
    background-color 0.16s ease,
    border-color 0.16s ease,
    transform 0.16s ease;
}

.safe-box-route-row:hover,
.safe-box-route-row:focus-within {
  border-color: color-mix(in oklab, var(--ui-color-primary) 30%, transparent);
  background: var(--ui-color-surface-subtle);
}

.safe-box-route-row--active {
  border-color: color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
  background: var(--ui-color-surface);
  box-shadow: inset 3px 0 0 var(--ui-color-primary);
}

.safe-box-route-row__toggle,
.safe-box-route-row__select {
  border: 0;
  outline: none;
}

.safe-box-route-row__toggle {
  position: relative;
  display: grid;
  width: 24px;
  height: 28px;
  padding: 0;
  place-items: center;
  color: var(--ui-color-foreground-muted);
  background: transparent;
  border-radius: 6px;
  cursor: pointer;
  flex: 0 0 auto;
  transition:
    background-color 0.16s ease,
    color 0.16s ease;
}

.safe-box-route-row__toggle:hover,
.safe-box-route-row__toggle:focus-visible {
  color: var(--ui-color-primary);
  background: color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
}

.safe-box-route-row__toggle::before {
  width: 0;
  height: 0;
  content: '';
  border-top: 5px solid transparent;
  border-bottom: 5px solid transparent;
  border-left: 6px solid currentColor;
  transform: rotate(0deg);
  transition: transform 0.16s ease;
}

.safe-box-route-row__toggle--expanded::before {
  transform: rotate(90deg);
}

.safe-box-route-row__toggle--empty {
  visibility: hidden;
  pointer-events: none;
}

.safe-box-route-row__select {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 10px;
  align-items: center;
  width: 100%;
  min-width: 0;
  padding: 0;
  color: inherit;
  text-align: left;
  background: transparent;
  cursor: pointer;
  transition: transform 0.16s ease;
}

.safe-box-route-row__select:active {
  transform: translateY(1px);
}

.safe-box-route-row__select:focus-visible {
  border-radius: 6px;
  box-shadow: 0 0 0 3px color-mix(in oklab, var(--ui-color-primary) 14%, transparent);
}

.safe-box-route-row__path {
  display: flex;
  align-items: center;
  min-width: 0;
}

.safe-box-route-row__rail {
  width: 14px;
  height: 1px;
  margin-right: 6px;
  background: var(--ui-color-border-strong);
  flex: 0 0 auto;
}

.safe-box-route-row__rail--root {
  background: transparent;
}

.safe-box-route-row__marker {
  display: grid;
  width: 22px;
  height: 22px;
  margin-right: 8px;
  place-items: center;
  color: var(--ui-color-primary);
  background: color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
  border: 1px solid color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
  border-radius: 6px;
  flex: 0 0 auto;
}

.safe-box-route-row__marker svg {
  width: 14px;
  height: 14px;
}

.safe-box-route-row__label {
  overflow: hidden;
  color: var(--ui-color-foreground);
  font-family:
    ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', 'Courier New',
    monospace;
  font-size: 13px;
  font-weight: 650;
  line-height: 1.6;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.safe-box-route-row__meta {
  display: flex;
  align-items: center;
  min-width: 0;
  gap: 8px;
  justify-content: flex-end;
  flex-wrap: wrap;
}

.safe-box-route-row__count {
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
  line-height: 1.5;
}

.safe-box-route-workspace {
  display: grid;
  grid-template-columns: minmax(320px, 0.78fr) minmax(0, 1.6fr);
  gap: 18px;
  align-items: start;
}

.safe-box-route-detail {
  min-width: 0;
  padding: 16px;
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 8px;
  background: var(--ui-color-surface);
}

.safe-box-route-detail__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 14px;
}

.safe-box-route-detail__title-wrap {
  display: flex;
  align-items: flex-start;
  min-width: 0;
  gap: 10px;
}

.safe-box-route-detail__marker {
  display: grid;
  width: 22px;
  height: 22px;
  margin-top: 8px;
  place-items: center;
  color: var(--ui-color-primary);
  flex: 0 0 auto;
}

.safe-box-route-detail__marker svg {
  width: 18px;
  height: 18px;
}

.safe-box-route-detail__label {
  display: block;
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
  line-height: 1.4;
}

.safe-box-route-crumbs {
  display: flex;
  align-items: center;
  gap: 5px;
  margin-top: 2px;
  min-width: 0;
  flex-wrap: wrap;
}

.safe-box-route-crumbs__item {
  max-width: 160px;
  padding: 0;
  overflow: hidden;
  color: var(--ui-color-foreground-secondary);
  font-family:
    ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', 'Courier New',
    monospace;
  font-size: 12px;
  font-weight: 650;
  line-height: 1.5;
  text-overflow: ellipsis;
  white-space: nowrap;
  background: transparent;
  border: 0;
  cursor: pointer;
}

.safe-box-route-crumbs__item:hover,
.safe-box-route-crumbs__item:focus-visible {
  color: var(--ui-color-primary);
  outline: none;
}

.safe-box-route-crumbs__item--current {
  color: var(--ui-color-foreground);
  cursor: default;
}

.safe-box-route-crumbs__separator {
  color: var(--ui-color-border-strong);
  font-size: 12px;
  line-height: 1.5;
}

.safe-box-route-detail__title {
  margin: 2px 0 0;
  overflow-wrap: anywhere;
  color: var(--ui-color-foreground);
  font-family:
    ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', 'Courier New',
    monospace;
  font-size: 16px;
  font-weight: 700;
  line-height: 1.45;
}

.safe-box-route-detail__context {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
  line-height: 1.5;
  flex-wrap: wrap;
}

.safe-box-route-detail__context > span {
  padding: 2px 7px;
  background: var(--ui-color-surface-subtle);
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 999px;
}

.safe-box-toolbar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 16px;
  flex-wrap: wrap;
}

.safe-box-workspace-head .safe-box-toolbar {
  justify-content: flex-end;
  flex: 1 1 620px;
  margin-bottom: 0;
}

.safe-box-workspace-head .safe-box-search {
  max-width: 420px;
}

.safe-box-search {
  position: relative;
  flex: 1 1 280px;
  min-width: 220px;
}

.safe-box-search svg {
  position: absolute;
  top: 50%;
  left: 12px;
  width: 16px;
  height: 16px;
  color: var(--ui-color-foreground-subtle);
  transform: translateY(-50%);
  pointer-events: none;
}

.safe-box-input,
.safe-box-select,
.safe-box-textarea {
  width: 100%;
  color: var(--ui-color-foreground);
  background: var(--ui-color-surface);
  border: 1px solid var(--ui-color-border-strong);
  border-radius: 6px;
  outline: none;
  transition:
    border-color 0.15s ease,
    box-shadow 0.15s ease;
}

.safe-box-input,
.safe-box-select {
  height: 36px;
  padding: 0 12px;
}

.safe-box-search__input {
  width: 100%;
  padding: 0 12px 0 40px;
}

.safe-box-password-input {
  position: relative;
  display: flex;
  align-items: center;
  min-width: 0;
}

.safe-box-password-input .safe-box-input {
  padding-right: 42px;
}

.safe-box-password-input__toggle {
  position: absolute;
  top: 50%;
  right: 4px;
  display: grid;
  width: 30px;
  height: 30px;
  padding: 0;
  place-items: center;
  color: var(--ui-color-foreground-muted);
  cursor: pointer;
  background: transparent;
  border: 0;
  border-radius: 6px;
  transform: translateY(-50%);
}

.safe-box-password-input__toggle:hover,
.safe-box-password-input__toggle:focus-visible {
  color: var(--ui-color-success);
  background: color-mix(in oklab, var(--ui-color-success) 12%, transparent);
  outline: none;
}

.safe-box-password-input__toggle svg {
  width: 16px;
  height: 16px;
}

.safe-box-search:focus-within svg {
  color: var(--ui-color-success);
}

.safe-box-textarea {
  padding: 10px 12px;
  resize: vertical;
  line-height: 1.6;
}

.safe-box-input:focus,
.safe-box-select:focus,
.safe-box-textarea:focus {
  border-color: var(--ui-color-success);
  box-shadow: 0 0 0 3px color-mix(in oklab, var(--ui-color-success) 14%, transparent);
}

.safe-box-select {
  width: 132px;
}

.safe-box-loading {
  display: grid;
  min-height: 260px;
  place-items: center;
}

.safe-box-route-rule-list {
  display: grid;
  gap: 12px;
}

.safe-box-route-bulkbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  min-height: 42px;
  padding: 8px 10px;
  color: var(--ui-color-foreground-secondary);
  background: var(--ui-color-surface-subtle);
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 8px;
  flex-wrap: wrap;
}

.safe-box-route-bulkbar__check {
  font-weight: 650;
}

.safe-box-route-bulkbar__summary {
  margin-left: auto;
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
  line-height: 1.5;
}

.safe-box-route-rule-stack {
  display: grid;
  gap: 14px;
}

.safe-box-route-rule-section {
  display: grid;
  gap: 10px;
}

.safe-box-route-rule-section__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  min-width: 0;
}

.safe-box-route-rule-section__title {
  margin: 0;
  color: var(--ui-color-foreground);
  font-size: 14px;
  font-weight: 650;
  line-height: 1.45;
}

.safe-box-route-rule-section__description {
  margin: 2px 0 0;
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
  line-height: 1.5;
}

.safe-box-route-rule-section__count {
  padding: 2px 7px;
  color: var(--ui-color-foreground-secondary);
  background: var(--ui-color-surface-subtle);
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 999px;
  font-size: 12px;
  line-height: 1.5;
  white-space: nowrap;
  flex: 0 0 auto;
}

.safe-box-route-rule-empty {
  margin: 0;
  padding: 12px;
  color: var(--ui-color-foreground-muted);
  background: var(--ui-color-surface-subtle);
  border: 1px dashed var(--ui-color-border-strong);
  border-radius: 8px;
  font-size: 13px;
  line-height: 1.6;
}

.safe-box-route-rule-pagination {
  display: flex;
  justify-content: flex-end;
  padding-top: 2px;
}

.safe-box-route-rule {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(210px, 0.5fr);
  gap: 14px 18px;
  align-items: start;
  padding: 14px;
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 8px;
  background: var(--ui-color-surface);
}

.safe-box-route-rule--inherited {
  background: var(--ui-color-surface-subtle);
  border-color: color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
}

.safe-box-route-rule__main {
  min-width: 0;
}

.safe-box-route-rule__heading {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.safe-box-check {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  min-width: 0;
  color: var(--ui-color-foreground-secondary);
  font-size: 12px;
  line-height: 1.5;
  cursor: pointer;
}

.safe-box-check input {
  width: 15px;
  height: 15px;
  margin: 0;
  accent-color: var(--ui-color-primary);
  cursor: pointer;
  flex: 0 0 auto;
}

.safe-box-check input:disabled {
  cursor: not-allowed;
}

.safe-box-route-rule__check {
  flex: 0 0 auto;
}

.safe-box-route-rule__check-text {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  white-space: nowrap;
  border: 0;
  clip: rect(0 0 0 0);
}

.safe-box-route-rule__title {
  margin: 0;
  overflow: hidden;
  font-size: 15px;
  font-weight: 650;
  line-height: 1.4;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.safe-box-route-rule__hit {
  padding: 2px 7px;
  color: var(--ui-color-foreground-secondary);
  background: var(--ui-color-surface-subtle);
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 999px;
  font-size: 12px;
  font-weight: 650;
  line-height: 1.4;
  white-space: nowrap;
  flex: 0 0 auto;
}

.safe-box-route-rule__hit--final {
  color: var(--ui-color-success);
  background: color-mix(in oklab, var(--ui-color-success) 12%, transparent);
  border-color: color-mix(in oklab, var(--ui-color-success) 12%, transparent);
}

.safe-box-route-rule__hit--inactive {
  color: var(--ui-color-foreground-muted);
  background: var(--ui-color-surface-muted);
  border-color: var(--ui-color-surface-fill);
}

.safe-box-route-rule__target {
  padding: 2px 7px;
  color: var(--ui-color-primary);
  background: color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
  border: 1px solid color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
  border-radius: 999px;
  font-size: 12px;
  font-weight: 650;
  line-height: 1.4;
  white-space: nowrap;
  flex: 0 0 auto;
}

.safe-box-route-rule__description {
  margin: 8px 0 0;
  color: var(--ui-color-foreground-muted);
  font-size: 13px;
  line-height: 1.6;
}

.safe-box-route-rule__pattern {
  display: inline-block;
  max-width: 100%;
  margin-top: 10px;
  padding: 3px 7px;
  overflow: hidden;
  color: var(--ui-color-foreground);
  background: color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
  border: 1px solid color-mix(in oklab, var(--ui-color-primary) 12%, transparent);
  border-radius: 6px;
  font-family:
    ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', 'Courier New',
    monospace;
  font-size: 12px;
  line-height: 1.5;
  text-overflow: ellipsis;
  white-space: nowrap;
  word-break: break-all;
}

.safe-box-route-rule__meta {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin: 0;
}

.safe-box-route-rule__meta div {
  min-width: 0;
}

.safe-box-route-rule__meta dt {
  color: var(--ui-color-foreground-subtle);
  font-size: 12px;
  line-height: 1.4;
}

.safe-box-route-rule__meta dd {
  margin: 4px 0 0;
  overflow: hidden;
  color: var(--ui-color-foreground-secondary);
  font-size: 13px;
  line-height: 1.45;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.safe-box-route-rule__ops {
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: 8px;
  grid-column: 1 / -1;
}

.safe-box-workspace-footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  color: var(--ui-color-foreground-muted);
  font-size: 13px;
  padding-top: 16px;
}

.safe-box-workspace-footer__warning {
  color: var(--ui-color-warning);
}

.safe-box-form {
  display: grid;
  gap: 16px;
}

.safe-box-form__grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.safe-box-field {
  display: grid;
  gap: 7px;
}

.safe-box-field__label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  color: var(--ui-color-foreground-secondary);
  font-size: 13px;
  font-weight: 550;
}

.safe-box-field__label small,
.safe-box-field__help {
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
  font-weight: 400;
}

.safe-box-field__help code {
  padding: 1px 4px;
  color: var(--ui-color-success);
  background: color-mix(in oklab, var(--ui-color-success) 12%, transparent);
  border-radius: 4px;
}

.safe-box-rule-form {
  gap: 14px;
}

.safe-box-rule-form__card {
  display: grid;
  gap: 12px;
  padding: 14px;
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 10px;
  background: var(--ui-color-surface);
}

.safe-box-rule-form__head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.safe-box-rule-form__head h4 {
  margin: 0;
  color: var(--ui-color-foreground);
  font-size: 14px;
  font-weight: 650;
  line-height: 22px;
}

.safe-box-rule-form__head p {
  margin: 2px 0 0;
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
  line-height: 18px;
}

.safe-box-rule-form__tag {
  flex: 0 0 auto;
  padding: 1px 8px;
  color: var(--ui-color-success);
  background: color-mix(in oklab, var(--ui-color-success) 12%, transparent);
  border: 1px solid color-mix(in oklab, var(--ui-color-success) 12%, transparent);
  border-radius: 999px;
  font-size: 12px;
  line-height: 18px;
  white-space: nowrap;
}

.safe-box-rule-form .safe-box-field {
  gap: 6px;
}

.safe-box-rule-form .safe-box-field__label {
  color: var(--ui-color-foreground-secondary);
  font-size: 12px;
  font-weight: 600;
  line-height: 18px;
}

.safe-box-rule-form .safe-box-input,
.safe-box-rule-form .safe-box-textarea {
  font-size: 13px;
}

.safe-box-rule-form .safe-box-select {
  width: 100%;
}

.safe-box-rule-form select.safe-box-input {
  appearance: none;
  padding-right: 32px;
  background-image: url("data:image/svg+xml;charset=utf-8,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 12 12' fill='none' stroke='%236b7280' stroke-width='1.6'%3E%3Cpath d='M2.5 4.5 6 8l3.5-3.5'/%3E%3C/svg%3E");
  background-repeat: no-repeat;
  background-position: right 10px center;
  background-size: 12px 12px;
}

.safe-box-rule-form .safe-box-rule-form__code {
  font-family:
    ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', 'Courier New',
    monospace;
  font-size: 12px;
  line-height: 1.7;
}

.safe-box-rule-form .safe-box-field--switch {
  display: flex;
  grid-column: 1 / -1;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 12px;
  border: 1px solid var(--ui-color-surface-fill);
  border-radius: 8px;
  background: var(--ui-color-surface-subtle);
}

.safe-box-rule-form__switch-text {
  display: grid;
  gap: 2px;
}

.safe-box-rule-form__switch-text small {
  color: var(--ui-color-foreground-muted);
  font-size: 12px;
  font-weight: 400;
  line-height: 18px;
}

.safe-box-modal-footer.safe-box-rule-form__footer {
  justify-content: space-between;
}

.safe-box-rule-form__footer-hint {
  color: var(--ui-color-foreground-subtle);
  font-size: 12px;
  line-height: 18px;
}

.safe-box-rule-form__footer-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

@media (max-width: 960px) {
  .safe-box-console {
    padding: 16px;
  }

  .safe-box-console__header,
  .safe-box-match-preview__item,
  .safe-box-route-rule {
    align-items: stretch;
    grid-template-columns: 1fr;
  }

  .safe-box-console__header,
  .safe-box-workspace-head {
    flex-direction: column;
  }

  .safe-box-console__actions,
  .safe-box-route-rule__ops,
  .safe-box-route-rule-pagination,
  .safe-box-workspace-footer {
    justify-content: flex-start;
  }

  .safe-box-form__grid,
  .safe-box-match-preview__summary,
  .safe-box-console__summary {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .safe-box-match-preview__meta {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .safe-box-route-tree__head {
    display: none;
  }

  .safe-box-route-row__select {
    align-items: stretch;
    grid-template-columns: 1fr;
  }

  .safe-box-route-row__meta {
    justify-content: flex-start;
  }

  .safe-box-route-workspace {
    grid-template-columns: 1fr;
  }

  .safe-box-route-detail {
    padding: 14px;
  }
}

@media (max-width: 640px) {
  .safe-box-toolbar {
    align-items: stretch;
  }

  .safe-box-search,
  .safe-box-select,
  .safe-box-toolbar .v-button {
    width: 100%;
  }

  .safe-box-route-detail__head,
  .safe-box-match-preview__head,
  .safe-box-match-preview__input-row,
  .safe-box-workspace-footer {
    align-items: stretch;
    flex-direction: column;
  }

  .safe-box-match-preview__head,
  .safe-box-match-preview__input-row,
  .safe-box-match-preview__summary,
  .safe-box-match-preview__meta {
    grid-template-columns: 1fr;
  }

  .safe-box-route-rule__meta {
    grid-template-columns: 1fr;
  }

  .safe-box-console__summary {
    grid-template-columns: 1fr;
  }

  .safe-box-route-rule__ops {
    flex-wrap: wrap;
  }

  .safe-box-form__grid {
    grid-template-columns: 1fr;
  }

  .safe-box-modal-footer.safe-box-rule-form__footer {
    align-items: stretch;
    flex-direction: column;
  }
}
</style>
