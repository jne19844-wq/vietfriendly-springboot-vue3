<script setup>
import { ref, computed, onMounted, onUnmounted, watch, onActivated, onDeactivated } from 'vue';
import MemberPhoto from '@/components/MemberPhoto.vue';
import { useRouter } from 'vue-router';
import { useUiStore } from '@/stores/uiStore';
import { useLetter } from '@/composables/useLetter';
import SendStatus from '@/components/SendStatus.vue';
import VoiceCard from '@/components/VoiceCard.vue';
import MoreActions from '@/components/MoreActions.vue';
import { cityLabel, languageLabels } from '@/i18n/member';
import { formatRelativeActivity } from '@/api/browseCursor';
import { computeCardDragState, detectHorizontalSwipe } from '@/api/touchGesture';
import http from '@/api/http';
import {
  ArrowUpRight,
  BadgeCheck,
  Briefcase,
  ChevronLeft,
  ChevronRight,
  Languages,
  Maximize2,
  UserRound,
  X,
  Heart,
  Send,
  MapPin,
  Star
} from 'lucide-vue-next';

const ui = useUiStore();
const router = useRouter();

const deck = ref([]);
const currentIndex = ref(0);
const activePhotoIdx = ref(0);
const lightboxOpen = ref(false);
const directText = ref('');
const loading = ref(true);
const busy = ref(false);
const drag = ref({ active: false, x: 0, rotate: 0, intent: null, progress: 0 });
let startX = 0;
let startY = 0;
let trackingDrag = false;

const currentCard = computed(() => deck.value[currentIndex.value] || null);

const galleryItems = computed(() => {
  const card = currentCard.value;
  if (!card) return [];
  const items = (card.photos || [])
    .filter((p) => p?.url)
    .map((p) => ({
      id: p.id,
      url: p.url,
      mediaType: p.mediaType || inferMediaType(p.url),
      posterUrl: p.posterUrl || null,
      isPrimary: Boolean(p.isPrimary)
    }));
  if (items.length) return items;
  return card.avatarUrl
    ? [{
        id: 'avatar',
        url: card.avatarUrl,
        mediaType: card.primaryMediaType || inferMediaType(card.avatarUrl),
        posterUrl: null,
        isPrimary: true
      }]
    : [];
});

const activePhoto = computed(() => {
  return galleryItems.value[activePhotoIdx.value] || galleryItems.value[0] || {
    url: currentCard.value?.avatarUrl || '',
    mediaType: currentCard.value?.primaryMediaType || 'IMAGE',
    posterUrl: null
  };
});

function inferMediaType(url) {
  if (!url) return 'IMAGE';
  const clean = url.split('?')[0].toLowerCase();
  return clean.endsWith('.mp4') || clean.endsWith('.webm') || clean.endsWith('.mov') || clean.endsWith('.m4v')
    ? 'VIDEO'
    : 'IMAGE';
}

function prevPhoto() {
  if (galleryItems.value.length <= 1) return;
  activePhotoIdx.value = (activePhotoIdx.value - 1 + galleryItems.value.length) % galleryItems.value.length;
}

function nextPhoto() {
  if (galleryItems.value.length <= 1) return;
  activePhotoIdx.value = (activePhotoIdx.value + 1) % galleryItems.value.length;
}

watch(() => currentCard.value?.id, () => {
  activePhotoIdx.value = 0;
  lightboxOpen.value = false;
});

function onKeyDown(e) {
  if (!lightboxOpen.value) return;
  if (e.key === 'Escape') {
    lightboxOpen.value = false;
  } else if (e.key === 'ArrowLeft') {
    prevPhoto();
  } else if (e.key === 'ArrowRight') {
    nextPhoto();
  }
}

