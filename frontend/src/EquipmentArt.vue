<script setup>
defineProps({ variant: { type: Number, default: 0 } })
</script>
<template>
<!-- Abstract category geometry, without simulated measurements or device photography. -->
<svg viewBox="0 0 280 150" fill="none" aria-hidden="true" class="equipment-art">
 <g stroke="currentColor" stroke-linecap="round" stroke-linejoin="round">
  <template v-if="variant === 0">
   <path d="M43 38h194M43 75h194M43 112h194M66 24v102M115 24v102M164 24v102M213 24v102" opacity=".12"/>
   <path d="M33 80h31c12 0 11-44 26-44s20 78 36 78 18-78 34-78 19 44 33 44h54" stroke-width="3"/>
   <circle cx="90" cy="36" r="5" fill="currentColor" stroke="none"/><circle cx="160" cy="36" r="5" fill="currentColor" stroke="none"/>
  </template>
  <template v-else-if="variant === 1">
   <circle cx="140" cy="75" r="57" opacity=".16"/><circle cx="140" cy="75" r="41" opacity=".3"/><circle cx="140" cy="75" r="23" stroke-width="2"/>
   <path d="M57 75h35M188 75h35M140 9v18M140 123v18" opacity=".55"/>
   <circle cx="140" cy="75" r="6" fill="currentColor"/><circle cx="183" cy="38" r="7" fill="currentColor" stroke="none"/>
   <path d="m102 114 8-8M172 46l7-6" stroke-width="2"/>
  </template>
  <template v-else-if="variant === 2">
   <path d="M40 75h200M140 22v106" opacity=".25"/>
   <rect x="63" y="45" width="30" height="60" rx="3" stroke-width="2"/><rect x="125" y="31" width="30" height="88" rx="3" fill="currentColor" fill-opacity=".1" stroke-width="2"/><rect x="187" y="54" width="30" height="42" rx="3" stroke-width="2"/>
   <path d="M63 133h154M63 129v8M125 129v8M155 129v8M217 129v8" opacity=".4"/>
  </template>
  <template v-else>
   <path d="m140 23 59 30v51l-59 29-59-29V53z M81 53l59 29 59-29 M140 82v51" stroke-width="2"/>
   <path d="m112 38 58 30v22" opacity=".45"/>
  </template>
 </g>
</svg>
</template>
