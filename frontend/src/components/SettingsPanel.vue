<script setup>
import { computed, ref } from 'vue';
import { Ban, Check, ChevronRight, Download, FileText, LocateFixed, LockKeyhole, Moon, Smartphone, Star, Sun, SunMoon } from 'lucide-vue-next';
import { useUiStore } from '@/stores/uiStore';
import { useAuthStore } from '@/stores/authStore';
import { appVersion, hasNewBuild, mediaFiles, profileFile, saveText } from '@/api/settings';
import http from '@/api/http';
import BrandMark from './BrandMark.vue';
import PrivacySettings from './PrivacySettings.vue';

defineProps({ section: { type: String, required: true } });
defineEmits(['clear']);
const auth = useAuthStore();
const ui = useUiStore();
const t = computed(() => ui.t.settings);
const preferences = [
  ['messageAlerts', 'alertsHelp'],
  ['showUnreadBadge', 'unreadHelp'],
  ['showMessagePreview', 'previewHelp']
];
const themes = { light: Sun, dark: Moon, system: SunMoon };
const busy = ref(false);
const rating = ref(auth.user.appRating || 0);
const update = ref('');
const files = computed(() => mediaFiles(auth.user));
const password = ref('');
const newPassword = ref('');
const confirmation = ref('');

async function save(patch) {
  if (busy.value) return;
  busy.value = true;
  try {
    const me = await http.put('/profile/settings', patch);
    // Only update the submitted preferences, preserving incoming messages.
    for (const key of Object.keys(patch)) auth.user[key] = me[key];
    if (patch.appRating) ui.notify(t.value.rateThanks, 'success');
  } catch (err) {
    ui.notify(err.message || t.value.error, 'error');
  } finally {
    busy.value = false;
  }
}

async function changePassword() {
  if (busy.value) return;
  if (newPassword.value !== confirmation.value) return ui.notify(t.value.passwordMismatch, 'error');
  busy.value = true;
  try {
    await http.put('/auth/password', { currentPassword: password.value, newPassword: newPassword.value });
    password.value = newPassword.value = confirmation.value = '';
    ui.notify(t.value.passwordSaved, 'success');
  } catch (err) {
    ui.notify(err.message || t.value.error, 'error');
  } finally {
    busy.value = false;
  }
}

async function checkVersion() {
  if (update.value === 'available') return window.location.reload();
  busy.value = true;
  try {
    update.value = await hasNewBuild() ? 'available' : 'latest';
  } catch {
    update.value = 'error';
  } finally {
    busy.value = false;
  }
}
</script>