const { status, cooldown, sendLetter } = useLetter(() => currentCard.value?.id);
const city = computed(() => cityLabel(currentCard.value?.city, ui.t));
const profileLink = computed(() => '/member/' + currentCard.value?.id);
let active = true;
onActivated(() => {
  active = true;
  window.scrollTo(0, 0);
});
onDeactivated(() => {
  active = false;
  lightboxOpen.value = false;
  cancelDrag();
});
watch(() => ui.memberReactionSync, patch => {
  if (!currentCard.value || patch?.memberId !== currentCard.value.id) return;
  if ('isInterested' in patch) currentCard.value.isInterested = patch.isInterested;
  if ('isFavorited' in patch) currentCard.value.isFavorited = patch.isFavorited;
});

const cardTransformStyle = computed(() => {
  if (!drag.value.active && drag.value.x === 0) return {};
  return {
    transform: `translate3d(${drag.value.x}px, 0, 0) rotate(${drag.value.rotate}deg)`,
    transition: trackingDrag ? 'none' : 'transform 220ms cubic-bezier(0.22, 1, 0.36, 1)'
  };
});

function onCardTouchStart(e) {
  if (busy.value || e.touches.length !== 1 || e.target.closest('a, button')) return cancelDrag();
  trackingDrag = true;
  startX = e.touches[0].clientX;
  startY = e.touches[0].clientY;
}

function onCardTouchMove(e) {
  if (!trackingDrag || !e.touches?.[0]) return;
  const dx = e.touches[0].clientX - startX;
  const dy = e.touches[0].clientY - startY;
  drag.value = computeCardDragState(dx, dy, 85);
}

function cancelDrag() {
  trackingDrag = false;
  drag.value = { active: false, x: 0, rotate: 0, intent: null, progress: 0 };
}

function onCardTouchEnd(event) {
  const touch = event.changedTouches[0];
  const direction = trackingDrag && touch && detectHorizontalSwipe(startX, startY, touch.clientX, touch.clientY, 85);
  cancelDrag();
  if (direction) rateCard(direction === 'right' ? 'interest' : 'hide-play');
}

async function toggleFavorite() {
  if (busy.value || !currentCard.value) return;
  busy.value = true;
  const card = currentCard.value;
  try {
    const result = await http.post('/interactions/' + card.id + '/favorite');
    card.isFavorited = result.favorited;
    ui.syncMemberReaction(card.id, { isFavorited: result.favorited });
    ui.notify(result.favorited ? ui.t.favorited : '已取消收藏');
  } catch (err) {
    ui.notify(err.message || '操作失败', 'error');
  } finally {
    busy.value = false;
  }
}

async function loadDeck() {
  loading.value = true;
  try {
    deck.value = await http.get('/members/play-deck');
    currentIndex.value = 0;
    activePhotoIdx.value = 0;
  } catch (err) {
    ui.notify(err.message || '加载速配卡片失败', 'error');
  } finally {
    loading.value = false;
  }
}

async function rateCard(action) {
  if (!currentCard.value || busy.value) return;
  busy.value = true;
  const card = currentCard.value;
  try {
    await http.post(`/interactions/${card.id}/${action}`);
    if (action === 'interest') ui.notify(`已向 ${card.nickname} 发送心动提醒`, 'success');
    currentIndex.value++;
    activePhotoIdx.value = 0;
    directText.value = '';
  } catch (err) {
    ui.notify(err.message || '操作失败，请重试', 'error');
  } finally {
    busy.value = false;
  }
}

async function sendInstantMessage() {
  const targetId = currentCard.value?.id;
  if (!targetId || !directText.value.trim() || busy.value) return;
  busy.value = true;
  try {
    const result = await sendLetter(directText.value);
    if (!result || targetId !== currentCard.value?.id) return;
    directText.value = '';
    if (active) router.push(`/chat/${targetId}`);
  } finally {
    busy.value = false;
  }
}

onMounted(() => {
  loadDeck();
  window.addEventListener('keydown', onKeyDown);
});

onUnmounted(() => {
  window.removeEventListener('keydown', onKeyDown);
});
</script>

