<script setup lang="ts">
import type { Attachment } from '@halo-dev/api-client'
import { Toast, VDropdownItem } from '@halo-dev/components'
import { computed, getCurrentInstance, isRef, type Ref } from 'vue'
import { openAttachmentSafeBoxRuleModal } from './attachment-safe-box-rule-modal'
import { getAttachmentProtectionCapability } from './attachment-safe-box-rule-core'

type AttachmentProp = Attachment | Ref<Attachment>

const props = defineProps<{
  attachment: AttachmentProp
}>()

const appContext = getCurrentInstance()?.appContext
const currentAttachment = computed(() =>
  isRef(props.attachment) ? props.attachment.value : props.attachment,
)
const capability = computed(() =>
  getAttachmentProtectionCapability(currentAttachment.value.status?.permalink),
)
const disabled = computed(() => !capability.value.supported)

function handleClick() {
  if (disabled.value) {
    Toast.error(capability.value.reason)
    return
  }
  openAttachmentSafeBoxRuleModal(currentAttachment.value, appContext)
}
</script>

<template>
  <VDropdownItem :disabled="disabled" :title="capability.reason" @click="handleClick"
    >附件保护设置</VDropdownItem
  >
</template>
