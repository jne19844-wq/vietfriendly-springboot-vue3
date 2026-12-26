<script setup>
import { useRouter } from 'vue-router';
import { useUiStore } from '@/stores/uiStore';
import { X, LogIn, UserPlus, Sparkles } from 'lucide-vue-next';

const router = useRouter();
const ui = useUiStore();

function goAuth(mode) {
  const redirect = ui.authPromptRedirect || '';
  ui.closeAuthPrompt();
  const query = {};
  if (mode === 'register') query.mode = 'register';
  if (redirect && redirect.startsWith('/')) query.redirect = redirect;
  router.push({ path: '/login', query });
}
</script>

<template>
  <transition name="fade">
    <div
      v-if="ui.authPromptOpen"
      @click.self="ui.closeAuthPrompt()"
      class="fixed inset-0 z-[65] bg-slate-950/60 backdrop-blur-sm flex items-end sm:items-center justify-center p-0 sm:p-4"
    >
      <div class="w-full sm:max-w-md bg-cream rounded-t-3xl sm:rounded-3xl shadow-2xl border border-line p-5 sm:p-6 pb-[max(1.5rem,env(safe-area-inset-bottom))] space-y-5">
        <div class="flex items-start justify-between gap-3">
          <div class="flex items-center gap-3">
            <div class="w-11 h-11 rounded-2xl bg-linen text-jade border border-line grid place-items-center shrink-0">
              <Sparkles class="w-5 h-5" />
            </div>
            <div>
              <h3 class="text-lg font-hoian-serif font-extrabold text-ink">{{ ui.t.authPromptTitle }}</h3>
              <p class="text-xs text-muted mt-0.5">{{ ui.t.authPromptSub }}</p>
            </div>
          </div>
          <button
            type="button"
            @click="ui.closeAuthPrompt()"
            aria-label="Close"
            class="p-1.5 rounded-full text-muted hover:bg-line hover:text-ink"
          >
            <X class="w-5 h-5" />
          </button>
        </div>

        <p class="text-sm text-ink leading-relaxed bg-paper rounded-2xl p-3.5 border border-line">
          {{ ui.authPromptReason || ui.t.authPromptDefault }}
        </p>

        <div class="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
          <button
            type="button"
            @click="goAuth('login')"
            class="min-h-[44px] px-4 py-2.5 rounded-xl bg-jade hover:bg-pine text-white text-sm font-bold flex items-center justify-center gap-1.5 shadow-sm transition"
          >
            <LogIn class="w-4 h-4" /> {{ ui.t.loginNow }}
          </button>
          <button
            type="button"
            @click="goAuth('register')"
            class="min-h-[44px] px-4 py-2.5 rounded-xl bg-pine hover:bg-pine text-white text-sm font-bold flex items-center justify-center gap-1.5 shadow-sm transition"
          >
            <UserPlus class="w-4 h-4" /> {{ ui.t.registerFree }}
          </button>
        </div>

        <button
          type="button"
          @click="ui.closeAuthPrompt()"
          class="w-full py-1.5 text-xs font-semibold text-slate-400 hover:text-slate-600"
        >
          {{ ui.t.keepBrowsing }}
        </button>
      </div>
    </div>
  </transition>
</template>

<style scoped>
.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.18s ease;
}
.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}
</style>
