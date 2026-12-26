<script setup>
import { useLetter } from '@/composables/useLetter';
import SendStatus from '@/components/SendStatus.vue';
import { ref, computed, nextTick, watch, onMounted, onUnmounted } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { useUiStore } from '@/stores/uiStore';
import { useAuthStore } from '@/stores/authStore';
import MemberPhoto from '@/components/MemberPhoto.vue';
import { formatRelativeActivity } from '@/api/browseCursor';
import { distanceLabel } from '@/api/nearby';
import { detectHorizontalSwipe } from '@/api/touchGesture';
import http from '@/api/http';
import MoreActions from '@/components/MoreActions.vue';
import VoiceCard from '@/components/VoiceCard.vue';
import { cityLabel, languageLabels } from '@/i18n/member';
import {
  ArrowLeft, BadgeCheck, Heart, Star, MessageCircle, Image as ImageIcon, Smile,
  Sparkles, ChevronLeft, ChevronRight, MapPin, Navigation, Calendar, Briefcase, Languages,
  Share2, Check, Maximize2, X, UserRound, Ban, Flag, Lock
} from 'lucide-vue-next';

const route = useRoute();
const router = useRouter();
const ui = useUiStore();
const auth = useAuthStore();

const member = ref(null);
const loading = ref(true);
const loadError = ref('');
const activeMediaIdx = ref(0);
const noteDraft = ref('');
const messageDraft = ref('');
const savingNote = ref(false);
const reacting = ref(false);
const copied = ref(false);
const emojiOpen = ref(false);
const icebreakerOpen = ref(false);
const lightboxOpen = ref(false);
const stripMembers = ref([]);
const chatImageInput = ref(null);
const nowTick = ref(Date.now());
let activityTimer = null;

const fromPlay = computed(() => route.params.id && window.history.state?.back === '/play');
const composerOpen = ref(false);
const composer = ref(null);
const { status, cooldown, sendLetter, sending, previewUrl, selectPhoto, removePhoto, refreshStatus } =
  useLetter(() => loading.value ? null : member.value?.id);
const notes = ref(null);
const noteEditor = ref(null);

async function openComposer() {
  composerOpen.value = true;
  refreshStatus();
  await nextTick();
  composer.value?.focus({ preventScroll: true });
  composer.value?.form.scrollIntoView({ block: 'nearest' });
}

function openNote() {
  composerOpen.value = false;
  notes.value.open = true;
  noteEditor.value.focus();
  notes.value.scrollIntoView({ block: 'center' });
}

let touchStartX = 0;
let touchStartY = 0;

const quickEmojis = ['😊', '👋', '❤️', '😍', '☕', '🌹', '✨', '🥂', '😄', '🇻🇳'];

const galleryItems = computed(() => {
  if (!member.value) return [];
  const items = (member.value.photos || [])
    .filter((p) => p?.url)
    .map((p) => ({
      id: p.id,
      url: p.url,
      mediaType: p.mediaType || inferMediaType(p.url),
      posterUrl: p.posterUrl || null,
      isPrimary: Boolean(p.isPrimary)
    }));
  if (items.length) return items;
  return member.value.avatarUrl
    ? [{
        id: 'avatar',
        url: member.value.avatarUrl,
        mediaType: member.value.primaryMediaType || inferMediaType(member.value.avatarUrl),
        posterUrl: null,
        isPrimary: true
      }]
    : [];
});

const sidePhotos = computed(() => galleryItems.value
  .map((photo, index) => ({ ...photo, index }))
  .filter(photo => photo.index !== activeMediaIdx.value)
  .slice(0, 2));

const albumCount = computed(() => {
  const label = galleryItems.value.some(p => p.mediaType === 'VIDEO') ? ui.t.albumCount : ui.t.photoCount;
  return label.replace('{n}', galleryItems.value.length);
});

const currentMedia = computed(() => galleryItems.value[activeMediaIdx.value] || galleryItems.value[0] || {
  url: member.value?.avatarUrl || '',
  mediaType: member.value?.primaryMediaType || 'IMAGE',
  posterUrl: null
});

const seekingSummary = computed(() => {
  if (!member.value) return '';
  const g = member.value.seeking === 'MALE' ? ui.t.genderMale : member.value.seeking === 'ALL' ? ui.t.genderAll : ui.t.genderFemale;
  const c = !member.value.seekingCity || member.value.seekingCity === 'ALL' ? ui.t.allCities : cityLabel(member.value.seekingCity, ui.t);
  return `${g} · ${c}`;
});

