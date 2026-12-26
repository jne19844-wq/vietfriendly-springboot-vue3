<script setup>
import { ref, onMounted } from 'vue';
import { useUiStore } from '@/stores/uiStore';
import http from '@/api/http';

const props = defineProps({ loading: Boolean, redirect: String });
const emit = defineEmits(['starting']);
const ui = useUiStore();
const available = ref(null);
const notice = ref('');
const labels = { google: 'Google', apple: 'Apple' };

onMounted(async () => {
  try {
    const options = await http.get('/auth/social/providers');
    available.value = options.origin === window.location.origin ? options : {};
  } catch {
    available.value = {};
  }
});

async function start(provider) {
  if (props.loading) return;
  if (!available.value?.[provider]) {
    notice.value = labels[provider] + ' · ' + ui.t.socialOff;
    return;
  }
  emit('starting', true);
  try {
    const { url, proof } = await http.post('/auth/social/' + provider + '/start');
    const expected = provider === 'google' ? 'https://accounts.google.com' : 'https://appleid.apple.com';
    if (new URL(url).origin !== expected || !proof) throw new Error();
    sessionStorage.setItem('vf_social_login', JSON.stringify({ proof, redirect: props.redirect }));
    window.location.assign(url);
  } catch {
    notice.value = ui.t.socialFailed;
    emit('starting', false);
  }
}
</script>

<template>
  <div class="mt-5">
    <div class="mb-3.5 flex items-center gap-3 text-xs font-medium text-muted">
      <span class="h-px flex-1 bg-line"></span>{{ ui.t.socialOr }}<span class="h-px flex-1 bg-line"></span>
    </div>
    <div class="grid grid-cols-2 gap-3">
      <button v-for="(label, provider) in labels" :key="provider" type="button" :disabled="loading || !available"
        :aria-label="ui.t.socialContinue.replace('{provider}', label)" :title="available?.[provider] ? label : ui.t.socialOff"
        @click="start(provider)" class="inline-flex min-h-12 items-center justify-center gap-2 rounded-xl border text-sm font-semibold transition"
        :class="provider === 'google' ? 'border-[#747775] bg-white text-[#1f1f1f] hover:bg-slate-50' : 'border-black bg-black text-white hover:bg-zinc-800'">
        <svg v-if="provider === 'google'" aria-hidden="true" width="20" height="20" viewBox="0 0 24 24">
          <path fill="#4285F4" d="M22.56 12.25c0-.78-.07-1.53-.2-2.25H12v4.26h5.92a5.06 5.06 0 0 1-2.2 3.32v2.76h3.57c2.09-1.92 3.27-4.75 3.27-8.09z" />
          <path fill="#34A853" d="M12 23c2.97 0 5.46-.98 7.28-2.66l-3.57-2.76c-.98.66-2.23 1.06-3.71 1.06-2.86 0-5.29-1.93-6.16-4.53H2.15v2.84A11 11 0 0 0 12 23z" />
          <path fill="#FBBC05" d="M5.84 14.11a6.64 6.64 0 0 1 0-4.22V7.05H2.15a11 11 0 0 0 0 9.9z" />
          <path fill="#EA4335" d="M12 5.36c1.62 0 3.06.56 4.2 1.64l3.15-3.15A10.56 10.56 0 0 0 12 1a11 11 0 0 0-9.85 6.05l3.69 2.84C6.71 7.29 9.14 5.36 12 5.36z" />
        </svg>
        <svg v-else aria-hidden="true" width="20" height="20" viewBox="0 0 24 24" fill="currentColor">
          <path d="M17.1 1c.16 1.36-.49 2.73-1.24 3.62-.77.92-2.1 1.64-3.34 1.54-.19-1.26.46-2.63 1.22-3.49C14.58 1.72 16 1.07 17.1 1ZM21.44 17.17c-.38.85-.55 1.23-1.04 1.99-.95 1.45-2.28 3.28-3.94 3.29-1.48.02-1.86-.96-3.87-.95-2.03.01-2.44.97-3.91.95-1.65-.01-2.91-1.65-3.86-3.1C2.16 15.3 1.88 10.56 3.5 8.03c1.15-1.8 2.95-2.85 4.65-2.85 1.74 0 2.83.96 4.26.96 1.39 0 2.25-.96 4.23-.96 1.52 0 3.13.83 4.28 2.28-3.76 2.08-3.15 7.47.52 9.71Z" />
        </svg>
        {{ label }}
      </button>
    </div>
    <p v-if="notice" role="status" class="mt-3 rounded-lg bg-amber-50 px-3 py-2 text-xs leading-5 text-amber-900">{{ notice }}</p>
  </div>
</template>
