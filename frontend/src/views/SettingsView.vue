<script setup>
import { computed, nextTick, ref, watch } from 'vue';
import { useRouter, useRoute } from 'vue-router';
import {
  Bell, ChevronLeft, ChevronRight, CircleHelp, Download, HeartHandshake,
  KeyRound, LogOut, Moon, RefreshCw, ShieldCheck, Star, Trash2
} from 'lucide-vue-next';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import { appVersion, clearSiteCache } from '@/api/settings';
import SettingsPanel from '@/components/SettingsPanel.vue';

const ui = useUiStore();
const auth = useAuthStore();
const t = computed(() => ui.t.settings);
const route = useRoute();
const router = useRouter();
const groups = [
  { messages: Bell, account: KeyRound, privacy: ShieldCheck, theme: Moon },
  { version: RefreshCw, cache: Trash2, about: CircleHelp, guidelines: HeartHandshake, rating: Star, downloads: Download }
];
const section = computed(() => groups.some(items => Object.hasOwn(items, route.params.section)) ? route.params.section : '');
const current = computed(() => section.value || 'messages');
const detailTitle = ref(null);
const confirmation = ref(null);
const action = ref('');
const clearing = ref(false);

function confirmAction(name) {
  action.value = name;
  confirmation.value.showModal();
}

async function proceed() {
  if (clearing.value) return;
  if (action.value === 'logout') {
    confirmation.value.close();
    auth.logout();
    router.replace('/login');
    return;
  }
  clearing.value = true;
  try {
    await clearSiteCache();
    window.location.reload();
  } catch (err) {
    clearing.value = false;
    confirmation.value.close();
    ui.notify(err.httpStatus ? err.message : t.value.error, 'error');
  }
}

watch(section, async () => {
  await nextTick();
  window.scrollTo({ top: 0, behavior: 'instant' });
  if (section.value) detailTitle.value?.focus({ preventScroll: true });
}, { immediate: true });
</script>

<template>
  <div v-if="auth.user" class="settings-page">
    <header class="settings-header">
      <router-link :to="section ? '/settings' : '/profile'" replace class="letter-action lg:hidden" :aria-label="t.back">
        <ChevronLeft class="h-6 w-6" />
      </router-link>
      <router-link to="/profile" class="letter-action hidden lg:inline-flex" :aria-label="ui.t.navProfile">
        <ChevronLeft class="h-6 w-6" />
      </router-link>
      <h1 class="min-w-0 truncate text-center text-[17px] font-bold lg:text-left lg:text-2xl">
        <span class="lg:hidden">{{ section ? t[section] : t.title }}</span>
        <span class="hidden lg:inline">{{ t.title }}</span>
      </h1>
    </header>

    <div class="settings-layout">
      <nav :aria-label="t.title" :class="section ? 'hidden lg:block' : ''" class="space-y-4">
        <div v-for="(group, index) in groups" :key="index" class="settings-group">
          <router-link v-for="(icon, key) in group" :key="key" :to="'/settings/' + key" class="settings-row"
            :class="{ 'is-active': current === key }">
            <component :is="icon" class="hidden h-[18px] w-[18px] shrink-0 lg:block" />
            <span class="min-w-0 flex-1">{{ t[key] }}</span>
            <span v-if="key === 'version'" class="minor"><span class="hidden min-[375px]:inline">{{ t.current }} </span>{{ appVersion }}</span>
            <span v-else-if="key === 'theme'" class="minor">{{ t[ui.theme] }}</span>
            <span v-else-if="key === 'rating' && auth.user.appRating" class="minor">{{ auth.user.appRating }} / 5</span>
            <ChevronRight class="h-5 w-5 shrink-0 opacity-35" :stroke-width="2.3" />
          </router-link>
        </div>
        <div class="settings-group">
          <button type="button" class="settings-row signout" @click="confirmAction('logout')">
            <LogOut class="hidden h-[18px] w-[18px] lg:block" />{{ t.logout }}
          </button>
        </div>
      </nav>
      <section class="min-w-0 space-y-4" :class="section ? '' : 'hidden lg:block'">
        <h2 ref="detailTitle" tabindex="-1" class="sr-only text-xl font-bold outline-none lg:not-sr-only lg:pb-1">
          {{ t[current] }}
        </h2>
        <SettingsPanel :key="current" :section="current" @clear="confirmAction('cache')" />
      </section>
    </div>

    <dialog ref="confirmation" aria-labelledby="confirm-action" @cancel="clearing && $event.preventDefault()"
      class="m-auto w-[calc(100%-2.5rem)] max-w-sm rounded-2xl bg-cream p-5 text-ink shadow-xl backdrop:bg-black/50">
      <h2 id="confirm-action" class="text-lg font-bold">{{ action === 'logout' ? t.logoutConfirm : t.cacheConfirm }}</h2>
      <p class="my-3 break-all text-sm leading-relaxed text-muted">{{ action === 'logout' ? auth.user.email : t.cacheHint }}</p>
      <div class="mt-5 flex gap-3">
        <button type="button" class="letter-secondary flex-1" autofocus :disabled="clearing" @click="confirmation.close()">{{ t.cancel }}</button>
        <button type="button" class="letter-primary flex-1" :class="{ 'bg-rose-600 enabled:hover:bg-rose-700': action === 'logout' }"
          :disabled="clearing" @click="proceed">{{ clearing ? t.processing : t[action] }}</button>
      </div>
    </dialog>
  </div>