<template>
  <div class="play-stage">
    <div v-if="loading" class="py-20 text-center text-muted" role="status">{{ ui.t.playLoading }}</div>
    <div v-else-if="!currentCard" class="mx-auto max-w-md space-y-5 py-20 text-center">
      <p class="font-medium">{{ ui.t.playEmpty }}</p>
      <router-link class="letter-primary" to="/browse">{{ ui.t.backBrowseBtn }}</router-link>
    </div>

    <article v-else :key="currentCard.id" class="play-layout">
      <!-- Left / Top Media Column: Main Portrait + All Photos Strip -->
      <div class="portrait-col">
        <div :style="cardTransformStyle" class="portrait relative touch-pan-y select-none overflow-hidden rounded-xl bg-mint"
          @touchstart.passive="onCardTouchStart" @touchmove.passive="onCardTouchMove"
          @touchend.passive="onCardTouchEnd" @touchcancel.passive="cancelDrag">
          <MemberPhoto
            :key="activePhoto.url || activePhotoIdx"
            :src="activePhoto.url"
            :media-type="activePhoto.mediaType"
            :poster="activePhoto.posterUrl"
            :name="currentCard.nickname"
            eager
            class="h-full w-full rounded-xl object-cover text-6xl"
          />

          <div class="pointer-events-none absolute inset-0 rounded-xl bg-gradient-to-t from-[#102a21]/90 via-transparent via-40% to-black/25"></div>

          <!-- Top Story Progress Bars (when multiple photos) -->
          <div v-if="galleryItems.length > 1" class="absolute inset-x-3 top-2.5 z-10 flex gap-1.5">
            <button
              v-for="(item, idx) in galleryItems"
              :key="item.id || idx"
              type="button"
              :aria-label="`${idx + 1} / ${galleryItems.length}`"
              @click.stop="activePhotoIdx = idx"
              class="h-1 flex-1 rounded-full transition-all"
              :class="idx === activePhotoIdx ? 'bg-white shadow-sm' : 'bg-white/40 hover:bg-white/70'"
            />
          </div>

          <!-- Online / Last Active Badge -->
          <span
            v-if="currentCard.online || currentCard.lastOnlineAt"
            class="absolute left-3 inline-flex items-center gap-2 rounded-full bg-[#173d32]/85 px-3 py-1.5 text-xs font-bold text-white backdrop-blur-sm lg:left-4"
            :class="galleryItems.length > 1 ? 'top-6' : 'top-3 lg:top-4'"
          >
            <span class="h-2 w-2 rounded-full" :class="currentCard.online ? 'bg-emerald-300' : 'bg-stone-300'"></span>
            {{ currentCard.online ? ui.t.online : formatRelativeActivity(currentCard.lastOnlineAt, false, ui.t) }}
          </span>

          <!-- Top-Right Controls: Fullscreen / Photo Counter + MoreActions -->
          <div
            class="absolute right-2.5 z-10 flex items-center gap-1.5"
            :class="galleryItems.length > 1 ? 'top-5' : 'top-2.5'"
          >
            <button
              v-if="galleryItems.length > 0"
              type="button"
              @click.stop="lightboxOpen = true"
              class="inline-flex h-9 items-center gap-1.5 rounded-full bg-black/35 px-2.5 text-xs font-bold text-white backdrop-blur-sm transition hover:bg-black/55"
              :aria-label="`${activePhotoIdx + 1} / ${galleryItems.length}`"
            >
              <span v-if="galleryItems.length > 1" class="tabular-nums">{{ activePhotoIdx + 1 }}/{{ galleryItems.length }}</span>
              <Maximize2 class="h-3.5 w-3.5" />
            </button>
            <MoreActions class="rounded-full bg-black/35 text-white backdrop-blur-sm">
              <router-link :to="profileLink"><UserRound class="h-4 w-4" />{{ ui.t.seeProfile }}</router-link>
              <button :disabled="busy" @click="toggleFavorite">
                <Star class="h-4 w-4" :class="{ 'fill-current': currentCard.isFavorited }" />
                {{ currentCard.isFavorited ? ui.t.favorited : ui.t.favorite }}
              </button>
            </MoreActions>
          </div>

          <!-- Left / Right Photo Switch Buttons -->
          <template v-if="galleryItems.length > 1">
            <button
              type="button"
              @click.stop="prevPhoto"
              aria-label="Previous photo"
              class="absolute left-2.5 top-1/2 z-10 grid h-9 w-9 -translate-y-1/2 place-items-center rounded-full bg-black/30 text-white backdrop-blur-sm transition hover:bg-black/50 active:scale-95"
            >
              <ChevronLeft class="h-5 w-5" />
            </button>
            <button
              type="button"
              @click.stop="nextPhoto"
              aria-label="Next photo"
              class="absolute right-2.5 top-1/2 z-10 grid h-9 w-9 -translate-y-1/2 place-items-center rounded-full bg-black/30 text-white backdrop-blur-sm transition hover:bg-black/50 active:scale-95"
            >
              <ChevronRight class="h-5 w-5" />
            </button>
          </template>

          <div v-if="drag.intent" :style="{ opacity: drag.progress }"
            class="pointer-events-none absolute left-1/2 top-1/3 -translate-x-1/2 rounded-lg border-2 border-white px-5 py-2 text-xl font-bold text-white"
            :class="drag.intent === 'like' ? '-rotate-12 bg-jade' : 'rotate-12 bg-ink'">
            {{ drag.intent === 'like' ? ui.t.sendHeart : ui.t.skipCardBtn }}
          </div>

          <router-link :to="profileLink" :aria-label="ui.t.seeProfile + ' ' + currentCard.nickname"
            class="absolute inset-x-4 bottom-4 flex min-h-11 items-end justify-between gap-2 text-white lg:inset-x-6 lg:bottom-5 lg:items-center">
            <div class="min-w-0">
              <div class="mb-1 flex items-center gap-2 lg:hidden">
                <span class="letter-name truncate text-[2rem]">{{ currentCard.nickname }}</span>
                <span class="text-xl">{{ currentCard.age }}</span>
                <BadgeCheck v-if="currentCard.isFaceVerified" class="letter-verified h-5 w-5" :aria-label="ui.t.verifiedBlue" />
              </div>
              <div class="flex items-center gap-1.5 text-sm font-bold lg:text-base">
                <MapPin v-if="city" class="h-4 w-4 shrink-0" />
                <span class="truncate lg:hidden">{{ [city, currentCard.occupation].filter(Boolean).join(' · ') }}</span>
                <span class="hidden lg:inline">{{ [city, currentCard.district].filter(Boolean).join('　/　') }}</span>
              </div>
            </div>
            <span class="grid h-11 w-11 shrink-0 place-items-center rounded-full bg-cream text-jade lg:bg-transparent lg:text-white">
              <ArrowUpRight class="h-5 w-5 lg:h-6 lg:w-6" />
            </span>
          </router-link>
        </div>

        <!-- All Member Photos Displayed Together -->
        <div
          v-if="galleryItems.length > 1"
          class="grid gap-1.5 sm:gap-2"
          :class="galleryItems.length <= 4 ? 'grid-cols-4' : 'grid-cols-5'"
        >
          <button
            v-for="(item, idx) in galleryItems"
            :key="item.id || item.url || idx"
            type="button"
            @click="activePhotoIdx = idx"
            :aria-label="`${idx + 1} / ${galleryItems.length}`"
            :aria-current="idx === activePhotoIdx ? 'true' : undefined"
            class="relative aspect-square overflow-hidden rounded-lg border-2 bg-linen transition focus:outline-none"
            :class="idx === activePhotoIdx
              ? 'border-jade ring-2 ring-jade/25 opacity-100'
              : 'border-transparent opacity-75 hover:opacity-100 hover:border-line'"
          >
            <MemberPhoto
              :src="item.url"
              :media-type="item.mediaType"
              :poster="item.posterUrl"
              :name="currentCard.nickname"
              :thumbnail="true"
              :autoplay="false"
              class="h-full w-full object-cover text-xs"
            />
          </button>
        </div>
      </div>

      <!-- Right / Bottom Copy & Actions Column -->
      <div class="play-copy">
        <div class="hidden items-center gap-6 lg:flex">
          <span class="letter-label">PLAY　/　{{ String(currentIndex + 1).padStart(2, '0') }}</span>
          <span class="h-px flex-1 bg-line"></span>
          <router-link :to="profileLink" class="inline-flex min-h-11 items-center gap-2 text-sm font-bold text-jade hover:underline">
            <ArrowUpRight class="h-4 w-4" /> {{ ui.t.seeProfile }}
          </router-link>
        </div>
        <div class="hidden lg:block">
          <h1 class="flex items-center gap-3">
            <span class="letter-name min-w-0 text-[clamp(3rem,5.3vw,4.5rem)]">{{ currentCard.nickname }}</span>
            <span class="font-hoian-serif text-4xl">{{ currentCard.age }}</span>
            <BadgeCheck v-if="currentCard.isFaceVerified" class="letter-verified h-8 w-8" :aria-label="ui.t.verifiedBlue" />
          </h1>
          <div class="mt-3 flex flex-wrap gap-x-8 gap-y-2 text-[15px] text-muted">
            <span v-if="currentCard.occupation" class="flex items-center gap-2"><Briefcase class="h-5 w-5" /> {{ currentCard.occupation }}</span>
            <span v-if="currentCard.languages?.length" class="flex items-center gap-2">
              <Languages class="h-5 w-5" /> {{ languageLabels(currentCard.languages, ui.lang) }}
            </span>
          </div>
        </div>
        <p class="line-clamp-3 whitespace-pre-line text-[15px] leading-relaxed [overflow-wrap:anywhere] lg:line-clamp-4 lg:text-[21px] lg:leading-[1.75]">{{ currentCard.bio || ui.t.noBioFallback }}</p>
        <VoiceCard :member="currentCard" />
        <div>
          <p class="mb-4 hidden text-sm text-muted lg:block">{{ ui.t.helloHint }}</p>
          <SendStatus :status="status" :cooldown="cooldown" />
          <form @submit.prevent="sendInstantMessage" class="flex items-center gap-2 rounded-lg border border-line bg-cream p-1.5 focus-within:border-jade lg:p-2.5">
            <input v-model="directText" type="text" :readonly="busy" :aria-label="ui.t.sendMessage"
              :placeholder="ui.t.writeMessage" class="h-11 min-w-0 flex-1 bg-transparent px-2 placeholder:text-muted focus:outline-none" />
            <button type="submit" :disabled="busy || !directText.trim()" class="letter-primary shrink-0 lg:min-h-12 lg:px-7 lg:text-base">
              <Send class="h-[18px] w-[18px]" /> {{ ui.t.directSendBtn }}
            </button>
          </form>
        </div>
        <div class="grid grid-cols-2 gap-3">
          <button @click="rateCard('hide-play')" :disabled="busy" class="letter-secondary min-h-12 text-muted lg:min-h-14 lg:text-base">
            <X class="h-5 w-5" /> {{ ui.t.skipCardBtn }}
          </button>
          <button @click="rateCard('interest')" :disabled="busy"
            class="letter-action min-h-12 bg-mint text-jade hover:bg-[#d2e5d1] lg:min-h-14 lg:text-base">
            <Heart class="h-5 w-5" :class="{ 'fill-current': currentCard.isInterested }" />
            {{ currentCard.isInterested ? ui.t.hearted : ui.t.sendHeart }}
          </button>
        </div>
      </div>
    </article>

    <!-- Fullscreen Photo / Video Lightbox -->
    <Teleport to="body">
      <div
        v-if="lightboxOpen && currentCard"
        role="dialog"
        aria-modal="true"
        class="fixed inset-0 z-[90] flex flex-col items-center justify-between bg-black/92 p-4 text-white backdrop-blur-sm"
        @click.self="lightboxOpen = false"
      >
        <div class="flex w-full max-w-4xl items-center justify-between gap-3">
          <div class="text-sm font-bold">
            {{ currentCard.nickname }}
            <span v-if="galleryItems.length > 1" class="ml-2 font-normal text-white/70 tabular-nums">
              {{ activePhotoIdx + 1 }} / {{ galleryItems.length }}
            </span>
          </div>
          <button
            type="button"
            @click="lightboxOpen = false"
            aria-label="Close"
            class="grid h-10 w-10 place-items-center rounded-full bg-white/15 hover:bg-white/25 transition"
          >
            <X class="h-5 w-5" />
          </button>
        </div>

        <div class="relative flex w-full max-w-4xl flex-1 items-center justify-center py-4 min-h-0" @click.self="lightboxOpen = false">
          <button
            v-if="galleryItems.length > 1"
            type="button"
            @click.stop="prevPhoto"
            aria-label="Previous photo"
            class="absolute left-0 sm:left-2 z-10 grid h-11 w-11 place-items-center rounded-full bg-white/15 hover:bg-white/25 transition"
          >
            <ChevronLeft class="h-6 w-6" />
          </button>

          <MemberPhoto
            :key="'lb-' + (activePhoto.url || activePhotoIdx)"
            :src="activePhoto.url"
            :media-type="activePhoto.mediaType"
            :poster="activePhoto.posterUrl"
            :name="currentCard.nickname"
            fit="contain"
            :controls="activePhoto.mediaType === 'VIDEO'"
            :muted="false"
            eager
            class="max-h-[72dvh] max-w-full rounded-xl object-contain"
          />

          <button
            v-if="galleryItems.length > 1"
            type="button"
            @click.stop="nextPhoto"
            aria-label="Next photo"
            class="absolute right-0 sm:right-2 z-10 grid h-11 w-11 place-items-center rounded-full bg-white/15 hover:bg-white/25 transition"
          >
            <ChevronRight class="h-6 w-6" />
          </button>
        </div>

        <div
          v-if="galleryItems.length > 1"
          class="flex max-w-full flex-wrap items-center justify-center gap-2 pb-[env(safe-area-inset-bottom)]"
        >
          <button
            v-for="(item, idx) in galleryItems"
            :key="'lb-thumb-' + (item.id || idx)"
            type="button"
            @click.stop="activePhotoIdx = idx"
            class="h-14 w-14 overflow-hidden rounded-lg border-2 transition"
            :class="idx === activePhotoIdx ? 'border-white scale-105' : 'border-transparent opacity-55 hover:opacity-90'"
          >
            <MemberPhoto
              :src="item.url"
              :media-type="item.mediaType"
              :poster="item.posterUrl"
              :name="currentCard.nickname"
              :thumbnail="true"
              :autoplay="false"
              class="h-full w-full object-cover text-xs"
            />
          </button>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<style scoped>
