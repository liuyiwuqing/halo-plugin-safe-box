<script setup lang="ts">
import type { Attachment } from '@halo-dev/api-client'
import { Toast, VDropdownItem } from '@halo-dev/components'
import { computed, getCurrentInstance, isRef, type Ref } from 'vue'
import { openAttachmentSafeBoxRuleModal } from './attachment-safe-box-rule-modal'
import { resolveAttachmentRulePath } from './attachment-safe-box-rule-core'

type AttachmentProp = Attachment | Ref<Attachment>

const props = defineProps<{
  attachment: AttachmentProp
}>()

const appContext = getCurrentInstance()?.appContext
const currentAttachment = computed(() =>
  isRef(props.attachment) ? props.attachment.value : props.attachment,
)
const disabled = computed(
  () => !resolveAttachmentRulePath(currentAttachment.value.status?.permalink),
)

function handleClick() {
  if (disabled.value) {
    Toast.error('该附件没有固定访问地址，无法创建保险箱规则')
    return
  }
  openAttachmentSafeBoxRuleModal(currentAttachment.value, appContext)
}
</script>

<template>
  <VDropdownItem :disabled="disabled" @click="handleClick">新增保险箱规则</VDropdownItem>
</template>