const joinedDateLabel = computed(() => {
  if (!member.value?.createdAt) return '';
  const d = new Date(member.value.createdAt);
  return Number.isNaN(d.getTime()) ? '' : d.toISOString().slice(0, 10);
});

const icebreakers = computed(() => {
  const name = member.value?.nickname || '';
  const city = member.value?.city || 'Vietnam';
  if (ui.lang === 'en') {
    return [
      `Hi ${name}! Your profile caught my eye — how is your week going in ${city}?`,
      `Xin chào ${name}! Any favorite coffee spot in ${city} you recommend?`,
      `Hey ${name}, would love to chat and get to know you!`
    ];
  }
  if (ui.lang === 'vi') {
    return [
      `Chào ${name}! Hồ sơ của bạn rất ấn tượng, tuần này bạn có kế hoạch gì ở ${city} không?`,
      `Xin chào ${name}! Bạn thích quán cà phê nào nhất ở ${city}?`
    ];
  }
  if (ui.lang === 'ko') {
    return [
      `안녕하세요 ${name}님! 프로필 보고 연락드려요. ${city}에서 추천할 만한 카페가 있나요?`,
      `반가워요 ${name}님! 편하게 대화 나눠보고 싶어요.`
    ];
  }
  return [
    `嗨 ${name}！看到你的资料很有好感，你在 ${city} 最喜欢哪家咖啡馆？`,
    `Xin chào ${name}！周末有空一起喝杯咖啡聊聊吗？`,
    `你好 ${name}，很高兴认识你，方便直接打个招呼吗？`
  ];
});

function inferMediaType(url) {
  if (!url) return 'IMAGE';
  const clean = url.split('?')[0].toLowerCase();
  return clean.endsWith('.mp4') || clean.endsWith('.webm') || clean.endsWith('.mov') || clean.endsWith('.m4v')
    ? 'VIDEO'
    : 'IMAGE';
}

function prevMedia() {
  if (galleryItems.value.length <= 1) return;
  activeMediaIdx.value = (activeMediaIdx.value - 1 + galleryItems.value.length) % galleryItems.value.length;
}

function nextMedia() {
  if (galleryItems.value.length <= 1) return;
  activeMediaIdx.value = (activeMediaIdx.value + 1) % galleryItems.value.length;
}

function onGalleryTouchStart(e) {
  const t = e.touches?.[0];
  if (!t) return;
  touchStartX = t.clientX;
  touchStartY = t.clientY;
}

function onGalleryTouchEnd(e) {
  const t = e.changedTouches?.[0];
  if (!t || galleryItems.value.length <= 1) return;
  const dir = detectHorizontalSwipe(touchStartX, touchStartY, t.clientX, t.clientY);
  if (dir === 'left') nextMedia();
  else if (dir === 'right') prevMedia();
}

function onKeydown(e) {
  if (e.key === 'Escape' && lightboxOpen.value) {
    lightboxOpen.value = false;
  } else if (lightboxOpen.value && e.key === 'ArrowLeft') {
    prevMedia();
  } else if (lightboxOpen.value && e.key === 'ArrowRight') {
    nextMedia();
  }
}

async function ensureStripMembers() {
  if (ui.browseStripMembers.length && ui.browseStripMembers.some((m) => 'avatarUrl' in m)) {
    stripMembers.value = ui.browseStripMembers;
    return;
  }
  try {
    const res = await http.get('/members/browse', { params: { tab: 'online', size: 15 } });
    const list = res.content || [];
    ui.setBrowseStrip(list);
    stripMembers.value = ui.browseStripMembers;
  } catch {
    stripMembers.value = [];
  }
}

async function loadMember(id) {
  if (!id) return;
  loading.value = true;
  composerOpen.value = false;
  lightboxOpen.value = false;
  loadError.value = '';
  activeMediaIdx.value = 0;
  emojiOpen.value = false;
  icebreakerOpen.value = false;
  try {
    const data = await http.get(`/members/${id}`);
    if (id !== route.params.id) return;
    member.value = data;
    noteDraft.value = data.privateNote || '';
    messageDraft.value = '';
  } catch (err) {
    if (id !== route.params.id) return;
    loadError.value = err.message || ui.t.noProfile;
    member.value = null;
  } finally {
    if (id === route.params.id) loading.value = false;
  }
}