</template>

<style scoped>
.settings-page {
  --settings-card: #fff;
  --settings-label: #17201d;
  --settings-secondary: #737d80;
  min-height: 100dvh;
  color: var(--settings-label);
  background: #eff2f7;
}
.settings-header {
  padding: env(safe-area-inset-top) .5rem 0;
  min-height: calc(54px + env(safe-area-inset-top));
  background: var(--settings-card);
  @apply sticky top-0 z-30 grid grid-cols-[44px_minmax(0,1fr)_44px] items-center;
}
.settings-layout {
  padding: 1rem 1rem calc(1.5rem + env(safe-area-inset-bottom));
}
.settings-group { background: var(--settings-card); @apply overflow-hidden rounded-xl; }
.settings-row {
  @apply flex min-h-[56px] w-full items-center gap-2 px-4 py-3 text-left text-base font-medium transition-colors hover:bg-mint/60 active:bg-mint;
}
.settings-row .minor { font-size: .875rem; color: var(--settings-secondary); }
.signout { color: #dc3745; }
[data-theme="dark"] .settings-page {
  --settings-card: rgb(var(--vf-cream));
  --settings-label: rgb(var(--vf-ink));
  --settings-secondary: rgb(var(--vf-muted));
  background: rgb(var(--vf-paper));
}
[data-theme="dark"] .signout { color: #ff929a; }
@media (min-width: 1024px) {
  .settings-page {
    min-height: calc(100dvh - var(--nav-top));
    --settings-card: rgb(var(--vf-cream));
    --settings-label: rgb(var(--vf-ink));
    --settings-secondary: rgb(var(--vf-muted));
    @apply bg-paper;
  }
  .settings-header, .settings-layout { @apply mx-auto max-w-5xl; }
  .settings-header { @apply static flex gap-1 bg-transparent px-4 pb-3 pt-5; }
  .settings-layout { @apply grid grid-cols-[340px_minmax(0,1fr)] gap-8 px-6 pb-10 pt-0; }
  .settings-group { @apply rounded-2xl border border-line p-1.5; }
  .settings-row { @apply min-h-12 gap-3 rounded-xl px-3 text-sm font-semibold; }
  .settings-row .minor { @apply text-xs; }
  .settings-row.is-active { @apply bg-mint text-jade; }
}
</style>