<template>
  <div v-if="section === 'messages'" class="panel divide-y divide-line">
    <button v-for="[key, help] in preferences" :key="key" type="button"
      class="option" role="switch" :aria-checked="!!auth.user[key]" :aria-label="t[key]"
      :disabled="busy" @click="save({ [key]: !auth.user[key] })">
      <span class="min-w-0 flex-1">
        <span class="block font-semibold">{{ t[key] }}</span>
        <span class="mt-1 block text-xs leading-relaxed text-muted sm:text-sm">{{ t[help] }}</span>
      </span>
      <span class="relative h-6 w-11 shrink-0 rounded-full transition-colors" :class="auth.user[key] ? 'bg-jade' : 'bg-[#aab4b0]'">
        <span class="absolute left-[3px] top-[3px] h-[18px] w-[18px] rounded-full bg-[#fff] shadow-sm transition-transform"
          :class="{ 'translate-x-5': auth.user[key] }"></span>
      </span>
    </button>
  </div>

  <template v-else-if="section === 'account'">
    <div class="panel divide-y divide-line">
      <div class="option flex-wrap">
        <span class="font-semibold">{{ t.email }}</span>
        <span class="min-w-0 break-all text-sm text-muted">{{ auth.user.email }}</span>
      </div>
      <router-link to="/profile#my-verification" class="option">
        <Smartphone class="h-5 w-5 text-jade" /><span class="flex-1">{{ ui.t.myVerification }}</span>
        <span class="text-sm text-muted">{{ Number(auth.user.isFaceVerified) + Number(auth.user.phoneVerified) }} / 2</span>
        <ChevronRight class="h-4 w-4 text-muted" />
      </router-link>
    </div>
    <form class="panel space-y-4 py-5" @submit.prevent="changePassword">
      <h3 class="flex items-center gap-2 font-bold"><LockKeyhole class="h-5 w-5 text-jade" />{{ t.changePassword }}</h3>
      <p class="text-sm text-muted">{{ t.passwordHelp }}</p>
      <label>{{ t.old }}<input v-model="password" required type="password" autocomplete="current-password" /></label>
      <label>{{ t.newPassword }}<input v-model="newPassword" required minlength="6" maxlength="64" type="password" autocomplete="new-password" /></label>
      <label>{{ t.confirmPassword }}<input v-model="confirmation" required minlength="6" maxlength="64" type="password" autocomplete="new-password" /></label>
      <button class="letter-primary" type="submit" :disabled="busy">{{ busy ? t.processing : t.changePassword }}</button>
    </form>
  </template>

  <template v-else-if="section === 'privacy'">
    <div class="panel divide-y divide-line">
      <router-link to="/browse?tab=nearby" class="option">
        <LocateFixed class="h-5 w-5 text-jade" /><span class="flex-1">{{ t.location }}</span>
        <ChevronRight class="h-4 w-4 text-muted" />
      </router-link>
      <router-link to="/lists?tab=blocked" class="option">
        <Ban class="h-5 w-5 text-jade" /><span class="flex-1">{{ t.blocked }}</span>
        <ChevronRight class="h-4 w-4 text-muted" />
      </router-link>
    </div>
    <PrivacySettings hide-demo />
  </template>

  <div v-else-if="section === 'theme'" class="panel py-5">
    <div role="group" :aria-label="t.theme" class="grid grid-cols-3 gap-2">
      <button v-for="(icon, key) in themes" :key="key" type="button" :aria-pressed="ui.theme === key"
        class="flex min-h-28 flex-col items-center justify-center gap-2 rounded-xl border px-1 text-sm font-semibold"
        :class="ui.theme === key ? 'border-jade bg-mint text-jade' : 'border-line text-muted hover:bg-linen'"
        @click="ui.setTheme(key)">
        <component :is="icon" class="h-6 w-6" />
        {{ t[key] }}
        <Check class="h-4 w-4" :class="{ invisible: ui.theme !== key }" />
      </button>
    </div>
    <p class="mt-4 text-sm leading-relaxed text-muted">{{ t.themeHint }}</p>
  </div>

  <div v-else-if="section === 'version' || section === 'about'" class="panel space-y-4 py-8 text-center">
    <BrandMark />
    <p class="text-sm text-muted">{{ t.current }} {{ appVersion }}</p>
    <template v-if="section === 'version'">
      <p v-if="update" role="status" class="text-sm">{{ t[update] }}</p>
      <button type="button" class="letter-primary" :disabled="busy" @click="checkVersion">
        {{ busy ? t.processing : update === 'available' ? t.reload : t.check }}
      </button>
    </template>
    <p v-else class="mx-auto max-w-md text-left text-sm leading-7">{{ t.aboutText }}</p>
  </div>

  <div v-else-if="section === 'cache'" class="panel space-y-5 py-5">
    <p class="text-sm leading-7 text-muted">{{ t.cacheHint }}</p>
    <button type="button" class="letter-primary" @click="$emit('clear')">{{ t.cache }}</button>
  </div>

  <ol v-else-if="section === 'guidelines'" class="panel divide-y divide-line">
    <li v-for="(rule, index) in t.rules" :key="rule" class="flex items-start gap-3 py-5 text-[15px] leading-7">
      <span class="grid h-7 w-7 shrink-0 place-items-center rounded-full bg-mint text-xs font-bold text-jade">{{ index + 1 }}</span>
      {{ rule }}
    </li>
  </ol>

  <div v-else-if="section === 'rating'" class="panel space-y-4 py-7 text-center">
    <h3 class="font-semibold">{{ t.ratePrompt }}</h3>
    <div class="flex justify-center" role="group" :aria-label="t.rating">
      <button v-for="n in 5" :key="n" type="button" class="letter-action" :disabled="busy" :aria-label="n + ' / 5'"
        :aria-pressed="rating === n" @click="rating = n">
        <Star class="h-7 w-7" :class="n <= rating ? 'fill-amber-400 text-amber-500' : 'text-muted'" />
      </button>
    </div>
    <p class="text-xs text-muted">{{ t.rateHint }}</p>
    <button class="letter-primary" :disabled="busy || !rating || rating === auth.user.appRating"
      type="button" @click="save({ appRating: rating })">{{ busy ? t.processing : t.rateSubmit }}</button>
  </div>

  <template v-else-if="section === 'downloads'">
    <div class="panel divide-y divide-line">
      <button type="button" class="option" @click="saveText('VietFriendly-profile.json', profileFile(auth.user), 'application/json')">
        <FileText class="h-5 w-5 text-jade" /><span class="flex-1">{{ t.profileFile }}</span>
        <small class="text-muted">JSON</small><Download class="h-4 w-4" />
      </button>
      <button type="button" class="option" @click="saveText('VietFriendly-guidelines.txt', [t.guidelines, ...t.rules].join('\n\n'))">
        <FileText class="h-5 w-5 text-jade" /><span class="flex-1">{{ t.guidelines }}</span>
        <small class="text-muted">TXT</small><Download class="h-4 w-4" />
      </button>
    </div>
    <div v-if="files.length" class="panel divide-y divide-line">
      <a v-for="file in files" :key="file.index" class="option" :href="file.href"
        :download="file.local ? file.name : undefined" :target="file.local ? undefined : '_blank'" rel="noopener noreferrer">
        <span class="flex-1">{{ file.mediaType === 'VOICE' ? t.voice : t.album + ' ' + file.index }}</span>
        <span class="text-xs font-semibold text-jade">{{ file.local ? t.download : t.openFile }}</span>
        <component :is="file.local ? Download : ChevronRight" class="h-4 w-4" />
      </a>
    </div>
  </template>
</template>

<style scoped>
.panel {
  background-color: var(--settings-card);
  @apply rounded-xl px-4 text-ink lg:rounded-2xl lg:border lg:border-line lg:px-6;
}
.option { @apply flex min-h-14 w-full items-center justify-between gap-3 py-4 text-left text-[15px]; }
a.option:hover, button.option:hover { @apply text-jade; }
label { @apply block text-sm font-semibold; }
input { @apply mt-1.5 block min-h-11 w-full rounded-xl border border-line bg-paper px-3 text-base font-normal; }
</style>
