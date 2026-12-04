import { nextTick, ref } from 'vue'

export function useInlineForm() {
  const form = ref(null)
  const formPanel = ref(null)
  let trigger
  let record

  async function openForm(event, values) {
    trigger = event.currentTarget
    record = trigger.closest('article')
    form.value = values
    await nextTick()
    formPanel.value?.querySelector('input, textarea, select')?.focus()
  }

  async function closeForm() {
    form.value = null
    await nextTick()
    if (trigger?.isConnected && !trigger.disabled) trigger.focus()
    else if (record?.isConnected) record.focus()
    trigger = null
    record = null
  }

  return { form, formPanel, openForm, closeForm }
}