.play-stage {
  overflow-x: clip;
  padding: 8px 14px calc(20px + var(--nav-bottom));
}
.play-layout {
  max-width: 520px;
  margin: auto;
  display: grid;
  gap: 14px;
  grid-template-columns: minmax(0, 1fr);
}
.portrait-col {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;
}
.portrait {
  height: clamp(270px, min(106vw, 100svh - var(--nav-top) - var(--nav-bottom) - 310px), 520px);
}
.play-copy {
  display: flex;
  flex-direction: column;
  min-width: 0;
  gap: 14px;
  overflow-wrap: anywhere;
}
@media (min-width: 1024px) {
  .play-stage { padding: 0; }
  .play-layout {
    box-sizing: border-box;
    max-width: 1280px;
    min-height: min(850px, calc(100dvh - var(--nav-top)));
    padding: clamp(24px, 4.8vh, 48px) 5.4%;
    grid-template-columns: minmax(0, 50fr) minmax(0, 54fr);
    gap: 7%;
  }
  .portrait { flex: 1 1 auto; height: auto; min-height: 480px; }
  .portrait > :first-child { position: absolute; inset: 0; }
  .play-copy { justify-content: space-between; padding-block: 10px; gap: 20px; }
}
@media (min-width: 1280px) {
  .play-layout { padding-inline: 70px; }
}
@media (max-width: 1023px) and (max-height: 760px) {
  .play-layout, .play-copy { gap: 10px; }
  .play-copy > p { -webkit-line-clamp: 2; }
  .portrait { height: max(220px, 100svh - var(--nav-top) - var(--nav-bottom) - 285px); }
}
</style>
