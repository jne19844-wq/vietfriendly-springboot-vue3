<script setup>
import { computed, watch, onMounted, onUnmounted } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import AppNavbar from '@/components/AppNavbar.vue';
import MemberDetailModal from '@/components/MemberDetailModal.vue';
import VipPaywallModal from '@/components/VipPaywallModal.vue';
import AuthPromptModal from '@/components/AuthPromptModal.vue';

const route = useRoute();
const router = useRouter();
const auth = useAuthStore();
const ui = useUiStore();

const isLoginPage = computed(() => route.name === 'login');
const isAdminArea = computed(() => Boolean(route.meta.isAdminArea) || route.path.startsWith('/admin'));
const isSettings = computed(() => route.name === 'settings');
const systemDark = window.matchMedia('(prefers-color-scheme: dark)');
function applyTheme() {
  const dark = !isAdminArea.value && (ui.theme === 'dark' || (ui.theme === 'system' && systemDark.matches));
  document.documentElement.dataset.theme = dark ? 'dark' : 'light';
  document.querySelector('meta[name="theme-color"]')?.setAttribute('content', dark ? '#101918' : '#F9F5EB');
}
watch([() => ui.theme, isAdminArea], applyTheme, { immediate: true });
systemDark.addEventListener('change', applyTheme);

const isMemberProfile = computed(() => route.name === 'member-profile');
const cachedViews = computed(() => {
  if (isMemberProfile.value) return ['ExploreView', 'PlayView'];
  if (route.name === 'explore') return ['ExploreView'];
  return route.name === 'play' ? ['PlayView'] : [];
});
const focusedChat = computed(() => route.name === 'chat' && Boolean(route.params.partnerId));
const ownLayout = computed(() => isAdminArea.value || isMemberProfile.value || ['play', 'chat', 'settings'].includes(route.name));
const hasBlockingModal = computed(() => Boolean(ui.activeMemberModalId || ui.paywallOpen || ui.authPromptOpen));

watch(() => auth.user?.id, () => {
  ui.closeMemberDetail();
  ui.closePaywall();
  ui.closeAuthPrompt();
}, { flush: 'sync' });

watch(hasBlockingModal, (locked) => {
  document.body.style.overflow = locked ? 'hidden' : '';
}, { immediate: true });

watch(() => auth.needsFaceVerification, (locked) => {
  if (locked && !['profile', 'settings', 'login', 'admin-login'].includes(route.name)) {
    ui.notify('真人自拍认证限时已到，请先完成认证以解锁全部功能', 'info');
    router.replace({ name: 'profile', query: { verify: 'required' } });
  }
});

async function onFaceVerificationRequired(event) {
  if (!auth.isLoggedIn || auth.isAdmin) return;
  await auth.fetchMe();
  const msg = event?.detail?.message || '请先上传主照片并完成真人自拍认证后再继续使用';
  ui.notify(msg, 'info');
  if (route.name !== 'profile') {
    router.replace({ name: 'profile', query: { verify: 'required' } });
  }
}

onMounted(() => {
  window.addEventListener('vf:face-verification-required', onFaceVerificationRequired);
});

onUnmounted(() => {
  window.removeEventListener('vf:face-verification-required', onFaceVerificationRequired);
  systemDark.removeEventListener('change', applyTheme);
  document.body.style.overflow = '';
});
</script>

<template>
  <div
    class="min-h-screen flex flex-col"
    :class="[
      isAdminArea ? 'bg-slate-100 text-slate-900' : 'hoian-canvas text-ink',
      { 'pb-[var(--nav-bottom)]': !isLoginPage && !isAdminArea && !isMemberProfile && !isSettings && !focusedChat,
        'md:pb-[var(--nav-bottom)]': focusedChat }
    ]"
  >
    <AppNavbar v-if="!isLoginPage && !isAdminArea"
      :class="{ 'hidden lg:block': isMemberProfile || isSettings, 'hidden md:block': focusedChat }" />

    <!-- Global Face Verification Grace-Period Countdown Bar -->
    <div
      v-if="!isLoginPage && !isAdminArea && auth.inFaceVerificationGrace && route.name !== 'profile'"
      role="status"
      class="border-b border-amber-200 bg-amber-50 px-3 py-2 text-xs sm:text-sm text-amber-950"
    >
      <div class="mx-auto flex max-w-7xl flex-wrap items-center justify-between gap-2">
        <p class="font-medium leading-snug">
          ⏰ 请在 <strong class="font-extrabold tabular-nums text-amber-900">{{ auth.faceVerificationCountdown }}</strong> 内完成真人自拍认证，逾期将限制浏览与互动功能
        </p>
        <router-link
          to="/profile#my-verification"
          class="inline-flex shrink-0 items-center rounded-lg bg-amber-600 px-3 py-1 text-xs font-bold text-white hover:bg-amber-700"
        >
          立即去认证
        </router-link>
      </div>
    </div>

    <!-- Global Toast Notification -->
    <transition name="fade">
      <div
        v-if="ui.toast"
        class="fixed right-4 left-4 sm:left-auto z-[70] max-w-md px-4 py-3 rounded-xl shadow-lg border text-sm font-medium flex items-center gap-2"
        :class="[
          isAdminArea ? 'top-4' : 'top-[calc(4.25rem+env(safe-area-inset-top))]',
          {
            'bg-rose-600 text-white border-rose-700': ui.toast.type === 'error',
            'bg-emerald-600 text-white border-emerald-700': ui.toast.type === 'success',
            'bg-slate-900 text-white border-slate-800': ui.toast.type === 'info'
          }
        ]"
      >
        <span>{{ ui.toast.text }}</span>
      </div>
    </transition>

    <main
      class="flex-1 w-full min-w-0"
      :class="ownLayout ? '' : 'max-w-7xl mx-auto px-3 sm:px-6 py-3 sm:py-5'"
    >
      <router-view v-slot="{ Component }" :key="auth.user?.id">
        <KeepAlive :include="cachedViews">
          <component :is="Component" />
        </KeepAlive>
      </router-view>
    </main>

    <!-- Consumer Modals (Never rendered inside standalone Admin Console) -->
    <template v-if="!isAdminArea">
      <MemberDetailModal :key="auth.user?.id" />
      <VipPaywallModal />
      <AuthPromptModal />
    </template>
  </div>
</template>

<style scoped>
.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.2s ease;
}
.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}
</style>
