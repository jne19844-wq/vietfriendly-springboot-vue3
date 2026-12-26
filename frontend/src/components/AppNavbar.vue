<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue';
import { useRouter, useRoute } from 'vue-router';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import BrandMark from './BrandMark.vue';
import MemberPhoto from './MemberPhoto.vue';
import http from '@/api/http';
import {
  Compass, Flame, MessageCircle, Heart, UserRound, ChevronDown,
  Crown, Zap, LogOut, Languages, Search, Settings
} from 'lucide-vue-next';

const router = useRouter();
const route = useRoute();
const auth = useAuthStore();
const ui = useUiStore();
const menu = ref(null);
const opened = ref(false);
const boosting = ref(false);

const links = computed(() => [
  { name: 'explore', path: '/browse', icon: Compass, label: ui.t.navExplore },
  { name: 'play', path: '/play', icon: Flame, label: ui.t.navPlay },
  { name: 'chat', path: '/chat', icon: MessageCircle, label: ui.t.navChat },
  { name: 'lists', path: '/lists', icon: Heart, label: ui.t.navLists },
  { name: 'profile', path: '/profile', icon: UserRound, label: ui.t.navProfile }
]);

function outside(event) {
  if (!menu.value?.contains(event.target)) opened.value = false;
}
onMounted(() => document.addEventListener('pointerdown', outside));
onUnmounted(() => document.removeEventListener('pointerdown', outside));

const locales = { zh: '中文', en: 'English', vi: 'Tiếng Việt', ko: '한국어' };

async function activateBoost() {
  if (boosting.value || auth.user?.isBoosted) return;
  boosting.value = true;
  try {
    const res = await http.post('/billing/create-checkout-session', { planId: 'boost_30m' });
    if (res.mode === 'STRIPE_HOSTED_REDIRECT' && res.checkoutUrl) {
      window.location.href = res.checkoutUrl;
      return;
    }
    if (res.user) auth.applyOwnUser(res.user);
    else await auth.fetchMe();
    ui.notify('已开启 30 分钟主页置顶', 'success');
  } catch (err) {
    ui.notify(err.message || '开启置顶失败', 'error');
  } finally {
    boosting.value = false;
  }
}

function logout() {
  auth.logout();
  router.replace('/browse');
}

function navigateTo(link, event, navigate) {
  opened.value = false;
  if (!auth.isLoggedIn && link.name !== 'explore') {
    event.preventDefault();
    ui.openAuthPrompt(ui.t.authPromptDefault, link.path);
    return;
  }
  navigate(event);
}
</script>

