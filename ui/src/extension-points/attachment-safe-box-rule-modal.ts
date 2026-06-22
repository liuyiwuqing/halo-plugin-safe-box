import type { Attachment } from '@halo-dev/api-client'
import type { AppContext } from 'vue'
import { createVNode, render } from 'vue'
import AttachmentSafeBoxRuleModal from './AttachmentSafeBoxRuleModal.vue'

export function openAttachmentSafeBoxRuleModal(attachment: Attachment, appContext?: AppContext) {
  const container = document.createElement('div')
  container.className = 'safe-box-attachment-rule-modal-host'
  document.body.appendChild(container)

  function cleanup() {
    render(null, container)
    container.remove()
  }

  const vnode = createVNode(AttachmentSafeBoxRuleModal, {
    attachment,
    onClose: cleanup,
  })

  if (appContext) {
    vnode.appContext = appContext
  }

  render(vnode, container)
}