function goBack() {
  if (window.history.state?.back) router.back();
  else router.push('/browse');
}

async function copyProfileLink() {
  const url = `${window.location.origin}/member/${route.params.id}`;
  try {
    await navigator.clipboard.writeText(url);
    copied.value = true;
    ui.notify('主页链接已复制，可直接分享！', 'success');
    setTimeout(() => { copied.value = false; }, 2000);
  } catch {
    ui.notify(url, 'info');
  }
}

async function saveNote() {
  const target = member.value;
  if (!target || savingNote.value) return;
  savingNote.value = true;
  try {
    const res = await http.put(`/interactions/${target.id}/note`, { noteText: noteDraft.value });
    target.privateNote = res.noteText;
    ui.notify('私人备注已更新', 'success');
  } catch (err) {
    ui.notify(err.message || '保存备注失败', 'error');
  } finally {
    savingNote.value = false;
  }
}

async function reactToMember(action) {
  const target = member.value;
  if (!target || reacting.value) return;
  reacting.value = true;
  try {
    const result = await http.post(`/interactions/${target.id}/${action}`);
    if (action === 'favorite') {
      target.isFavorited = result.favorited;
      ui.syncMemberReaction(target.id, { isFavorited: result.favorited });
      ui.notify(result.favorited ? '已加入收藏' : '已取消收藏', 'info');
    } else {
      target.isInterested = true;
      ui.syncMemberReaction(target.id, { isInterested: true });
      ui.notify(`已向 ${target.nickname} 发送心动提醒`, 'success');
    }
  } catch (err) {
    ui.notify(err.message || '操作失败', 'error');
  } finally {
    reacting.value = false;
  }
}

function appendEmoji(emoji) {
  messageDraft.value = (messageDraft.value || '') + emoji;
}

function pickIcebreaker(line) {
  messageDraft.value = line;
  icebreakerOpen.value = false;
}

async function sendDirectMessage() {
  const targetId = member.value?.id;
  const result = await sendLetter(messageDraft.value);
  if (!result || String(targetId) !== route.params.id) return;
  messageDraft.value = '';
  router.push(`/chat/${targetId}`);
}

async function reportOrBlock(category, detailText) {
  if (!member.value) return;
  if (!window.confirm(category === 'BLOCK' ? `确认拉黑 ${member.value.nickname}？` : `确认举报并拉黑 ${member.value.nickname}？`)) {
    return;
  }
  try {
    await http.post('/interactions/report', {
      reportedUserId: member.value.id,
      category: category === 'BLOCK' ? 'SPAM' : 'SCAM_COC',
      details: detailText
    });
    ui.notify('已拉黑并提交记录，后续可在「清单 → 已拉黑」管理', 'success');
    router.replace('/browse');
  } catch (err) {
    ui.notify(err.message || '操作失败', 'error');
  }
}

onMounted(() => {
  ensureStripMembers();
  window.addEventListener('keydown', onKeydown);
  activityTimer = setInterval(() => { nowTick.value = Date.now(); }, 5000);
});
onUnmounted(() => {
  window.removeEventListener('keydown', onKeydown);
  clearInterval(activityTimer);
});

watch(() => route.params.id, (id) => {
  loadMember(id);
  window.scrollTo(0, 0);
}, { immediate: true });
</script>

