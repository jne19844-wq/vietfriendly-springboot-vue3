<script setup>
import { useUiStore } from '@/stores/uiStore';
const ui = useUiStore();
</script>

<template>
  <span class="inline-flex select-none items-center gap-1.5 text-xl font-extrabold leading-none tracking-tight text-ink lg:text-2xl"
    :title="ui.t.brandTitle">
    <img src="/favicon.svg" alt="" class="h-7 w-7 lg:h-8 lg:w-8" />
    <span>Viet<span class="text-jade">Friendly</span></span>
  </span>
</template>
