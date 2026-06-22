import { axiosInstance } from '@halo-dev/api-client'
import {
  ConsoleSafeboxMuyinSiteV1alpha1SafeBoxApi,
  type SafeBoxRule as GeneratedSafeBoxRule,
  type SafeBoxRuleList,
  type SafeBoxRuleRequest as GeneratedSafeBoxRuleRequest,
} from './generated'

const safeBoxRuleApi = new ConsoleSafeboxMuyinSiteV1alpha1SafeBoxApi(
  undefined,
  '',
  axiosInstance,
)

export type SafeBoxRuleTargetType = 'ATTACHMENT' | 'ROUTE' | 'SITE'

export type SafeBoxRule = Omit<GeneratedSafeBoxRule, 'spec'> & {
  spec: GeneratedSafeBoxRule['spec'] & {
    targetType?: SafeBoxRuleTargetType
    excludePathPatterns?: string[]
  }
}

export type SafeBoxRuleRequest = GeneratedSafeBoxRuleRequest & {
  targetType?: SafeBoxRuleTargetType
  excludePathPatterns?: string[]
}

export type { SafeBoxRuleList }

export type ListResult<T> = Omit<SafeBoxRuleList, 'items'> & {
  items: T[]
}

export interface SafeBoxRuleListParams {
  page?: number
  size?: number
  keyword?: string
  enabled?: boolean | ''
  targetType?: SafeBoxRuleTargetType | ''
  sort?: string[]
}

export interface SafeBoxRuleMatchPreviewItem {
  rank?: number
  finalHit?: boolean
  ruleName?: string
  displayName?: string
  description?: string
  targetType?: SafeBoxRuleTargetType
  matchedPattern?: string
  sourcePath?: string
  priority?: number
  specificity?: number
}

export interface SafeBoxRuleMatchPreview {
  input?: string
  normalizedPath?: string
  matched?: boolean
  matches?: SafeBoxRuleMatchPreviewItem[]
}

export async function listSafeBoxRules(params: SafeBoxRuleListParams) {
  const { data } = await safeBoxRuleApi.safeboxRuleList({
    page: params.page,
    size: params.size,
    sort: params.sort,
    keyword: params.keyword,
    enabled: params.enabled === '' ? undefined : params.enabled,
    targetType: params.targetType === '' ? undefined : params.targetType,
  })
  return data as ListResult<SafeBoxRule>
}

export async function createSafeBoxRule(request: SafeBoxRuleRequest) {
  const { data } = await safeBoxRuleApi.safeboxRuleCreate({
    safeBoxRuleRequest: request,
  })
  return data as SafeBoxRule
}

export async function updateSafeBoxRule(request: SafeBoxRuleRequest) {
  const { data } = await safeBoxRuleApi.safeboxRuleUpdate({
    safeBoxRuleRequest: request,
  })
  return data as SafeBoxRule
}

export async function deleteSafeBoxRule(name: string) {
  const { data } = await safeBoxRuleApi.safeboxRuleDelete({ name })
  return data as SafeBoxRule
}

export async function previewSafeBoxRuleMatch(path: string, targetType?: SafeBoxRuleTargetType | '') {
  const { data } = await axiosInstance.get<SafeBoxRuleMatchPreview>(
    '/apis/console.safebox.muyin.site/v1alpha1/rules/match-preview',
    {
      params: {
        path,
        targetType: targetType || undefined,
      },
    },
  )
  return data
}
