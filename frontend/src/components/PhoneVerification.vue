<script setup>
import { computed, nextTick, onUnmounted, ref } from 'vue';
import { BadgeCheck, ChevronRight, Smartphone, X } from 'lucide-vue-next';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import http from '@/api/http';

const auth = useAuthStore();
const ui = useUiStore();
const dialog = ref(null);
const phoneField = ref(null);
const codeField = ref(null);
const phone = ref('');
const code = ref('');
const busy = ref('');
const error = ref('');
const notice = ref('');
const cooldown = ref(0);
const maskedNumber = computed(() => (auth.user.phoneVn || '').replace(/^(\+?\d{2,3})\d+(\d{4})$/, '$1 •••• $2'));
let timer;
let disposed = false;

function openVerification() {
  error.value = '';
  dialog.value.showModal();
  phoneField.value.focus();
}

function clearCode() {
  code.value = '';
  notice.value = '';
  error.value = '';
}

function startCountdown(seconds) {
  clearInterval(timer);
  const deadline = Date.now() + seconds * 1000;
  function tick() {
    cooldown.value = Math.max(0, Math.ceil((deadline - Date.now()) / 1000));
    if (!cooldown.value) clearInterval(timer);
  }
  tick();
  if (cooldown.value) timer = setInterval(tick, 1000);
}

async function sendOtp() {
  if (busy.value || cooldown.value || !phone.value.trim()) return;
  busy.value = 'send';
  clearCode();
  try {
    const result = await http.post('/otp/phone/send', { phone: phone.value.trim() });
    if (disposed) return;
    phone.value = result.phone;
    startCountdown(result.cooldownSec);
    code.value = result.devPreviewCode || '';
    notice.value = result.devPreviewCode ? ui.t.smsPreview : ui.t.smsSent;
    if (result.expiresInSec) {
      notice.value += ui.t.smsExpiry.replace('{s}', String(result.expiresInSec));
    }
    await nextTick();
    if (dialog.value?.open) codeField.value.focus();
  } catch (err) {
    error.value = err.message || ui.t.verificationFailed;
  } finally {
    busy.value = '';
  }
}

async function confirmOtp() {
  if (busy.value || !phone.value.trim() || !/^\d{6}$/.test(code.value)) return;
  error.value = '';
  busy.value = 'verify';
  try {
    const updated = await http.post('/otp/phone/verify', { phone: phone.value.trim(), code: code.value });
    auth.applyOwnUser(updated);
    clearCode();
    phone.value = '';
    dialog.value?.close();
    ui.notify(ui.t.smsSuccess, 'success');
  } catch (err) {
    error.value = err.message || ui.t.verificationFailed;
  } finally {
    busy.value = '';
  }
}

onUnmounted(() => {
  disposed = true;
  clearInterval(timer);
});
</script>

<template>
  <section class="border-t border-line pt-3.5" :aria-label="ui.t.phoneCheck">
    <button type="button" class="flex w-full items-center gap-3 text-left" aria-haspopup="dialog" @click="openVerification">
      <span class="grid h-11 w-11 shrink-0 place-items-center rounded-xl bg-mint text-jade">
        <Smartphone class="h-5 w-5" />
      </span>
      <span class="min-w-0 flex-1">
        <span class="block text-sm font-bold text-ink">{{ ui.t.phoneCheck }}</span>
        <span v-if="auth.user.phoneVerified" class="mt-0.5 flex items-center gap-1 text-xs text-jade">
          <BadgeCheck class="h-3.5 w-3.5" />{{ ui.t.verifiedPhone }} {{ maskedNumber }}
        </span>
        <span v-else class="mt-0.5 block text-xs text-muted">{{ ui.t.phoneHint }}</span>
      </span>
      <span class="flex shrink-0 items-center gap-1 text-xs font-bold text-jade">
        {{ auth.user.phoneVerified ? ui.t.changePhone : ui.t.phoneAction }}<ChevronRight class="h-4 w-4" />
      </span>
    </button>

    <dialog ref="dialog" aria-labelledby="phone-title" @click.self="dialog.close()"
      class="fixed inset-x-0 bottom-0 top-auto mx-auto mb-0 max-h-[94dvh] w-full max-w-md overflow-auto rounded-t-3xl bg-cream p-0 text-ink shadow-xl backdrop:bg-black/50 sm:inset-0 sm:m-auto sm:rounded-3xl">
      <form class="space-y-4 p-5 pb-[max(1.25rem,env(safe-area-inset-bottom))]" @submit.prevent="confirmOtp">
        <header class="flex items-center justify-between">
          <h2 id="phone-title" class="text-lg font-bold">{{ auth.user.phoneVerified ? ui.t.phoneChangeTitle : ui.t.phoneTitle }}</h2>
          <button type="button" class="letter-action" :aria-label="ui.t.close" @click="dialog.close()"><X class="h-5 w-5" /></button>
        </header>
        <label class="block text-sm font-semibold">{{ ui.t.phoneNumber }}
          <input ref="phoneField" v-model="phone" @input="clearCode" :disabled="!!busy" required
            type="tel" autocomplete="tel" inputmode="tel" placeholder="+84901234567 / 0901234567"
            class="mt-2 block h-12 w-full rounded-xl border border-line bg-white px-3 text-base font-normal" />
        </label>
        <div>
          <label for="verify-phone-code" class="text-sm font-semibold">{{ ui.t.smsCode }}</label>
          <div class="mt-2 flex gap-2">
            <input ref="codeField" id="verify-phone-code" v-model.trim="code" :disabled="!!busy" required
              autocomplete="one-time-code" inputmode="numeric" pattern="[0-9]{6}" maxlength="6" :placeholder="ui.t.smsPrompt"
              class="h-12 min-w-0 flex-1 rounded-xl border border-line bg-white px-3 text-base" />
            <button type="button" @click="sendOtp" :disabled="!!busy || !!cooldown || !phone.trim()"
              class="min-h-11 shrink-0 rounded-xl bg-mint px-3 text-sm font-bold text-jade disabled:opacity-60">
              {{ cooldown ? ui.t.smsResend.replace('{s}', String(cooldown)) : busy === 'send' ? ui.t.smsSending : ui.t.smsSend }}
            </button>
          </div>
        </div>
        <p v-if="error" class="text-sm text-rose-700" role="alert">{{ error }}</p>
        <p v-else-if="notice" class="text-sm text-jade" role="status">{{ notice }}</p>
        <button type="submit" class="letter-primary min-h-12 w-full rounded-xl"
          :disabled="!!busy || !phone.trim() || !/^\d{6}$/.test(code)">{{ busy === 'verify' ? ui.t.verificationBusy : ui.t.smsConfirm }}</button>
      </form>
    </dialog>
  </section>
</template>
