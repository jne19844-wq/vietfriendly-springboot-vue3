<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue';
import { Ellipsis } from 'lucide-vue-next';
import { useUiStore } from '@/stores/uiStore';

const ui = useUiStore();
const opened = ref(false);
const root = ref(null);
const trigger = ref(null);

function outside(event) {
  if (!root.value?.contains(event.target)) opened.value = false;
}

function escape() {
  if (!opened.value) return;
  opened.value = false;
  trigger.value?.focus();
}

onMounted(() => {
  document.addEventListener('pointerdown', outside);
  document.addEventListener('focusin', outside);
});
onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', outside);
  document.removeEventListener('focusin', outside);
});
</script>

<template>
  <div ref="root" class="relative shrink-0" @keydown.esc="escape">
    <button ref="trigger" type="button" :aria-label="ui.t.moreActions" :aria-expanded="opened"
      class="grid h-11 w-11 place-items-center rounded-full hover:bg-jade/10"
      @click="opened = !opened">
      <Ellipsis class="h-5 w-5" />
    </button>
    <div v-if="opened" class="letter-menu" @click="opened = false">
      <slot />
    </div>
  </div>
</template>
