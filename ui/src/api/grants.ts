import { axiosInstance } from '@halo-dev/api-client'
import { ConsoleSafeboxMuyinSiteV1alpha1SafeBoxApi, type SafeBoxGrantRequest } from './generated'

const api = new ConsoleSafeboxMuyinSiteV1alpha1SafeBoxApi(undefined, '', axiosInstance)

export async function listGrants(ruleName: string, page = 1) {
  return (await api.safeboxGrantList({ ruleName, page, size: 20 })).data
}

export async function createGrant(safeBoxGrantRequest: SafeBoxGrantRequest) {
  return (await api.safeboxGrantCreate({ safeBoxGrantRequest })).data
}

export async function revokeGrant(name: string) {
  return (await api.safeboxGrantRevoke({ name })).data
}

export async function revokeRuleAccess(name: string) {
  return (await api.safeboxRuleRevokeAccess({ name })).data
}

export async function deleteGrant(name: string) {
  await axiosInstance.delete(
    `/apis/console.safebox.muyin.site/v1alpha1/grants/${encodeURIComponent(name)}/delete`,
  )
}
