<script setup>
import { ref, watch } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import MemberPhoto from '@/components/MemberPhoto.vue';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import { cityLabel } from '@/i18n/member';
import http from '@/api/http';
import { Lock, Crown, Eye, Heart, Star, NotebookPen, BadgeCheck, Ban, MapPin, Compass } from 'lucide-vue-next';

const router = useRouter();
const ui = useUiStore();
const auth = useAuthStore();
const loading = ref(true);
const activeTab = ref(useRoute().query.tab === 'blocked' ? 'blocked' : 'visitors');
const lists = ref({
  isVipUnlocked: false,
  visitors: [],
  receivedInterests: [],
  favorites: [],
  myNotes: [],
  blocked: []
});

const tabItems = [
  { id: 'visitors', label: '谁看过我', icon: Eye },
  { id: 'receivedInterests', label: '谁对我心动', icon: Heart },
  { id: 'favorites', label: '我的收藏', icon: Star },
  { id: 'myNotes', label: '私人备注', icon: NotebookPen },
  { id: 'blocked', label: '已拉黑', icon: Ban }
];

async function loadLists() {
  loading.value = true;
  try {
    const res = await http.get('/lists');
    lists.value = { blocked: [], ...res };
  } catch (err) {
    ui.notify(err.message || '加载清单失败', 'error');
  } finally {
    loading.value = false;
  }
}

async function unblockMember(card) {
  try {
    await http.delete(`/interactions/${card.id}/block`);
    ui.notify(`已将 ${card.nickname} 移出黑名单`, 'success');
    await loadLists();
  } catch (err) {
    ui.notify(err.message || '解除拉黑失败', 'error');
  }
}

function handleCardClick(card) {
  if (card.isLockedBlur) {
    ui.openPaywall('升级 VIP 会员，解锁查看所有访问过你主页及向你发送心动的真实成员！');
    return;
  }
  const unlocked = (lists.value[activeTab.value] || []).filter((item) => !item.isLockedBlur && item.id);
  ui.setBrowseStrip(unlocked);
  router.push(`/member/${card.id}`);
}

watch(() => [auth.isVip, ui.activeMemberModalId], () => {
  if (!ui.activeMemberModalId) loadLists();
}, { immediate: true });
</script>

