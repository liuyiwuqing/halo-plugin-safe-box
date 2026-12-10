<script setup lang="ts">
import type { FormKitFrameworkContext } from '@formkit/core'
import { IconEye, IconEyeOff, IconRefreshLine, VButton } from '@halo-dev/components'
import { ref, useTemplateRef, type PropType } from 'vue'

const props = defineProps({
  context: {
    type: Object as PropType<FormKitFrameworkContext>,
    required: true,
  },
})

const inputRef = useTemplateRef<HTMLInputElement>('inputRef')

/** 密钥默认遮罩，点击眼睛按钮切换明文。 */
const revealed = ref(false)

function generate() {
  const bytes = new Uint8Array(32)
  crypto.getRandomValues(bytes)
  let binary = ''
  bytes.forEach((byte) => {
    binary += String.fromCharCode(byte)
  })
  const value = btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
  props.context.node.input(value)
  // 刚生成的密钥直接显示出来，方便核对和复制。
  revealed.value = true
  inputRef.value?.focus()
}
</script>

<template>
  <div class="safebox-signature-key">
    <div class="safebox-signature-key__field">
      <input
        ref="inputRef"
        class="safebox-signature-key__input"
        :type="revealed ? 'text' : 'password'"
        :name="context.node.name"
        :value="(context._value as string) || ''"
        :disabled="Boolean(context.disabled)"
        :placeholder="(context.placeholder as string) || '请输入签名密钥'"
        autocomplete="off"
        autocapitalize="off"
        spellcheck="false"
        @input="context.handlers.DOMInput"
        @blur="context.handlers.blur"
      />
      <button
        type="button"
        class="safebox-signature-key__reveal"
        :disabled="Boolean(context.disabled)"
        :aria-label="revealed ? '隐藏签名密钥' : '显示签名密钥'"
        :aria-pressed="revealed"
        :title="revealed ? '隐藏签名密钥' : '显示签名密钥'"
        @click="revealed = !revealed"
      >
        <IconEyeOff v-if="revealed" />
        <IconEye v-else />
      </button>
    </div>
    <VButton class="safebox-signature-key__generate" size="sm" type="secondary" @click="generate">
      <template #icon>
        <IconRefreshLine />
      </template>
      随机生成
    </VButton>
  </div>
</template>

<style scoped>
/*
 * 配色全部走变量，浅色/深色只切换变量值。
 * Halo 控制台的深色模式是在 <html> 上挂 .dark，所以这里用 .dark 祖先选择器覆盖，
 * 不依赖 Tailwind（本插件没有引入 Tailwind）。
 */
.safebox-signature-key {
  --safebox-key-text: #111827;
  --safebox-key-bg: #fff;
  --safebox-key-border: #d1d5db;
  --safebox-key-placeholder: #9ca3af;
  --safebox-key-disabled-bg: #f9fafb;
  --safebox-key-disabled-text: #9ca3af;

  display: flex;
  align-items: center;
  gap: 8px;
}

.dark .safebox-signature-key {
  --safebox-key-text: #e5e7eb;
  --safebox-key-bg: #1f2937;
  --safebox-key-border: #374151;
  --safebox-key-placeholder: #6b7280;
  --safebox-key-disabled-bg: #111827;
  --safebox-key-disabled-text: #6b7280;
}

.safebox-signature-key__field {
  position: relative;
  display: flex;
  flex: 1 1 auto;
  min-width: 0;
}

.safebox-signature-key__input {
  flex: 1 1 auto;
  width: 100%;
  min-width: 0;
  height: 36px;
  /* 右侧留出眼睛按钮的位置 */
  padding: 0 34px 0 12px;
  color: var(--safebox-key-text);
  background: var(--safebox-key-bg);
  border: 1px solid var(--safebox-key-border);
  border-radius: 6px;
  outline: none;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 13px;
  transition:
    border-color 0.15s ease,
    box-shadow 0.15s ease;
}

/* 焦点色跟随站点主题色（Halo 控制台的 --colors-primary，值为 RGB 三元组）。 */
.safebox-signature-key__input:focus {
  border-color: rgb(var(--colors-primary, 5 150 105));
  box-shadow: 0 0 0 3px rgb(var(--colors-primary, 5 150 105) / 0.16);
}

.safebox-signature-key__input::placeholder {
  color: var(--safebox-key-placeholder);
}

.safebox-signature-key__input:disabled {
  background: var(--safebox-key-disabled-bg);
  color: var(--safebox-key-disabled-text);
  cursor: not-allowed;
}

.safebox-signature-key__reveal {
  position: absolute;
  top: 50%;
  right: 6px;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  padding: 0;
  transform: translateY(-50%);
  color: var(--safebox-key-placeholder);
  background: transparent;
  border: 0;
  border-radius: 4px;
  cursor: pointer;
  transition:
    color 0.15s ease,
    background-color 0.15s ease;
}

.safebox-signature-key__reveal:hover:not(:disabled) {
  color: var(--safebox-key-text);
  background: var(--safebox-key-disabled-bg);
}

.safebox-signature-key__reveal:focus-visible {
  outline: 2px solid rgb(var(--colors-primary, 5 150 105));
  outline-offset: 1px;
}

.safebox-signature-key__reveal:disabled {
  cursor: not-allowed;
  opacity: 0.5;
}

.safebox-signature-key__reveal svg {
  width: 16px;
  height: 16px;
}
</style>
