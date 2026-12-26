<script setup>
import { ref, computed, onBeforeUnmount, onDeactivated } from 'vue';
import { Play, Square } from 'lucide-vue-next';
import { durationLabel } from '@/i18n/member';
import { useUiStore } from '@/stores/uiStore';

const props = defineProps({ member: { type: Object, required: true } });
const ui = useUiStore();
const token = ref(null);
const playing = computed(() => Boolean(token.value && token.value === ui.playingVoice));
// A decorative waveform, independent of whether the introduction is recorded or text.
const bars = [3, 8, 5, 11, 15, 6, 10, 4, 9, 16, 12, 4, 8, 6, 13, 9, 5, 16, 11, 8, 3, 7, 4, 13, 8, 4, 9, 12, 5, 8, 14, 6, 10, 5, 3];

function stop() {
  if (playing.value) ui.stopVoice();
}

function toggle() {
  if (playing.value) return stop();
  token.value = ui.playVoice(props.member.voiceIntroUrl, props.member.voiceIntroText);
}

onDeactivated(stop);
onBeforeUnmount(stop);
</script>

<template>
  <button v-if="member.voiceIntroUrl || member.voiceIntroText" type="button" @click="toggle"
    :aria-pressed="playing" :aria-label="playing ? ui.t.pauseVoice : ui.t.voiceCard"
    class="flex min-h-11 w-full items-center gap-2.5 rounded-xl bg-mint px-3 py-1.5 text-xs font-bold text-jade transition-colors hover:bg-[#d6e8d4] lg:min-h-14 lg:gap-3 lg:text-sm">
    <span class="grid h-8 w-8 shrink-0 place-items-center rounded-full bg-jade text-white">
      <component :is="playing ? Square : Play" class="h-3.5 w-3.5 fill-current" />
    </span>
    <span class="hidden lg:inline">{{ ui.t.voiceCard }}</span>
    <span class="lg:hidden">{{ ui.t.listenVoice }}</span>
    <span aria-hidden="true" class="flex h-6 min-w-0 flex-1 items-center gap-[2px] overflow-hidden" :class="{ playing }">
      <i v-for="i in 150" :key="i" class="w-[2px] shrink-0 rounded-full bg-current"
        :style="{ height: bars[i % bars.length] + 'px', animationDelay: -0.15 * (i % 7) + 's' }"></i>
    </span>
    <span v-if="member.voiceDurationSec" class="text-xs tabular-nums">{{ durationLabel(member.voiceDurationSec) }}</span>
  </button>
</template>

<style scoped>
@media (prefers-reduced-motion: no-preference) {
  .playing i { animation: speaking .6s ease-in-out infinite alternate; }
}
@keyframes speaking {
  from { transform: scaleY(.45); }
  to { transform: scaleY(1.35); }
}
</style>