<template>
  <div class="space-y-4 sm:space-y-5">
    <!-- Unified Segmented Tab Bar -->
    <div class="rounded-2xl bg-cream border border-line/90 p-2.5 sm:p-3.5 shadow-[0_8px_24px_-20px_rgba(72,42,24,0.22)] flex flex-col sm:flex-row sm:flex-wrap sm:items-center justify-between gap-2.5">
      <div class="flex flex-nowrap sm:flex-wrap items-center gap-1 rounded-xl bg-linen p-1 overflow-x-auto no-scrollbar" role="tablist">
        <button
          v-for="tab in tabItems"
          :key="tab.id"
          type="button"
          role="tab"
          :aria-selected="activeTab === tab.id"
          @click="activeTab = tab.id"
          class="inline-flex items-center gap-1.5 px-3 py-2 rounded-lg text-xs sm:text-sm font-bold transition shrink-0"
          :class="activeTab === tab.id
            ? (tab.id === 'blocked' ? 'bg-ink text-white shadow-sm' : 'bg-cream text-jade shadow-sm')
            : 'text-muted hover:text-ink'"
        >
          <component :is="tab.icon" class="w-3.5 h-3.5 shrink-0" />
          <span>{{ tab.label }}</span>
          <span
            class="rounded-full px-1.5 py-0.5 text-[10px] leading-none tabular-nums"
            :class="activeTab === tab.id
              ? (tab.id === 'blocked' ? 'bg-white/20 text-white' : 'bg-mint text-jade')
              : 'bg-cream/80 text-muted'"
          >
            {{ (lists[tab.id] || []).length }}
          </span>
        </button>
      </div>

      <button
        v-if="!lists.isVipUnlocked"
        type="button"
        @click="ui.openPaywall('解锁「谁看过我」与「谁对我心动」高意向回聊清单')"
        class="w-full sm:w-auto justify-center px-4 py-2.5 sm:py-2 rounded-xl bg-jade hover:bg-pine text-white text-xs font-bold inline-flex items-center gap-1.5 shadow-sm transition active:scale-[0.98]"
      >
        <Crown class="w-4 h-4 text-amber-200" /> 一键解锁全部模糊访客
      </button>
    </div>

    <!-- Skeleton Loading Grid -->
    <div v-if="loading" class="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-3 sm:gap-4">
      <div v-for="n in 8" :key="n" class="aspect-[4/5] rounded-2xl bg-linen animate-pulse border border-line/60"></div>
    </div>

    <!-- Clean Editorial Empty State -->
    <div v-else-if="!lists[activeTab].length" class="rounded-2xl bg-cream border border-line/85 px-6 py-14 text-center space-y-3">
      <span class="mx-auto grid h-12 w-12 place-items-center rounded-2xl bg-mint text-jade">
        <Compass class="w-6 h-6" />
      </span>
      <p class="text-sm font-semibold text-ink">这里暂时还没有记录</p>
      <p class="text-xs text-muted">去发现页逛逛，主动心动或收藏你感兴趣的成员吧</p>
      <router-link to="/browse" class="letter-primary inline-flex mt-1">去认识新朋友</router-link>
    </div>

    <!-- Unified Hoi An Member Cards -->
    <div v-else class="grid grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 gap-3 sm:gap-4">
      <article
        v-for="(item, idx) in lists[activeTab]"
        :key="item.id || idx"
        @click="handleCardClick(item)"
        role="button"
        tabindex="0"
        @keydown.enter="handleCardClick(item)"
        class="group cursor-pointer [overflow-wrap:anywhere] flex flex-col rounded-2xl overflow-hidden bg-cream border border-line/85 shadow-[0_6px_20px_-14px_rgba(32,24,18,0.22)] hover:shadow-[0_14px_30px_-16px_rgba(19,90,75,0.28)] hover:border-jade/40 active:scale-[0.985] transition"
      >
        <div class="relative aspect-[4/5] bg-linen overflow-hidden">
          <MemberPhoto
            v-if="!item.isLockedBlur"
            :src="item.avatarUrl"
            :media-type="item.primaryMediaType"
            :name="item.nickname"
            thumbnail
            class="w-full h-full text-3xl group-hover:scale-[1.04] transition-transform duration-500"
          />
          <div
            v-else
            class="w-full h-full bg-gradient-to-br from-pine/85 via-jade/75 to-amber-700/70"
          ></div>

          <div
            v-if="item.isLockedBlur"
            class="absolute inset-0 backdrop-blur-md bg-slate-950/35 flex flex-col items-center justify-center p-4 text-center text-white"
          >
            <span class="grid h-11 w-11 place-items-center rounded-2xl bg-white/15 border border-white/25 mb-2.5">
              <Lock class="w-5 h-5 text-amber-200" />
            </span>
            <div class="text-xs font-extrabold tracking-wide">资料已模糊保护</div>
            <div class="text-[11px] text-amber-200/95 mt-1 font-medium">升级 VIP 立即查看</div>
          </div>

          <template v-else>
            <div class="absolute inset-0 bg-gradient-to-t from-slate-950/80 via-slate-950/10 to-transparent"></div>
            <div class="absolute inset-x-0 bottom-0 p-2.5 sm:p-3 text-white">
              <div class="flex items-center gap-1.5 text-base sm:text-lg leading-tight">
                <span class="letter-name truncate">{{ item.nickname }}</span>
                <span class="font-hoian-serif text-sm text-white/90 shrink-0">{{ item.age }}</span>
                <BadgeCheck v-if="item.isFaceVerified" class="w-4 h-4 fill-sky-500 text-white shrink-0" />
              </div>
              <p v-if="item.city" class="mt-0.5 flex items-center gap-1 text-[11px] text-white/85 truncate">
                <MapPin class="w-3 h-3 shrink-0 text-[#e1eedf]" />
                <span class="truncate">{{ cityLabel(item.city, ui.t) }}</span>
              </p>
            </div>
          </template>
        </div>

        <div v-if="item.privateNote || activeTab === 'blocked' || item.isLockedBlur" class="p-2.5 sm:p-3 space-y-2">
          <div v-if="item.isLockedBlur" class="text-xs font-semibold text-muted flex items-center justify-between">
            <span>{{ item.nickname }} · {{ item.age }}</span>
            <span class="text-[11px] text-jade font-bold">解锁 →</span>
          </div>
          <p v-if="item.privateNote" class="text-xs bg-amber-50/80 text-amber-950 px-2.5 py-2 rounded-xl border border-amber-200/80 leading-relaxed">
            {{ item.privateNote }}
          </p>
          <button
            v-if="activeTab === 'blocked'"
            type="button"
            @click.stop="unblockMember(item)"
            class="w-full h-9 rounded-xl border border-line bg-paper hover:border-jade/50 hover:bg-mint/50 hover:text-jade text-xs font-bold text-ink transition"
          >
            解除拉黑
          </button>
        </div>
      </article>
    </div>
  </div>
</template>