<template>
  <div class="profile-stage">
    <header class="profile-bar">
      <button type="button" @click="goBack" :aria-label="ui.t.backBtn" class="letter-action px-2">
        <ArrowLeft class="h-5 w-5" /><span class="hidden lg:inline">{{ fromPlay ? ui.t.backPlay : ui.t.backBtn }}</span>
      </button>
      <h1 class="pointer-events-none absolute inset-x-14 text-center font-bold lg:hidden">{{ ui.t.memberProfile }}</h1>
      <div v-if="member && !loading" class="flex items-center gap-1">
        <button type="button" @click="copyProfileLink" :title="ui.t.shareBtn" class="letter-action hidden lg:inline-flex">
          <component :is="copied ? Check : Share2" class="h-5 w-5" />
        </button>
        <MoreActions>
          <button @click="copyProfileLink" class="lg:!hidden"><Share2 class="h-4 w-4" />{{ ui.t.shareBtn }}</button>
          <router-link :to="'/chat/' + member.id"><MessageCircle class="h-4 w-4" />{{ ui.t.openChatBtn }}</router-link>
          <button @click="openNote"><Lock class="h-4 w-4" />{{ ui.t.savedNote }}</button>
          <button @click="reportOrBlock('BLOCK', '用户在成员主页主动拉黑该账号')">
            <Ban class="h-4 w-4" />{{ ui.t.blockUserBtn }}
          </button>
          <button class="text-rose-700" @click="reportOrBlock('REPORT', '用户在成员主页举报虚假资料或定金酒托诱导')">
            <Flag class="h-4 w-4" />{{ ui.t.reportProfileBtn }}
          </button>
        </MoreActions>
      </div>
    </header>

    <div v-if="loading" class="py-24 text-center text-muted" role="status">{{ ui.t.memberProfile }}…</div>
    <div v-else-if="loadError || !member" class="space-y-4 py-20 text-center">
      <p>{{ loadError || ui.t.noProfile }}</p>
      <router-link to="/browse" class="letter-primary">{{ ui.t.backBrowseBtn }}</router-link>
    </div>
    <template v-else>
      <div class="profile-layout">
        <figure class="min-w-0">
          <div class="album-grid" :class="{ single: !sidePhotos.length }">
            <div class="group relative min-h-0 touch-pan-y select-none overflow-hidden rounded-lg bg-mint"
              @touchstart.passive="onGalleryTouchStart" @touchend.passive="onGalleryTouchEnd">
              <MemberPhoto :key="currentMedia.url + ':' + lightboxOpen" :src="currentMedia.url" :media-type="currentMedia.mediaType"
                :poster="currentMedia.posterUrl" :name="member.nickname" :controls="currentMedia.mediaType === 'VIDEO'"
                :autoplay="!lightboxOpen" eager class="h-full w-full object-cover text-5xl" />
              <button v-if="currentMedia.url" type="button" @click="lightboxOpen = true"
                :class="currentMedia.mediaType === 'VIDEO' ? 'right-2 top-2 h-11 w-11' : 'inset-0 cursor-zoom-in'"
                :aria-label="ui.t.fullScreen" class="absolute">
                <span class="absolute right-2 top-2 grid h-9 w-9 place-items-center rounded-full bg-black/45 text-white transition-opacity"
                  :class="{ 'opacity-0 group-hover:opacity-100 group-focus-within:opacity-100': currentMedia.mediaType !== 'VIDEO' }">
                  <Maximize2 class="h-4 w-4" />
                </span>
              </button>
              <template v-if="galleryItems.length > 1">
                <button class="gallery-arrow left-2" type="button" @click="prevMedia" :aria-label="ui.t.prevItem"><ChevronLeft /></button>
                <button class="gallery-arrow right-2" type="button" @click="nextMedia" :aria-label="ui.t.nextItem"><ChevronRight /></button>
              </template>
            </div>
            <div v-if="sidePhotos.length" class="grid min-h-0 auto-rows-fr gap-[inherit]">
              <button v-for="(photo, i) in sidePhotos" :key="photo.index" type="button" @click="activeMediaIdx = photo.index"
                @dblclick="lightboxOpen = true" :aria-label="ui.t.album + ' ' + (photo.index + 1)"
                class="relative min-h-0 overflow-hidden rounded-lg bg-mint transition-opacity hover:opacity-90">
                <MemberPhoto :src="photo.url" :media-type="photo.mediaType" :poster="photo.posterUrl"
                  :name="member.nickname" show-badge muted :autoplay="false" class="h-full w-full object-cover" />
                <span v-if="i === 1 && galleryItems.length > 3"
                  class="absolute bottom-2 right-2 rounded-full bg-black/65 px-2 py-1 text-xs font-bold text-white">+{{ galleryItems.length - 3 }}</span>
              </button>
            </div>
          </div>
          <div v-if="galleryItems.length > 3" class="mt-2 flex gap-2 overflow-x-auto p-1">
            <button v-for="(image, index) in galleryItems" :key="image.id ?? index" type="button"
              :aria-pressed="index === activeMediaIdx" :aria-label="ui.t.album + ' ' + (index + 1)"
              @click="activeMediaIdx = index"
              class="h-14 w-14 shrink-0 overflow-hidden rounded-lg" :class="{ 'ring-2 ring-jade ring-offset-2': index === activeMediaIdx }">
              <MemberPhoto :src="image.url" :media-type="image.mediaType" :poster="image.posterUrl"
                :name="member.nickname" show-badge :autoplay="false" class="h-full w-full object-cover" />
            </button>
          </div>
          <figcaption class="mt-4 hidden items-center justify-between gap-3 lg:flex">
            <span class="letter-name truncate text-2xl">{{ member.nickname }}</span>
            <button v-if="galleryItems.length" type="button" class="shrink-0 text-sm text-muted hover:text-jade" @click="lightboxOpen = true">
              {{ ui.t.album }}　/　{{ albumCount }}
            </button>
          </figcaption>
        </figure>

        <section class="profile-info">
          <div class="letter-label hidden lg:block">About me</div>
          <div class="space-y-1">
            <h2 class="flex min-w-0 items-center gap-2 lg:gap-4">
              <span class="letter-name min-w-0 text-[2rem] lg:text-[clamp(2.8rem,4.4vw,3.75rem)]">{{ member.nickname }}</span>
              <span class="font-hoian-serif text-2xl lg:hidden">{{ member.age }}</span>
              <BadgeCheck v-if="member.isFaceVerified" :aria-label="ui.t.verifiedBarOk" class="letter-verified h-5 w-5 lg:h-7 lg:w-7" />
            </h2>
            <p class="flex items-center gap-1.5 text-xs sm:text-sm font-semibold"
              :class="member.online ? 'text-emerald-700' : 'text-muted'">
              <span class="h-2 w-2 rounded-sm shrink-0" :class="member.online ? 'bg-emerald-500' : 'bg-stone-300'"></span>
              <span>{{ (member.online || member.lastOnlineAt) ? formatRelativeActivity(member.lastOnlineAt, member.online, ui.t, nowTick) : ui.t.recentActive }}</span>
            </p>
          </div>
          <p class="whitespace-pre-line text-[15px] leading-relaxed [overflow-wrap:anywhere] lg:text-xl lg:leading-[1.7]">{{ member.bio || ui.t.noBioFallback }}</p>
          <dl class="profile-data divide-y divide-line">
            <div v-if="member.city || member.district">
              <dt><MapPin />{{ ui.t.locationLabel }}</dt>
              <dd>{{ [cityLabel(member.city, ui.t), member.district].filter(Boolean).join(' · ') }}</dd>
            </div>
            <div v-if="auth.user?.nearbyUntil && member.distanceKm">
              <dt><Navigation />{{ ui.t.distance }}</dt>
              <dd class="font-bold text-jade">{{ distanceLabel(member.distanceKm) }}</dd>
            </div>
            <div v-if="member.occupation">
              <dt><Briefcase />{{ ui.t.jobLabel }}</dt><dd>{{ member.occupation }}</dd>
            </div>
            <div v-if="member.languages?.length">
              <dt><Languages />{{ ui.t.languageLabel }}</dt><dd>{{ languageLabels(member.languages, ui.lang) }}</dd>
            </div>
            <div class="hidden lg:flex">
              <dt><UserRound />{{ ui.t.ageLabel }}</dt><dd>{{ member.age }} {{ ui.t.ageUnit }}</dd>
            </div>
          </dl>
          <VoiceCard :key="member.id" :member="member" />
          <div class="profile-actions">
            <button type="button" @click="reactToMember('interest')" :disabled="reacting"
              :aria-pressed="member.isInterested" :aria-label="member.isInterested ? ui.t.hearted : ui.t.sendHeart"
              :title="member.isInterested ? ui.t.hearted : ui.t.sendHeart"
              class="reaction" :class="{ 'text-rose-600': member.isInterested }">
              <Heart class="h-6 w-6" :class="{ 'fill-current': member.isInterested }" />
              <span class="lg:hidden">{{ member.isInterested ? ui.t.hearted : ui.t.sendHeart }}</span>
            </button>
            <button type="button" @click="reactToMember('favorite')" :disabled="reacting"
              :aria-pressed="member.isFavorited" :aria-label="member.isFavorited ? ui.t.favorited : ui.t.favorite"
              :title="member.isFavorited ? ui.t.favorited : ui.t.favorite"
              class="reaction" :class="{ 'text-amber-700': member.isFavorited }">
              <Star class="h-6 w-6" :class="{ 'fill-current': member.isFavorited }" />
              <span class="lg:hidden">{{ member.isFavorited ? ui.t.favorited : ui.t.favorite }}</span>
            </button>
            <button @click="openComposer" :aria-expanded="composerOpen" class="letter-primary min-h-14 min-w-0 flex-1 text-base">
              <MessageCircle class="hidden h-5 w-5 shrink-0 lg:block" />
              <span class="hidden truncate lg:block">{{ ui.t.messageTo.replace('{name}', member.nickname) }}</span>
              <span class="lg:hidden">{{ ui.t.sendMessage }}</span>
            </button>
          </div>
        </section>
      </div>

      <form v-if="composerOpen" @submit.prevent="sendDirectMessage" @keydown.esc="composerOpen = false"
        class="profile-composer">
        <div class="flex items-center justify-between gap-2">
          <h3 class="truncate font-bold">{{ ui.t.messageTo.replace('{name}', member.nickname) }}</h3>
          <button type="button" :aria-label="ui.t.close" class="letter-action" @click="composerOpen = false"><X class="h-5 w-5" /></button>
        </div>
        <div class="flex items-start gap-3">
          <router-link to="/profile" :title="ui.t.navProfile" class="hidden h-12 w-12 shrink-0 overflow-hidden rounded-full sm:block">
            <MemberPhoto :src="auth.user?.avatarUrl" :media-type="auth.user?.primaryMediaType" :name="auth.user?.nickname" class="h-full w-full" />
          </router-link>
          <textarea ref="composer" v-model="messageDraft" :placeholder="ui.t.writeMessage" :aria-label="ui.t.sendMessage"
            :readonly="sending" rows="2" class="min-w-0 flex-1 resize-y rounded-lg border border-line bg-paper p-3"></textarea>
        </div>
        <SendStatus :status="status" :cooldown="cooldown" />
        <div v-if="previewUrl" class="flex items-center gap-2 text-xs text-jade">
          <img :src="previewUrl" alt="" class="h-10 w-10 rounded-lg object-cover" />
          {{ ui.t.expires }}
          <button type="button" @click="removePhoto" :disabled="sending" class="letter-action" :aria-label="ui.t.removeMedia"><X class="h-4 w-4" /></button>
        </div>
        <div v-if="emojiOpen" class="mt-2 flex flex-wrap">
          <button v-for="emoji in quickEmojis" :key="emoji" type="button" @click="appendEmoji(emoji)" class="letter-action text-xl">
            {{ emoji }}
          </button>
        </div>
        <div v-if="icebreakerOpen" class="mt-2 space-y-1">
          <button v-for="line in icebreakers" :key="line" type="button" @click="pickIcebreaker(line)"
            class="block w-full rounded-lg bg-paper p-3 text-left text-sm hover:bg-mint">{{ line }}</button>
        </div>
        <div class="mt-2 flex items-center gap-1">
          <input ref="chatImageInput" type="file" accept="image/jpeg,image/png,image/webp" class="hidden" @change="selectPhoto" />
          <button type="button" @click="chatImageInput?.click()" :disabled="sending" :title="ui.t.addPhoto" class="letter-action">
            <ImageIcon class="h-5 w-5" />
          </button>
          <button type="button" @click="emojiOpen = !emojiOpen; icebreakerOpen = false" :title="ui.t.emojis"
            class="letter-action" :class="{ 'bg-mint': emojiOpen }"><Smile class="h-5 w-5" /></button>
          <button type="button" @click="icebreakerOpen = !icebreakerOpen; emojiOpen = false" :title="ui.t.icebreaker"
            class="letter-action" :class="{ 'bg-mint': icebreakerOpen }"><Sparkles class="h-5 w-5" /></button>
          <button type="submit" :disabled="sending || (!messageDraft.trim() && !previewUrl)"
            class="letter-primary ml-auto">{{ sending ? ui.t.sendingLetterBtn : ui.t.sendBtn }}</button>
        </div>
      </form>

      <div class="profile-more">
        <details>
          <summary>{{ ui.t.extraInfo }}</summary>
          <div class="grid grid-cols-1 gap-3 py-3 text-sm sm:grid-cols-2">
            <span>{{ member.identityTag }} · @{{ member.username }}</span>
            <span>{{ member.isFaceVerified ? ui.t.verifiedBarOk : ui.t.verifiedBarNo }}</span>
            <span v-if="member.hometownCity">{{ ui.t.hometownTag }} {{ member.hometownCity }}</span>
            <span v-if="seekingSummary">{{ ui.t.seekingTag }} {{ seekingSummary }}</span>
            <span v-if="member.heightCm">{{ ui.t.heightLabel }}　{{ member.heightCm }}</span>
            <span v-if="member.weightKg">{{ ui.t.weightLabel }}　{{ member.weightKg }}</span>
            <span v-if="member.education">{{ member.education }}</span>
            <span>{{ member.hasChildren ? ui.t.childrenYes : ui.t.childrenNo }}</span>
            <span v-if="member.lastOnlineAt">{{ ui.t.recentActive }} · {{ formatRelativeActivity(member.lastOnlineAt, member.online, ui.t, nowTick) }}</span>
            <span v-if="joinedDateLabel"><Calendar class="mr-1 inline h-4 w-4" /> {{ joinedDateLabel }}</span>
          </div>
        </details>
        <details ref="notes">
          <summary>{{ ui.t.savedNote }}</summary>
          <textarea ref="noteEditor" v-model="noteDraft" rows="3" maxlength="500" :readonly="savingNote"
            :placeholder="ui.t.notePlaceholder" :aria-label="ui.t.savedNote"
            class="w-full resize-y rounded-lg border border-line bg-cream p-3 text-sm"></textarea>
          <button type="button" @click="saveNote" :disabled="savingNote" class="letter-primary my-2">
            {{ savingNote ? ui.t.savingNoteBtn : ui.t.saveNoteBtn }}
          </button>
        </details>
      </div>
      <nav v-if="stripMembers.length" class="no-scrollbar flex items-stretch gap-3 overflow-x-auto border-t border-line py-4" :aria-label="ui.t.discover">
        <router-link
          v-for="item in stripMembers"
          :key="item.id"
          :to="'/member/' + item.id"
          class="group w-[112px] sm:w-[124px] shrink-0 overflow-hidden rounded-xl border bg-cream transition"
          :class="item.id === member.id
            ? 'border-jade ring-2 ring-jade/25 bg-mint/35'
            : 'border-line/80 hover:border-jade/50 hover:shadow-sm'"
        >
          <div class="relative aspect-[4/4.6] w-full overflow-hidden bg-linen">
            <MemberPhoto
              :src="item.avatarUrl"
              :media-type="item.primaryMediaType"
              :poster="item.posterUrl"
              :name="item.nickname || item.username"
              :thumbnail="true"
              :autoplay="false"
              class="h-full w-full object-cover text-xl transition-transform duration-300 group-hover:scale-105"
            />
            <span
              v-if="item.online"
              :title="ui.t.online"
              class="absolute left-2 top-2 h-2.5 w-2.5 rounded-full bg-emerald-400 ring-2 ring-[#173d32]/75"
            ></span>
          </div>
          <div class="px-2 py-1.5">
            <div class="flex items-center gap-1 text-xs font-bold text-ink">
              <span class="truncate">{{ item.nickname || item.username }}</span>
              <span v-if="item.age" class="shrink-0 font-normal text-muted">{{ item.age }}</span>
            </div>
            <span class="block truncate text-[11px] text-muted">{{ cityLabel(item.city, ui.t) }}</span>
          </div>
        </router-link>
      </nav>
    </template>
    <!-- Fullscreen Media Lightbox (Supports Image & Video) -->
    <div
      v-if="lightboxOpen && member"
      @click.self="lightboxOpen = false"
      class="fixed inset-0 z-[60] bg-black/90 backdrop-blur-sm flex items-center justify-center p-3 sm:p-6"
    >
      <button
        type="button"
        @click="lightboxOpen = false"
        :aria-label="ui.t.close"
        class="absolute z-10 top-4 right-4 p-2.5 rounded-full bg-white/15 hover:bg-white/25 text-white"
      >
        <X class="w-5 h-5" />
      </button>

      <button
        v-if="galleryItems.length > 1"
        type="button"
        @click="prevMedia"
        :aria-label="ui.t.prevItem"
        class="absolute z-10 left-3 sm:left-6 top-1/2 -translate-y-1/2 p-2.5 rounded-full bg-white/15 hover:bg-white/25 text-white"
      >
        <ChevronLeft class="w-6 h-6" />
      </button>

      <div @touchstart.passive="onGalleryTouchStart" @touchend.passive="onGalleryTouchEnd" class="max-w-4xl max-h-[85dvh] w-full flex items-center justify-center">
        <video
          v-if="currentMedia.mediaType === 'VIDEO'"
          :src="currentMedia.url"
          :poster="currentMedia.posterUrl || undefined"
          controls
          autoplay
          playsinline
          class="max-h-[85dvh] max-w-full rounded-2xl bg-black"
        />
        <img
          v-else
          :src="currentMedia.url"
          :alt="member.nickname"
          class="max-h-[85dvh] max-w-full object-contain rounded-2xl"
        />
      </div>

      <button
        v-if="galleryItems.length > 1"
        type="button"
        @click="nextMedia"
        :aria-label="ui.t.nextItem"
        class="absolute z-10 right-3 sm:right-6 top-1/2 -translate-y-1/2 p-2.5 rounded-full bg-white/15 hover:bg-white/25 text-white"
      >
        <ChevronRight class="w-6 h-6" />
      </button>
      <span class="absolute bottom-3 text-sm text-white">{{ activeMediaIdx + 1 }} / {{ galleryItems.length }}</span>
    </div>
  </div>
