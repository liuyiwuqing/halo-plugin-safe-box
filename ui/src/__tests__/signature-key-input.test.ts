// @vitest-environment jsdom
import type { FormKitFrameworkContext } from '@formkit/core'
import { describe, expect, it, vi } from 'vitest'
import { mount } from '@vue/test-utils'
import SignatureKeyInput from '../formkit/SignatureKeyInput.vue'

vi.mock('@halo-dev/components', () => ({
  IconRefreshLine: { template: '<span />' },
  IconEye: { template: '<span data-icon="eye" />' },
  IconEyeOff: { template: '<span data-icon="eye-off" />' },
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

    await wrapper.find('.safebox-signature-key__generate').trigger('click')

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

  it('masks the key by default and toggles visibility', async () => {
    const { wrapper } = mountInput('existing-key')
    const input = wrapper.find('input')
    const reveal = wrapper.find('.safebox-signature-key__reveal')

    expect(input.attributes('type')).toBe('password')
    expect(reveal.attributes('aria-label')).toBe('显示签名密钥')
    expect(reveal.attributes('aria-pressed')).toBe('false')

    await reveal.trigger('click')

    expect(wrapper.find('input').attributes('type')).toBe('text')
    expect(wrapper.find('.safebox-signature-key__reveal').attributes('aria-label')).toBe(
      '隐藏签名密钥',
    )
    expect(wrapper.find('.safebox-signature-key__reveal').attributes('aria-pressed')).toBe('true')

    await wrapper.find('.safebox-signature-key__reveal').trigger('click')

    expect(wrapper.find('input').attributes('type')).toBe('password')
  })

  it('reveals the generated key', async () => {
    const { wrapper } = mountInput()

    await wrapper.find('.safebox-signature-key__generate').trigger('click')

    expect(wrapper.find('input').attributes('type')).toBe('text')
  })
})