<template>
  <header class="site-bar">
    <div class="mx-auto flex h-full max-w-7xl items-center justify-between gap-2 px-3 sm:px-6 lg:px-8" @keydown.esc="opened = false">
      <router-link to="/browse" class="flex min-h-11 shrink-0 items-center"><BrandMark /></router-link>
      <nav aria-label="主导航" class="main-nav">
        <router-link v-for="link in links" :key="link.name" :to="link.path" custom v-slot="{ href, navigate }">
          <a :href="href" @click="navigateTo(link, $event, navigate)"
            :aria-current="(route.name === 'settings' ? 'profile' : route.name) === link.name ? 'page' : undefined"
            :class="{ active: (route.name === 'settings' ? 'profile' : route.name) === link.name }">
            <span class="relative">
              <component :is="link.icon" class="h-5 w-5" :stroke-width="1.8" />
              <span v-if="auth.isLoggedIn && link.name === 'chat' && auth.user?.showUnreadBadge !== false && auth.user?.unreadCount"
                class="absolute -right-3 -top-2 min-w-4 rounded-full bg-rose-600 px-1 text-center text-[10px] leading-4 text-white ring-2 ring-cream">
                {{ Math.min(99, auth.user.unreadCount) }}
              </span>
            </span>
            <span class="max-w-full truncate">{{ link.label }}</span>
          </a>
        </router-link>
      </nav>

      <div v-if="auth.isLoggedIn" class="flex shrink-0 items-center gap-1 sm:gap-3 lg:gap-5">
        <router-link v-if="route.name === 'play'" to="/browse#member-search"
          :aria-label="ui.t.searchHint" class="letter-action lg:hidden"><Search class="h-5 w-5" /></router-link>
        <label class="relative hidden min-h-11 items-center gap-2 text-sm sm:flex">
          <Languages class="h-5 w-5 text-muted" />
          <span class="lg:hidden xl:inline">{{ locales[ui.lang] }}</span>
          <span class="hidden uppercase lg:inline xl:hidden">{{ ui.lang }}</span>
          <ChevronDown class="h-3.5 w-3.5" />
          <select aria-label="Language" :value="ui.lang" @change="ui.setLang($event.target.value, true)"
            class="absolute inset-0 w-full cursor-pointer opacity-0">
            <option v-for="(name, code) in locales" :key="code" :value="code">{{ name }}</option>
          </select>
        </label>
        <button v-if="!auth.isVip" @click="ui.openPaywall(ui.t.upgradeVip)" :title="ui.t.upgradeVip" class="min-h-11">
          <span class="vip"><Crown class="h-4 w-4" /> VIP</span>
        </button>
        <span v-else class="vip hidden sm:inline-flex"><Crown class="h-4 w-4" /> VIP</span>

        <div ref="menu" class="relative" @keydown.esc="opened = false">
          <button @click="opened = !opened" :aria-expanded="opened" :aria-label="ui.t.navProfile"
            class="flex min-h-11 min-w-11 items-center justify-center gap-1.5 text-muted">
            <span class="relative block h-9 w-9 shrink-0">
              <MemberPhoto v-if="auth.user.avatarUrl" :src="auth.user.avatarUrl" :media-type="auth.user.primaryMediaType"
                :name="auth.user.nickname" :autoplay="false" class="block h-9 w-9 overflow-hidden rounded-full object-cover text-xs" />
              <span v-else class="grid h-9 w-9 place-items-center rounded-full bg-mint font-bold text-jade">
                {{ auth.user.nickname?.[0] || auth.user.username?.[0] }}
              </span>
              <span class="absolute bottom-0 right-0 h-2.5 w-2.5 rounded-full ring-2 ring-cream"
                :class="auth.wsConnected ? 'bg-emerald-500' : 'bg-amber-500'" :title="auth.wsConnected ? ui.t.chatConnected : ui.t.reconnecting"></span>
            </span>
            <ChevronDown class="hidden h-4 w-4 sm:block" />
          </button>
          <div v-if="opened" class="letter-menu">
            <div class="border-b border-line px-3 py-2">
              <div class="truncate font-bold">{{ auth.user.nickname }} <span v-if="auth.isVip" class="text-xs text-amber-700">VIP</span></div>
              <div class="mt-0.5 text-xs" :class="auth.wsConnected ? 'text-emerald-700' : 'text-amber-700'">
                {{ auth.wsConnected ? ui.t.chatConnected : ui.t.reconnecting }}
              </div>
            </div>
            <label class="flex items-center justify-between px-3 py-3 text-sm sm:hidden">
              <Languages class="h-4 w-4" />
              <select aria-label="Language" :value="ui.lang" @change="ui.setLang($event.target.value, true)" class="bg-cream">
                <option v-for="(name, code) in locales" :key="code" :value="code">{{ name }}</option>
              </select>
            </label>
            <router-link to="/profile" @click="opened = false"><UserRound class="h-4 w-4" />{{ ui.t.navProfile }}</router-link>
            <router-link to="/settings" @click="opened = false"><Settings class="h-4 w-4" />{{ ui.t.settings.title }}</router-link>
            <button @click="activateBoost" :disabled="boosting || auth.user.isBoosted" class="text-jade">
              <Zap class="h-4 w-4" />{{ auth.user.isBoosted ? ui.t.boostingLabel : ui.t.boostBtn }}
            </button>
            <button @click="logout"><LogOut class="h-4 w-4" /> {{ ui.t.logoutBtn }}</button>
          </div>
        </div>
      </div>
      <div v-else class="flex items-center gap-1 text-xs font-bold sm:gap-3 sm:text-sm">
        <select aria-label="Language" :value="ui.lang" @change="ui.setLang($event.target.value, true)"
          class="h-11 w-11 cursor-pointer bg-transparent !text-xs sm:w-20 sm:!text-sm">
          <option value="zh">中文</option><option value="en">EN</option>
          <option value="vi">VI</option><option value="ko">한국어</option>
        </select>
        <router-link to="/login" class="flex min-h-11 items-center whitespace-nowrap px-1 hover:text-jade sm:px-3">
          {{ ui.t.loginBtnShort }}
        </router-link>
        <router-link :to="{ path: '/login', query: { mode: 'register' } }"
          class="flex min-h-10 items-center whitespace-nowrap rounded-lg bg-jade px-2 text-white hover:bg-pine sm:px-4">
          {{ ui.t.registerBtnShort }}
        </router-link>
      </div>
    </div>
  </header>
</template>

<style scoped>
.site-bar {
  @apply sticky top-0 z-40 border-b border-line bg-cream;
  height: var(--nav-top);
  padding-top: env(safe-area-inset-top);
}
.vip {
  @apply items-center gap-1.5 rounded-full bg-[#faebc9] px-3 py-2 text-xs font-bold text-[#915813];
}
button .vip { display: flex; }
label:focus-within { outline: 2px solid theme('colors.jade'); outline-offset: 3px; }
.main-nav {
  @apply flex h-full min-w-0 items-stretch;
  gap: clamp(4px, 1.6vw, 30px);
}
.main-nav a {
  @apply relative flex min-w-0 items-center justify-center gap-2 px-3 text-[15px] text-muted hover:text-jade;
}
.main-nav a.active { @apply font-bold text-jade; }
.main-nav a.active::after {
  content: "";
  position: absolute;
  background: currentColor;
  inset: auto 0 -1px;
  border-radius: 4px 4px 0 0;
  height: 3px;
}
@media (min-width: 1024px) and (max-width: 1200px) {
  .main-nav { gap: 4px; }
  .main-nav a { padding-inline: 7px; gap: 5px; font-size: 14px; }
  .site-bar > div { padding-inline: 18px; }
  .site-bar > div > div { gap: 10px; }
}
@media (max-width: 1023px) {
  .main-nav {
    @apply fixed inset-x-0 bottom-0 z-40 gap-0 border-t border-line bg-cream;
    height: var(--nav-bottom);
    padding-bottom: env(safe-area-inset-bottom);
  }
  .main-nav a { flex: 1; flex-direction: column; font-size: clamp(11px,3.1vw,12px); gap: 3px; padding: 4px 2px 2px; }
  .main-nav a.active::after { display: none; }
}
@media (max-width: 420px) {
  .site-bar :deep(a > span[title]) { font-size: clamp(.9rem, 4.65vw, 1.15rem); gap: 3px; }
}
</style>
