import { describe, expect, it, vi, beforeEach } from 'vitest'
import { effectScope, ref } from 'vue'
import type { SafeBoxRuleMatchPreview } from '../api'
import { useRuleMatchPreview } from '../views/console/use-rule-match-preview'

const previewApi = vi.hoisted(() => vi.fn())
vi.mock('../api', () => ({ previewSafeBoxRuleMatch: previewApi }))

function deferred<T>() {
  let resolve!: (value: T) => void
  let reject!: (reason: Error) => void
  const promise = new Promise<T>((res, rej) => {
    resolve = res
    reject = rej
  })
  return { promise, resolve, reject }
}

describe('authoritative rule preview', () => {
  beforeEach(() => {
    previewApi.mockReset()
  })

  it('queries all rule types and clears stale results when the path changes', async () => {
    previewApi.mockResolvedValue({
      normalizedPath: '/upload/file.pdf',
      matches: [{ ruleName: 'site-rule', finalHit: true }],
    })
    const path = ref('/upload/file.pdf')
    const scope = effectScope()
    const state = scope.run(() => useRuleMatchPreview(path))!
    await vi.waitFor(() => expect(state.preview.value?.matches?.[0]?.ruleName).toBe('site-rule'))
    expect(previewApi).toHaveBeenCalledWith('/upload/file.pdf')
    path.value = ''
    expect(state.preview.value).toBeNull()
    expect(state.loading.value).toBe(false)
    scope.stop()
  })

  it('ignores late results and late failures from an earlier selection', async () => {
    const first = deferred<SafeBoxRuleMatchPreview>()
    const second = deferred<SafeBoxRuleMatchPreview>()
    const third = deferred<SafeBoxRuleMatchPreview>()
    previewApi
      .mockReturnValueOnce(first.promise)
      .mockReturnValueOnce(second.promise)
      .mockReturnValueOnce(third.promise)
    const path = ref('/first')
    const scope = effectScope()
    const state = scope.run(() => useRuleMatchPreview(path))!
    path.value = '/second'
    second.resolve({ normalizedPath: '/second', matches: [] })
    await vi.waitFor(() => expect(state.preview.value?.normalizedPath).toBe('/second'))
    first.reject(new Error('stale failure'))
    await Promise.resolve()
    expect(state.error.value).toBe('')
    expect(state.preview.value?.normalizedPath).toBe('/second')
    path.value = '/third'
    expect(state.preview.value).toBeNull()
    scope.stop()
    third.resolve({ normalizedPath: '/third' })
    await Promise.resolve()
    expect(state.preview.value).toBeNull()
  })

  it('reports an actual preview failure rather than claiming no matching rule', async () => {
    previewApi.mockRejectedValue(new Error('service unavailable'))
    const scope = effectScope()
    const state = scope.run(() => useRuleMatchPreview(ref('/private')))!
    await vi.waitFor(() => expect(state.error.value).toBe('service unavailable'))
    expect(state.preview.value).toBeNull()
    expect(state.loading.value).toBe(false)
    scope.stop()
  })
})
