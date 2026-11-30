<script setup>
defineProps({ name: String, size: { type: [Number, String], default: 20 } })
const paths = {
 grid:'M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z',
 box:'m12 3 9 5-9 5-9-5 9-5Z M3 8v9l9 5 9-5V8 M12 13v9 M7.5 5.5l9 5',
 calendar:'M8 2v4 M16 2v4 M3 10h18 M5 4h14a2 2 0 0 1 2 2v14H3V6a2 2 0 0 1 2-2Z M7 14h3 M14 14h3 M7 18h3',
 tool:'m14 6 4 4 M21 3l-3 3-3-3a6 6 0 0 0-7 7L3 15a3 3 0 0 0 6 6l5-5a6 6 0 0 0 7-7l-3 3-3-3 3-3',
 search:'M21 21l-5-5 M18 10a8 8 0 1 1-16 0 8 8 0 0 1 16 0Z',
 arrow:'M5 12h14 M14 7l5 5-5 5',
 plus:'M12 5v14 M5 12h14',
 pin:'M20 10c0 6-8 12-8 12S4 16 4 10a8 8 0 1 1 16 0Z M15 10a3 3 0 1 1-6 0 3 3 0 0 1 6 0Z',
 check:'m5 12 4 4L19 6',
 clock:'M12 8v5l3 2 M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0Z',
 logout:'M9 4H4v16h5 M10 12h12 M17 7l5 5-5 5',
 shield:'m12 2 8 3v6c0 6-8 11-8 11S4 17 4 11V5l8-3Z m-4 9 3 3 5-5',
 book:'M12 5c-3-2-7-2-10-1v15c3-1 7-1 10 1 3-2 7-2 10-1V4c-3-1-7-1-10 1Z M12 5v15',
 spark:'m12 2 2.5 7.5L22 12l-7.5 2.5L12 22l-2.5-7.5L2 12l7.5-2.5L12 2Z',
 filter:'M3 5h18 M6 12h12 M10 19h4',
 refresh:'M20 7V2 M20 7h-5 M20 7a9 9 0 1 0 1 8',
 chevron:'m9 5 7 7-7 7'
}
</script>
<template><svg :width="size" :height="size" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.65" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" class="ui-icon"><path :d="paths[name] || paths.box"/></svg></template>
