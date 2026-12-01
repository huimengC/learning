<template>
  <!-- MDN iframe sandbox: scripts may render slides; origin/storage access stays restricted. -->
  <iframe v-if="html" title="PPT 预览" :srcdoc="html" sandbox="allow-scripts" referrerpolicy="no-referrer" class="ppt-preview"></iframe>
  <p v-else>没有可预览的演示文稿</p>
</template>

<script setup>
const html = sessionStorage.getItem('temp_ppt_render_source')
</script>

<style scoped>
.ppt-preview { position: fixed; inset: 0; width: 100%; height: 100%; border: 0; background: white; }
</style>
