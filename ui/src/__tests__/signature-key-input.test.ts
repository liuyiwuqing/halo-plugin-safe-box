// @vitest-environment jsdom
import type { FormKitFrameworkContext } from '@formkit/core'
import { describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import SignatureKeyInput from '../formkit/SignatureKeyInput.vue'

vi.mock('@halo-dev/components', () => ({
  IconRefreshLine: { template: '<span />' },
  VButton: { template: '<button><slot /></button>' },
}))

function mountInput(initialValue = '') {
  const node = {
    name: 'signatureKey',
    input: vi.fn(),
  }
  const context = {
    _value: initialValue,
    node,
    disabled: false,
    placeholder: '',
    handlers: { DOMInput: vi.fn(), blur: vi.fn() },
  }
  const wrapper = mount(SignatureKeyInput, {
    props: { context: context as unknown as FormKitFrameworkContext },
  })
  return { wrapper, node, context }
}

describe('SignatureKeyInput', () => {
  it('generates a base64url key into the FormKit node', async () => {
    const randomSpy = vi.spyOn(crypto, 'getRandomValues').mockImplementation((array) => {
      ;(array as Uint8Array).fill(7)
      return array
    })
    const { wrapper, node } = mountInput()

    await wrapper.find('button').trigger('click')

    expect(node.input).toHaveBeenCalledTimes(1)
    const value = node.input.mock.calls[0][0] as string
    expect(value).toMatch(/^[A-Za-z0-9_-]+$/)
    expect(value).not.toContain('=')
    randomSpy.mockRestore()
  })

  it('renders the current value and forwards input events', () => {
    const { wrapper, context } = mountInput('existing-key')
    const input = wrapper.find('input')

    expect(input.element.value).toBe('existing-key')
    input.trigger('input')
    expect(context.handlers.DOMInput).toHaveBeenCalled()
  })
})
