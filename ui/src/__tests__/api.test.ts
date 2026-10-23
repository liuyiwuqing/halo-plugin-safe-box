import { describe, expect, it, vi } from 'vitest'

const apiClientMock = vi.hoisted(() => ({
  get: vi.fn(),
  request: vi.fn(),
}))

vi.mock('@halo-dev/api-client', () => ({
  axiosInstance: {
    defaults: {},
    get: apiClientMock.get,
    request: apiClientMock.request,
  },
}))

import { previewSafeBoxRuleMatch } from '../api'

describe('previewSafeBoxRuleMatch', () => {
  it('uses the generated match-preview client operation', async () => {
    apiClientMock.get.mockResolvedValueOnce({
      data: {
        input: '/private',
        matched: false,
      },
    })
    apiClientMock.request.mockResolvedValueOnce({
      data: {
        input: '/private',
        matched: true,
      },
    })

    const result = await previewSafeBoxRuleMatch('/private', 'ATTACHMENT')

    expect(result).toEqual({
      input: '/private',
      matched: true,
    })
    expect(apiClientMock.get).not.toHaveBeenCalled()
    expect(apiClientMock.request).toHaveBeenCalledWith(
      expect.objectContaining({
        method: 'GET',
        url: '/apis/console.safebox.muyin.site/v1alpha1/rules/match-preview?path=%2Fprivate&targetType=ATTACHMENT',
      }),
    )
  })
})
