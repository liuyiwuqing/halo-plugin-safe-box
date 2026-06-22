import { axiosInstance } from '@halo-dev/api-client'
import {
  ConsoleSafeboxMuyinSiteV1alpha1SafeBoxApi,
  type SafeBoxRule,
  type SafeBoxRuleList,
  type SafeBoxRuleRequest,
} from './generated'

const safeBoxRuleApi = new ConsoleSafeboxMuyinSiteV1alpha1SafeBoxApi(
  undefined,
  '',
  axiosInstance,
)

export type { SafeBoxRule, SafeBoxRuleList, SafeBoxRuleRequest }

export type ListResult<T> = Omit<SafeBoxRuleList, 'items'> & {
  items: T[]
}

export interface SafeBoxRuleListParams {
  page?: number
  size?: number
  keyword?: string
  enabled?: boolean | ''
  sort?: string[]
}

export interface SafeBoxRuleMatchPreviewItem {
  rank?: number
  finalHit?: boolean
  ruleName?: string
  displayName?: string
  description?: string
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
  })
  return data
}

export async function createSafeBoxRule(request: SafeBoxRuleRequest) {
  const { data } = await safeBoxRuleApi.safeboxRuleCreate({
    safeBoxRuleRequest: request,
  })
  return data
}

export async function updateSafeBoxRule(request: SafeBoxRuleRequest) {
  const { data } = await safeBoxRuleApi.safeboxRuleUpdate({
    safeBoxRuleRequest: request,
  })
  return data
}

export async function deleteSafeBoxRule(name: string) {
  const { data } = await safeBoxRuleApi.safeboxRuleDelete({ name })
  return data
}

export async function previewSafeBoxRuleMatch(path: string) {
  const { data } = await axiosInstance.get<SafeBoxRuleMatchPreview>(
    '/apis/console.safebox.muyin.site/v1alpha1/rules/match-preview',
    {
      params: {
        path,
      },
    },
  )
  return data
}
