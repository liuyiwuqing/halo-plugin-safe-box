import { axiosInstance } from '@halo-dev/api-client'
import {
  ConsoleSafeboxMuyinSiteV1alpha1SafeBoxApi,
  type Match as GeneratedSafeBoxRuleMatchPreviewItem,
  type SafeBoxRule as GeneratedSafeBoxRule,
  type SafeBoxRuleList,
  type SafeBoxRuleMatchPreview as GeneratedSafeBoxRuleMatchPreview,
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

export type SafeBoxRuleMatchPreviewItem = Omit<
  GeneratedSafeBoxRuleMatchPreviewItem,
  'targetType'
> & {
  targetType?: SafeBoxRuleTargetType
}

export type SafeBoxRuleMatchPreview = Omit<GeneratedSafeBoxRuleMatchPreview, 'matches'> & {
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
  const { data } = await safeBoxRuleApi.safeboxRuleMatchPreview({
    path,
    targetType: targetType || undefined,
  })
  return data as SafeBoxRuleMatchPreview
}

export interface SafeBoxUrlPwdRequest {
  path: string
}

export interface SafeBoxUrlPwdCreated {
  token: string
  url: string
}

export async function createSafeBoxUrlPwd(request: SafeBoxUrlPwdRequest) {
  const { data } = await axiosInstance.post(
    '/apis/console.safebox.muyin.site/v1alpha1/url-pwd/create',
    request,
  )
  return data as SafeBoxUrlPwdCreated
}

/** 查询 URL 密码模式是否已启用。 */
export async function fetchUrlPwdEnabled(): Promise<boolean> {
  try {
    const { data } = await axiosInstance.get<{ enabled: boolean }>(
      '/apis/console.safebox.muyin.site/v1alpha1/url-pwd/config',
    )
    return data?.enabled === true
  } catch {
    return false
  }
}
