<script setup>
import { Crown } from 'lucide-vue-next';
import { useUiStore } from '@/stores/uiStore';
import { durationLabel } from '@/i18n/member';

defineProps({ status: Object, cooldown: Number });
const ui = useUiStore();
</script>

<template>
  <div v-if="status && (status.remaining !== null || cooldown)"
    class="letter-status flex shrink-0 items-center justify-between gap-2 py-1.5 text-xs leading-5 text-muted">
    <span v-if="status.limitReached">{{ ui.t.trialEnd }}</span>
    <span v-else-if="cooldown">
      <strong class="tabular-nums text-jade">{{ durationLabel(cooldown).padStart(5, '0') }}</strong> {{ ui.t.waitSend }}
    </span>
    <span v-else>{{ ui.t.freeLeftForMember.replace('{n}', status.remaining) }}</span>
    <button v-if="status.limitReached || cooldown" type="button"
      class="inline-flex min-h-9 shrink-0 items-center gap-1 font-bold text-jade"
      @click="ui.openPaywall(status.limitReached ? ui.t.trialEnd : ui.t.cooldownLabel)">
      <Crown class="h-4 w-4" /> VIP
    </button>
  </div>
</template>
