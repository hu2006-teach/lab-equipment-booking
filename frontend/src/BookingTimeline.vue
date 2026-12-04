<script setup>
import { computed } from 'vue'
import UiIcon from './UiIcon.vue'

const props = defineProps({ booking: { type: Object, required: true } })
const date = value => value?.replace('T', ' ').slice(0, 16)
const icons = {done:'check', pending:'clock', rejected:'close', closed:'close'}

const events = computed(() => {
  const b = props.booking
  const steps = []
  if (b.teacherName || b.teacherDecision) {
    const decision = b.teacherDecision
    if (decision === 'APPROVED' || decision === 'REJECTED') {
      steps.push({
        title: decision === 'APPROVED' ? '教师已通过' : '教师已驳回',
        state: decision === 'APPROVED' ? 'done' : 'rejected',
        detail: [b.teacherName, date(b.teacherReviewedAt), b.teacherNote].filter(Boolean).join(' · ')
      })
    } else if (b.status === 'PENDING') {
      steps.push({ title: '等待教师初审', state: 'pending', detail: b.teacherName })
    }
  }
  const confirmed = ['APPROVED', 'IN_USE', 'COMPLETED'].includes(b.status)
  if (b.teacherDecision !== 'REJECTED' && (b.reviewer || b.reviewedAt || confirmed || b.status === 'REJECTED')) {
    steps.push({
      title: b.status === 'REJECTED' ? '管理员已驳回' : '管理员已确认',
      state: b.status === 'REJECTED' ? 'rejected' : 'done',
      detail: [b.reviewer, date(b.reviewedAt), b.reviewNote].filter(Boolean).join(' · ')
    })
  } else if (b.status === 'PENDING' && (b.teacherDecision === 'APPROVED' || (!b.teacherDecision && !b.teacherName))) {
    steps.push({ title: '等待管理员确认时段', state: 'pending' })
  }
  if (b.usedAt || ['IN_USE', 'COMPLETED'].includes(b.status)) {
    steps.push({ title: '已签到领用', state: 'done', detail: date(b.usedAt) })
  }
  if (b.returnedAt || b.status === 'COMPLETED') {
    steps.push({ title: '已归还', state: 'done', detail: date(b.returnedAt) })
  }
  if (b.status === 'CANCELLED') steps.push({ title: '预约已取消', state: 'closed' })
  return steps
})
</script>

<template>
  <div v-if="events.length" class="trail-container">
    <ol class="booking-trail" aria-label="预约进度">
      <li v-for="step in events" :key="step.title" :class="step.state" :aria-current="step.state==='pending'?'step':undefined">
        <i class="step-marker" aria-hidden="true"><UiIcon :name="icons[step.state]" :size="14"/></i>
        <div class="step-copy">
          <strong>{{ step.title }}</strong>
          <span v-if="step.detail">{{ step.detail }}</span>
        </div>
      </li>
    </ol>
  </div>
</template>

<style scoped>
.trail-container { container-type: inline-size; margin: 16px 0; }
.booking-trail { display: grid; gap: 0; list-style: none; padding: 13px 16px; margin: 0; background: #f2f5ee; border-radius: 12px; }
.booking-trail li { --step-ink: #275d4a; --step-fill: #e3eee3; position: relative; display: grid; grid-template-columns: 23px minmax(0,1fr); align-items: start; gap: 9px; padding: 0 0 13px; font-size: 13px; }
.booking-trail li:last-child { padding-bottom: 0; }
.booking-trail li:not(:last-child)::after { content: ''; position: absolute; left: 11px; top: 24px; bottom: 1px; border-left: 1px solid #c4d5c6; }
.step-marker { display: grid; place-items: center; width: 23px; height: 23px; border-radius: 50%; color: var(--step-ink); background: var(--step-fill); }
.step-copy { min-width: 0; padding-top: 1px; color: var(--step-ink); }
.step-copy strong { color: inherit; font-size: 14px; font-weight: 650; }
.step-copy span { display: block; margin-top: 3px; font-size: 12px; line-height: 1.6; color: #526457; overflow-wrap: anywhere; white-space: pre-line; font-variant-numeric: tabular-nums; }
.booking-trail .pending { --step-ink: #7a5317; --step-fill: #f5e6c7; }
.booking-trail .rejected { --step-ink: #873d38; --step-fill: #f3deda; }
.booking-trail .closed { --step-ink: #545f5b; --step-fill: #e3e8e3; }
@container (min-width: 565px) {
  .booking-trail { display: flex; gap: 14px; }
  .booking-trail li { flex: 1; min-width: 0; display: block; padding: 0; }
  .booking-trail li:only-child { display: flex; align-items: center; gap: 9px; }
  .booking-trail li:not(:last-child)::after { left: 30px; right: -7px; top: 11px; bottom: auto; border-left: 0; border-top: 1px solid #c4d5c6; }
  .step-copy { margin-top: 4px; }
  .booking-trail li:only-child .step-copy { margin-top: 0; }
}
</style>
