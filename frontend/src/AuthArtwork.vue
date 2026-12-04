<script setup>
import UiIcon from './UiIcon.vue'

// The same optical path, sampled across the width of a narrow beam.
const beamPaths = Array.from({ length: 13 }, (_, index) => {
  const offset = index / 12
  return `M -25 ${84 + 32 * offset} L 147 ${84 + 32 * offset}
    Q 167 ${84 + 32 * offset}, 186 ${68 + 27 * offset}
    L 251 ${11 + 19 * offset} Q 266 ${-1 + 19 * offset}, 278 ${12 + 20 * offset}
    L 385 ${131 + 14 * offset} Q 399 ${147 + 14 * offset}, 411 ${131 + 10 * offset}
    L 466 ${60 + 17 * offset} Q 477 ${46 + 17 * offset}, 492 ${46 + 17 * offset}
    L 698 ${46 + 17 * offset}`
})
</script>

<template>
  <div class="auth-story auth-atlas">
    <img class="optic-image" src="/optics-hero.webp" alt="" fetchpriority="high">
    <div class="brand">
      <div class="brand-symbol"><UiIcon name="signal" :size="26"/></div>
      <strong>研序 <span>LabSpace</span></strong>
    </div>
    <p class="product-name">实验设备<br>预约与管理系统</p>
    <svg class="signal-field" viewBox="0 0 680 180" preserveAspectRatio="none" aria-hidden="true" focusable="false">
      <defs>
        <linearGradient id="auth-beam-spectrum">
          <stop stop-color="#8197ae" stop-opacity=".16"/>
          <stop offset=".34" stop-color="#aecad8" stop-opacity=".63"/>
          <stop offset=".62" stop-color="#b3f7d8"/>
          <stop offset=".82" stop-color="#7eb8ac" stop-opacity=".7"/>
          <stop offset="1" stop-color="#90adbe" stop-opacity="0"/>
        </linearGradient>
      </defs>
      <g fill="none" stroke="url(#auth-beam-spectrum)" stroke-width="1.25">
        <path v-for="line in beamPaths" :key="line" :d="line"/>
      </g>
    </svg>
  </div>
</template>

<style scoped>
.auth-atlas {
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  isolation: isolate;
  overflow: hidden;
  position: relative;
  min-width: 0;
  padding: clamp(32px, 4.4vw, 76px);
  color: #f6f8f6;
  background: #10181c;
}
.optic-image {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: 72% center;
  z-index: -3;
}
.auth-atlas::before {
  content: '';
  position: absolute;
  inset: 0;
  z-index: -2;
  background: linear-gradient(180deg, rgb(8 16 21 / .44), transparent 32%, rgb(9 18 23 / .32) 60%, #0b161c 100%),
              linear-gradient(90deg,rgb(9 17 23 / .28), transparent 66%);
}
.auth-atlas .brand { gap: 12px; color: #f3f8f5; }
.auth-atlas .brand-symbol { width: 33px; color: #b5efdc; }
.auth-atlas .brand strong { font-size: 20px; }
.auth-atlas .brand strong span { color: #d3dfe0; font-size: 15px; font-weight: 500; }
.product-name {
  margin: 0;
  padding: 155px 0 0;
  font-size: clamp(37px, 4.2vw, 70px);
  font-weight: 650;
  letter-spacing: -.035em;
  line-height: 1.22;
  color: #f4f7f4;
  text-wrap: balance;
}
.signal-field {
  position: absolute;
  z-index: -1;
  width: 75%;
  height: clamp(65px, 9vw, 138px);
  top: 40%;
  left: -15%;
  opacity: .7;
}
@media (prefers-reduced-motion: no-preference) {
  .signal-field { animation: beam-arrive 900ms cubic-bezier(.22,.61,.36,1) both; }
  @keyframes beam-arrive { from { transform: translateX(-18px); opacity: .3; } }
}
@media (max-width: 680px) {
  .auth-atlas { min-height: 188px; padding: 23px 26px; }
  .auth-atlas .brand { gap: 5px; }
  .auth-atlas .brand-symbol { width: 25px; }
  .auth-atlas .brand strong { font-size: 16px; }
  .auth-atlas .brand strong span { font-size: 13px; }
  .product-name { padding: 23px 0 0; font-size: 28px; }
  .optic-image { object-position: 68% center; }
  .auth-atlas::before { background: linear-gradient(90deg, #0b151be8 8%, #0c171bba 48%, transparent 90%); }
  .signal-field { display: none; }
}
</style>

<style>
/* Only the sign-in, registration and recovery workspace uses this split surface. */
.auth-layout .auth-content:has(> .auth-scene) {
  width: 100%;
  max-width: none;
  padding: 0;
  background: #fafbf8;
}
.auth-layout .auth-scene {
  grid-template-columns: minmax(0,1.3fr) minmax(360px,1fr);
  min-height: 100svh;
  border-radius: 0;
  background: #fafbf8;
}
.auth-scene .auth-form-area {
  padding: clamp(30px,5vw,84px);
  background: linear-gradient(130deg,#fff,#f7f8f5);
}
.auth-scene .login-card { max-width: 370px; }
.auth-scene .login-card h1 { color: #172328; font-size: clamp(30px,2.75vw,43px); letter-spacing: -.035em; line-height: 1.25; }
.auth-scene .login-card h1 + form { margin-top: 34px; }
.auth-scene .login-card label { color: #2a373b; font-weight: 600; }
.auth-scene .login-card input { min-height: 48px; border-color: #b4bfc0; border-radius: 9px; background: white; }
.auth-scene .login-card input:focus { border-color: #326e62; }
.auth-scene .login-card form > button:not(.secondary) {
  min-height: 49px;
  color: #f4faf7;
  border-radius: 9px;
  background: #183f39;
}
.auth-scene .login-card form > button:not(.secondary):hover:not(:disabled) { background: #23564a; }
.auth-scene .login-card form > .secondary { color: #286354; }
.auth-scene .login-card details > summary { display: list-item; min-height: 44px; line-height: 44px; color: #324d52; }
.auth-layout .auth-content:has(> .auth-scene) > :is(.error,.success) { margin: 10px clamp(16px,4vw,48px); }
@media (max-width: 900px) and (min-width: 681px) {
  .auth-layout .auth-scene { grid-template-columns: minmax(0,1fr) minmax(320px,1.15fr); }
  .auth-scene .auth-form-area { padding-inline: 28px; }
}
@media (max-width: 680px) {
  .auth-layout .auth-scene { grid-template-columns: 1fr; grid-template-rows: auto 1fr; }
  .auth-scene .auth-form-area { align-items: flex-start; padding: 35px clamp(22px,7vw,42px) 24px; }
  .auth-scene .login-card h1 + form { margin-top: 23px; }
}
</style>