</template>

<style scoped>
.profile-stage {
  @apply mx-auto max-w-7xl px-3.5;
  padding-bottom: calc(6.5rem + env(safe-area-inset-bottom));
}
.profile-bar {
  @apply sticky top-0 z-20 -mx-3 flex items-center justify-between bg-paper;
  height: var(--nav-top);
  padding-top: env(safe-area-inset-top);
}
.profile-layout { @apply grid gap-4; grid-template-columns: minmax(0, 1fr); }
.album-grid {
  display: grid;
  grid-template-columns: minmax(0, 2fr) minmax(0, 1fr);
  grid-template-rows: minmax(0, 1fr);
  gap: 8px;
  height: clamp(200px, min(76vw, 100svh - var(--nav-top) - 424px - env(safe-area-inset-bottom)), 440px);
}
.album-grid.single { grid-template-columns: minmax(0, 1fr); }
.gallery-arrow {
  @apply absolute top-1/2 grid h-11 w-11 -translate-y-1/2 place-items-center rounded-full bg-black/45 text-white opacity-0 transition-opacity group-hover:opacity-100 group-focus-within:opacity-100;
}
.profile-info { @apply flex min-w-0 flex-col justify-between gap-4; }
.profile-data > div:not(.hidden) { display: flex; }
.profile-data > div { @apply min-h-11 items-center justify-between gap-4 py-2 text-sm lg:min-h-[46px] lg:text-base; }
.profile-data dt { @apply flex shrink-0 items-center gap-2 text-muted; }
.profile-data svg { @apply h-[17px] w-[17px]; }
.profile-data dd { @apply text-right [overflow-wrap:anywhere]; }
.profile-actions {
  @apply fixed inset-x-0 bottom-0 z-20 flex items-center gap-3 border-t border-line bg-cream px-4 pt-3;
  padding-bottom: calc(12px + env(safe-area-inset-bottom));
}
.reaction {
  @apply inline-flex min-h-12 min-w-11 flex-col items-center justify-center gap-1 rounded-lg text-xs hover:bg-mint lg:h-14 lg:w-16 lg:border lg:border-line;
}
.profile-composer {
  @apply fixed inset-x-0 bottom-0 z-30 max-h-[80dvh] overflow-y-auto rounded-t-2xl border border-line bg-cream px-4 pt-2 shadow-lg;
  padding-bottom: calc(12px + env(safe-area-inset-bottom));
}
.profile-more { @apply mt-6 grid gap-x-12 lg:mt-12 lg:grid-cols-2; }
.profile-more details { @apply min-w-0 border-t border-line; }
.profile-more summary { @apply cursor-pointer py-4 text-sm font-bold text-jade; }
@media (min-width: 640px) and (max-width: 1023px) {
  .profile-stage { max-width: 640px; }
  .profile-actions, .profile-composer { padding-inline: max(16px, calc((100vw - 600px)/2)); }
}
@media (min-width: 1024px) {
  .profile-stage { padding: 16px clamp(32px, 4vw, 52px) 32px; }
  .profile-bar { position: relative; height: 64px; padding-top: 0; }
  .profile-layout {
    margin-top: 10px;
    grid-template-columns: minmax(0, 55fr) minmax(0, 45fr);
    gap: 5%;
  }
  .album-grid {
    height: clamp(456px, min(45vw, 100dvh - 264px), 624px);
    grid-template-columns: minmax(0, 2.3fr) minmax(0, 1fr);
    gap: 12px;
  }
  .profile-info { padding-block: 20px 12px; gap: 20px; }
  .profile-actions { @apply static border-0 bg-transparent p-0; }
  .profile-composer { @apply static mx-auto mt-4 max-h-none max-w-3xl scroll-mt-28 rounded-xl shadow-none; }
}
</style>
