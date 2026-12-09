<script setup lang="ts">
import type { FormKitFrameworkContext } from '@formkit/core'
import { IconRefreshLine, VButton } from '@halo-dev/components'
import { useTemplateRef, type PropType } from 'vue'

const props = defineProps({
  context: {
    type: Object as PropType<FormKitFrameworkContext>,
    required: true,
  },
})

const inputRef = useTemplateRef<HTMLInputElement>('inputRef')

function generate() {
  const bytes = new Uint8Array(32)
  crypto.getRandomValues(bytes)
  let binary = ''
  bytes.forEach((byte) => {
    binary += String.fromCharCode(byte)
  })
  const value = btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
  props.context.node.input(value)
  inputRef.value?.focus()
}
</script>

<template>
  <div class="safebox-signature-key">
    <input
      ref="inputRef"
      class="safebox-signature-key__input"
      type="text"
      :name="context.node.name"
      :value="(context._value as string) || ''"
      :disabled="Boolean(context.disabled)"
      :placeholder="(context.placeholder as string) || '请输入签名密钥'"
      @input="context.handlers.DOMInput"
      @blur="context.handlers.blur"
    />
    <VButton size="sm" type="secondary" @click="generate">
      <template #icon>
        <IconRefreshLine />
      </template>
      随机生成
    </VButton>
  </div>
</template>

<style scoped>
.safebox-signature-key {
  display: flex;
  align-items: center;
  gap: 8px;
}

.safebox-signature-key__input {
  flex: 1 1 auto;
  min-width: 0;
  height: 36px;
  padding: 0 12px;
  color: #111827;
  background: #fff;
  border: 1px solid #d1d5db;
  border-radius: 6px;
  outline: none;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 13px;
  transition:
    border-color 0.15s ease,
    box-shadow 0.15s ease;
}

.safebox-signature-key__input:focus {
  border-color: #059669;
  box-shadow: 0 0 0 3px rgb(5 150 105 / 0.14);
}

.safebox-signature-key__input:disabled {
  background: #f9fafb;
  color: #9ca3af;
  cursor: not-allowed;
}
</style>
