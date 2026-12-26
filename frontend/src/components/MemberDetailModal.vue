<script setup>
import { useLetter } from '@/composables/useLetter';
import SendStatus from '@/components/SendStatus.vue';
import MemberPhoto from './MemberPhoto.vue';
import { ref, computed, watch, onMounted, onUnmounted } from 'vue';
import { useRouter } from 'vue-router';
import { useUiStore } from '@/stores/uiStore';
import { formatRelativeActivity } from '@/api/browseCursor';
import { detectHorizontalSwipe } from '@/api/touchGesture';
import http from '@/api/http';
import {
  X,
  BadgeCheck,
  Volume2,
  Heart,
  Star,
  Send,
  MapPin,
  NotebookPen,
  Flag,
  ChevronLeft,
  ChevronRight,
  Crown,
  Zap,
  Ruler,
  Scale,
  GraduationCap,
  Baby,
  Clock,
  Calendar,
  Briefcase,
  Languages,
  ExternalLink,
  Share2
} from 'lucide-vue-next';

const ui = useUiStore();
const router = useRouter();

const member = ref(null);
const loading = ref(false);
const activePhotoIdx = ref(0);
const noteDraft = ref('');
const quickMsg = ref('');
const { status, cooldown, sendLetter, sending } = useLetter(() => ui.activeMemberModalId);
const savingNote = ref(false);
const reacting = ref(false);
let touchStartX = 0;
let touchStartY = 0;

function onGalleryTouchStart(e) {
  const t = e.touches?.[0];
  if (!t) return;
  touchStartX = t.clientX;
  touchStartY = t.clientY;
}

function onGalleryTouchEnd(e) {
  const t = e.changedTouches?.[0];
  if (!t || galleryPhotos.value.length <= 1) return;
  const dir = detectHorizontalSwipe(touchStartX, touchStartY, t.clientX, t.clientY);
  if (dir === 'left') nextPhoto();
  else if (dir === 'right') prevPhoto();
}

const galleryItems = computed(() => {
  if (!member.value) return [];
  const list = (member.value.photos || [])
    .filter((p) => p?.url)
    .map((p) => ({
      url: p.url,
      mediaType: p.mediaType || 'IMAGE',
      posterUrl: p.posterUrl || null
    }));
  if (list.length) return list;
  return member.value.avatarUrl
    ? [{ url: member.value.avatarUrl, mediaType: member.value.primaryMediaType || 'IMAGE', posterUrl: null }]
    : [];
});

const galleryPhotos = computed(() => galleryItems.value.map((p) => p.url));
const currentMedia = computed(() => galleryItems.value[activePhotoIdx.value] || {
  url: member.value?.avatarUrl || '',
  mediaType: member.value?.primaryMediaType || 'IMAGE',
  posterUrl: null
});

const icebreakers = computed(() => {
  const name = member.value?.nickname || '';
  const city = member.value?.city || 'Vietnam';
  if (ui.lang === 'en') {
    return [
      `Hi ${name}! Your profile caught my eye—how is your week going in ${city}?`,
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
    `Xin chào ${name}！周末有空聊聊吗？`,
    `你好 ${name}，很高兴认识你，方便直接打个招呼吗？`
  ];
});

const joinedDateLabel = computed(() => {
  if (!member.value?.createdAt) return '';
  const d = new Date(member.value.createdAt);
  if (Number.isNaN(d.getTime())) return '';
  return d.toISOString().slice(0, 10);
});

function prevPhoto() {
  if (galleryPhotos.value.length <= 1) return;
  activePhotoIdx.value = (activePhotoIdx.value - 1 + galleryPhotos.value.length) % galleryPhotos.value.length;
}

function nextPhoto() {
  if (galleryPhotos.value.length <= 1) return;
  activePhotoIdx.value = (activePhotoIdx.value + 1) % galleryPhotos.value.length;
}

function onKeydown(e) {
  if (!ui.activeMemberModalId) return;
  const tag = (e.target?.tagName || '').toLowerCase();
  const isTyping = tag === 'input' || tag === 'textarea' || tag === 'select';
  if (e.key === 'Escape') {
    ui.closeMemberDetail();
  } else if (!isTyping && e.key === 'ArrowLeft' && ui.hasPrevMember) {
    ui.stepMemberDetail(-1);
  } else if (!isTyping && e.key === 'ArrowRight' && ui.hasNextMember) {
    ui.stepMemberDetail(1);
  }
}

onMounted(() => window.addEventListener('keydown', onKeydown));
onUnmounted(() => window.removeEventListener('keydown', onKeydown));

watch(
  () => ui.activeMemberModalId,
  async (id, previous, onCleanup) => {
    if (!id) {
      member.value = null;
      activePhotoIdx.value = 0;
      return;
    }
    const request = new AbortController();
    onCleanup(() => request.abort());
    loading.value = true;
    activePhotoIdx.value = 0;
    try {
      const data = await http.get(`/members/${id}`, { signal: request.signal });
      if (request.signal.aborted) return;
      member.value = data;
      noteDraft.value = data.privateNote || '';
      quickMsg.value = '';
    } catch (err) {
      if (request.signal.aborted) return;
      ui.notify(err.message || '加载主页失败', 'error');
      ui.closeMemberDetail();
    } finally {
      if (!request.signal.aborted) loading.value = false;
    }
  }
);

async function saveNote() {
  const target = member.value;
  if (!target || savingNote.value || noteDraft.value.trim() === target.privateNote) return;
  savingNote.value = true;
  try {
    const res = await http.put(`/interactions/${target.id}/note`, { noteText: noteDraft.value });
    target.privateNote = res.noteText;
    ui.notify('私人备注已保存', 'success');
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

async function sendDirectMessage() {
  const targetId = member.value?.id;
  if (!targetId || Number(ui.activeMemberModalId) !== targetId) return;
  const result = await sendLetter(quickMsg.value);
  if (!result || Number(ui.activeMemberModalId) !== targetId) return;
  ui.closeMemberDetail();
  router.push(`/chat/${targetId}`);
}

function openStandalonePage() {
  if (!member.value) return;
  const targetId = member.value.id;
  ui.closeMemberDetail();
  router.push(`/member/${targetId}`);
}

async function copyShareLink() {
  if (!member.value) return;
  const url = `${window.location.origin}/member/${member.value.id}`;
  try {
    await navigator.clipboard.writeText(url);
    ui.notify('主页链接已复制！', 'success');
  } catch {
    ui.notify(url, 'info');
  }
}

async function reportMember() {
  if (!member.value) return;
  try {
    await http.post('/interactions/report', {
      reportedUserId: member.value.id,
      category: 'SCAM_COC',
      details: '用户在主页弹窗发起人工举报（疑似虚假照片或定金酒托诱导）'
    });
    ui.notify('已举报并拉黑该账号，风控后台将立即核查', 'success');
    ui.closeMemberDetail();
  } catch (err) {
    ui.notify(err.message || '举报失败', 'error');
  }
}
</script>

<template>
  <div
    v-if="ui.activeMemberModalId"
    role="dialog"
    aria-modal="true"
    aria-label="会员资料"
    @click.self="ui.closeMemberDetail"
    class="fixed inset-0 z-50 bg-slate-950/75 backdrop-blur-sm flex items-end sm:items-center justify-center p-0 sm:p-5 overflow-y-auto"
  >
    <div class="bg-white rounded-t-3xl sm:rounded-3xl max-w-4xl w-full shadow-2xl border border-slate-200 max-h-[95dvh] sm:max-h-[94dvh] flex flex-col overflow-hidden relative">
      <!-- Mobile Bottom-Sheet Drag Handle -->
      <div class="sm:hidden flex justify-center pt-2 pb-0.5 bg-slate-50/80 shrink-0">
        <span class="w-10 h-1 rounded-full bg-slate-300"></span>
      </div>
      <!-- Top Bar with Prev/Next Profile Flipper (ThaiFriendly style) -->
      <div class="flex items-center justify-between gap-2 px-4 py-2.5 border-b border-slate-100 bg-slate-50/80 shrink-0">
        <div class="flex items-center gap-1.5">
          <template v-if="ui.memberModalList.length > 1">
            <button
              type="button"
              :disabled="!ui.hasPrevMember || loading"
              @click="ui.stepMemberDetail(-1)"
              class="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-slate-200 bg-white text-xs font-bold text-slate-700 hover:border-slate-300 disabled:opacity-40"
            >
              <ChevronLeft class="w-4 h-4" /> 上一位
            </button>
            <button
              type="button"
              :disabled="!ui.hasNextMember || loading"
              @click="ui.stepMemberDetail(1)"
              class="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-slate-200 bg-white text-xs font-bold text-slate-700 hover:border-slate-300 disabled:opacity-40"
            >
              下一位 <ChevronRight class="w-4 h-4" />
            </button>
            <span class="hidden sm:inline text-[11px] text-slate-400 ml-1">
              {{ ui.activeMemberIndex + 1 }} / {{ ui.memberModalList.length }}（支持 ← / → 键切换）
            </span>
          </template>
          <span v-else class="text-xs font-bold text-slate-500">会员详细档案</span>
        </div>

        <div class="flex items-center gap-1.5">
          <button
            v-if="member"
            type="button"
            @click="copyShareLink"
            title="复制主页链接"
            class="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-slate-200 bg-white text-xs font-semibold text-slate-600 hover:text-jade hover:border-jade"
          >
            <Share2 class="w-3.5 h-3.5" />
            <span class="hidden sm:inline">复制链接</span>
          </button>
          <button
            v-if="member"
            type="button"
            @click="openStandalonePage"
            title="在独立主页打开"
            class="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-slate-200 bg-white text-xs font-semibold text-slate-600 hover:text-jade hover:border-jade"
          >
            <ExternalLink class="w-3.5 h-3.5" />
            <span class="hidden sm:inline">独立主页</span>
          </button>
          <button
            @click="ui.closeMemberDetail"
            aria-label="关闭资料"
            class="p-1.5 rounded-full bg-paper border border-line text-muted hover:text-ink hover:border-jade/50 transition"
          >
            <X class="w-4 h-4" />
          </button>
        </div>
      </div>

      <div v-if="loading" class="p-14 text-center text-muted text-sm">正在加载档案与高清相册...</div>

      <div v-else-if="member" class="grid grid-cols-1 md:grid-cols-12 flex-1 min-h-0 overflow-y-auto md:overflow-hidden">
        <!-- Left Column: Multi-Photo Gallery + Thumbnails + Voice Intro -->
        <div class="md:col-span-5 bg-slate-950 flex flex-col justify-between min-h-[300px] sm:min-h-[340px]">
          <div
            @touchstart.passive="onGalleryTouchStart"
            @touchend.passive="onGalleryTouchEnd"
            class="relative flex-1 min-h-[290px] sm:min-h-[360px] bg-slate-900 touch-pan-y select-none"
          >
            <MemberPhoto
              :src="currentMedia.url"
              :media-type="currentMedia.mediaType"
              :poster="currentMedia.posterUrl"
              :name="member.nickname"
              :controls="currentMedia.mediaType === 'VIDEO'"
              eager
              class="absolute inset-0 w-full h-full text-4xl"
            />

            <!-- Top Status Badges -->
            <div class="absolute top-3 left-3 flex flex-wrap gap-1.5 max-w-[75%]">
              <span
                v-if="member.online || member.lastOnlineAt"
                class="px-2.5 py-1 rounded-full text-xs font-semibold backdrop-blur-md shadow-sm flex items-center gap-1.5"
                :class="member.online ? 'bg-pine/85 text-white' : 'bg-black/50 text-white/95'"
              >
                <span class="w-1.5 h-1.5 rounded-full" :class="member.online ? 'bg-emerald-300 animate-pulse' : 'bg-slate-300'"></span>
                {{ formatRelativeActivity(member.lastOnlineAt, member.online, ui.t) }}
              </span>
              <span
                v-if="member.isFaceVerified"
                class="px-2.5 py-1 rounded-full bg-sky-500/90 backdrop-blur-md text-white text-xs font-bold flex items-center gap-1 shadow-sm"
              >
                <BadgeCheck class="w-3.5 h-3.5" /> 蓝标真人
              </span>
              <span v-if="member.isBoosted" class="px-2 py-1 rounded-full bg-purple-600/90 backdrop-blur-md text-white text-xs font-bold flex items-center gap-0.5">
                <Zap class="w-3 h-3 fill-current" /> 置顶
              </span>
              <span v-else-if="member.isVip" class="px-2 py-1 rounded-full bg-gradient-to-r from-amber-300 to-yellow-200 text-amber-950 text-xs font-bold flex items-center gap-0.5 shadow-sm">
                <Crown class="w-3 h-3" /> VIP
              </span>
            </div>

            <!-- Photo Counter -->
            <span
              v-if="galleryPhotos.length > 1"
              class="absolute top-3 right-3 px-2 py-0.5 rounded-full bg-black/50 backdrop-blur-md text-white text-[11px] font-semibold"
            >
              {{ activePhotoIdx + 1 }} / {{ galleryPhotos.length }}
            </span>

            <!-- Prev / Next Photo Arrows -->
            <template v-if="galleryPhotos.length > 1">
              <button
                type="button"
                @click="prevPhoto"
                aria-label="上一张照片"
                class="absolute left-2 top-1/2 -translate-y-1/2 w-8 h-8 rounded-full bg-black/45 hover:bg-black/70 backdrop-blur-sm text-white grid place-items-center transition"
              >
                <ChevronLeft class="w-5 h-5" />
              </button>
              <button
                type="button"
                @click="nextPhoto"
                aria-label="下一张照片"
                class="absolute right-2 top-1/2 -translate-y-1/2 w-8 h-8 rounded-full bg-black/45 hover:bg-black/70 backdrop-blur-sm text-white grid place-items-center transition"
              >
                <ChevronRight class="w-5 h-5" />
              </button>
            </template>

            <!-- Voice Intro Floating Button -->
            <button
              v-if="member.voiceIntroUrl || member.voiceIntroText"
              @click="ui.playVoice(member.voiceIntroUrl, member.voiceIntroText)"
              class="absolute bottom-3 left-3 right-3 px-3 py-2 rounded-2xl bg-black/60 backdrop-blur-md text-white text-xs flex items-center gap-2 hover:bg-jade/90 transition"
            >
              <Volume2 class="w-4 h-4 text-amber-200 shrink-0" />
              <span class="truncate">试听语音名片 ({{ member.voiceDurationSec }}s): "{{ member.voiceIntroText || '点击播放' }}"</span>
            </button>
          </div>

          <!-- Multi-Photo/Video Thumbnail Strip -->
          <div v-if="galleryItems.length > 1" class="p-2.5 bg-slate-950/95 flex items-center gap-2 overflow-x-auto">
            <button
              v-for="(item, idx) in galleryItems"
              :key="item.url + idx"
              type="button"
              @click="activePhotoIdx = idx"
              class="w-12 h-12 rounded-xl overflow-hidden shrink-0 border-2 transition"
              :class="idx === activePhotoIdx ? 'border-jade ring-2 ring-jade/40' : 'border-transparent opacity-60 hover:opacity-100'"
            >
              <MemberPhoto
                :src="item.url"
                :media-type="item.mediaType"
                :poster="item.posterUrl"
                :name="member.nickname"
                :autoplay="false"
                class="w-full h-full"
              />
            </button>
          </div>
        </div>

        <!-- Right Column: Structured Profile Table, Private Notes, Icebreakers & Direct Chat -->
        <div class="md:col-span-7 p-4 sm:p-5 bg-cream flex flex-col justify-between space-y-4 md:overflow-y-auto [overflow-wrap:anywhere]">
          <div class="space-y-3.5">
            <!-- Header Identity -->
            <div>
              <h2 class="text-xl sm:text-2xl font-extrabold text-ink flex flex-wrap items-center gap-2">
                <span class="letter-name">{{ member.nickname }}</span>
                <span class="font-hoian-serif text-lg sm:text-xl text-muted">{{ member.age }}</span>
                <span class="text-[11px] px-2.5 py-0.5 rounded-full bg-linen text-muted font-semibold">
                  {{ ({ LOCAL: '越南本地', VIET_KIEU: '海外越侨', TRAVELER: '赴越差旅', EXPAT: '常驻外派' })[member.identityTag] || member.identityTag }}
                </span>
              </h2>
              <p class="text-xs text-muted flex items-center gap-1 mt-1">
                <MapPin class="w-3.5 h-3.5 text-jade shrink-0" />
                {{ ({ 'Ho Chi Minh City': '胡志明市', Hanoi: '河内', 'Da Nang': '岘港' })[member.city] || member.city }} · {{ member.district || '中心城区' }} · @{{ member.username }}
              </p>
            </div>

            <!-- ThaiFriendly Structured Profile Specs Grid -->
            <div class="grid grid-cols-2 sm:grid-cols-3 gap-2 text-xs">
              <div v-if="member.heightCm" class="spec-box">
                <Ruler class="w-3.5 h-3.5 text-muted shrink-0" />
                <span>身高 <strong>{{ member.heightCm }}cm</strong></span>
              </div>
              <div v-if="member.weightKg" class="spec-box">
                <Scale class="w-3.5 h-3.5 text-muted shrink-0" />
                <span>体重 <strong>{{ member.weightKg }}kg</strong></span>
              </div>
              <div v-if="member.education" class="spec-box">
                <GraduationCap class="w-3.5 h-3.5 text-muted shrink-0" />
                <span class="truncate">{{ ({ 'High School': '高中', Bachelor: '本科', Master: '硕士+' })[member.education] || member.education }}</span>
              </div>
              <div class="spec-box">
                <Baby class="w-3.5 h-3.5 text-muted shrink-0" />
                <span>{{ member.hasChildren ? '有子女' : '无子女' }}</span>
              </div>
              <div v-if="member.occupation" class="spec-box">
                <Briefcase class="w-3.5 h-3.5 text-muted shrink-0" />
                <span class="truncate">{{ member.occupation }}</span>
              </div>
              <div class="spec-box !bg-mint/60 !border-jade/20 !text-jade">
                <Languages class="w-3.5 h-3.5 text-jade shrink-0" />
                <span class="uppercase font-bold">{{ (member.languages || []).join(' / ') }}</span>
              </div>
              <div v-if="member.lastOnlineAt" class="spec-box">
                <Clock class="w-3.5 h-3.5 text-muted shrink-0" />
                <span>{{ formatRelativeActivity(member.lastOnlineAt, member.online, ui.t) }}</span>
              </div>
              <div v-if="joinedDateLabel" class="spec-box">
                <Calendar class="w-3.5 h-3.5 text-muted shrink-0" />
                <span>加入: {{ joinedDateLabel }}</span>
              </div>
            </div>

            <!-- Bio -->
            <p class="text-sm text-ink/90 leading-relaxed bg-paper p-3.5 rounded-2xl border border-line/80">
              {{ member.bio || '这位成员暂时还没有填写详细介绍，直接发条消息打个招呼吧！' }}
            </p>

            <!-- Private CRM Note -->
            <div class="bg-amber-50/60 border border-amber-200/80 rounded-2xl p-3 space-y-1.5">
              <div class="flex items-center justify-between text-xs font-bold text-amber-950">
                <span class="flex items-center gap-1"><NotebookPen class="w-3.5 h-3.5" /> 私人备注 · 仅自己可见</span>
                <button @click="saveNote" :disabled="savingNote" class="text-jade hover:underline">保存备注</button>
              </div>
              <textarea
                v-model="noteDraft"
                @blur="saveNote"
                rows="2"
                maxlength="500"
                :readonly="savingNote"
                placeholder="记录你们聊过的咖啡馆、语言偏好或约会印象..."
                class="w-full text-xs bg-cream rounded-xl border border-amber-200/90 p-2 text-ink placeholder:text-muted/75 focus:outline-none focus:border-amber-400"
              ></textarea>
            </div>
          </div>

          <!-- Actions + Icebreakers + Direct Message -->
          <div class="space-y-2.5 pt-3 pb-[max(0.5rem,env(safe-area-inset-bottom))] sm:pb-0 border-t border-line/70">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div class="flex items-center gap-2">
                <button
                  @click="reactToMember('interest')"
                  :disabled="reacting"
                  class="px-3 py-1.5 rounded-xl text-xs font-bold border flex items-center gap-1.5 transition active:scale-95"
                  :class="member.isInterested
                    ? 'border-rose-200 bg-rose-50 text-rose-600'
                    : 'border-line bg-paper text-ink hover:border-rose-200 hover:bg-rose-50 hover:text-rose-600'"
                >
                  <Heart class="w-3.5 h-3.5" :class="member.isInterested ? 'fill-current' : ''" />
                  {{ member.isInterested ? '已发心动' : '免费发心动' }}
                </button>
                <button
                  @click="reactToMember('favorite')"
                  :disabled="reacting"
                  class="px-3 py-1.5 rounded-xl text-xs font-bold border flex items-center gap-1.5 transition active:scale-95"
                  :class="member.isFavorited
                    ? 'border-amber-200 bg-amber-50 text-amber-600'
                    : 'border-line bg-paper text-ink hover:border-amber-200 hover:bg-amber-50 hover:text-amber-600'"
                >
                  <Star class="w-3.5 h-3.5" :class="member.isFavorited ? 'fill-current' : ''" />
                  {{ member.isFavorited ? '已收藏' : '收藏' }}
                </button>
              </div>

              <button
                @click="reportMember"
                class="px-2.5 py-1.5 rounded-xl text-xs text-muted hover:text-rose-600 hover:bg-rose-50 flex items-center gap-1 transition"
              >
                <Flag class="w-3.5 h-3.5" /> 举报/拉黑
              </button>
            </div>

            <!-- 1-Tap Icebreaker Suggestions -->
            <div class="flex gap-1.5 overflow-x-auto no-scrollbar pb-0.5">
              <button
                v-for="(line, idx) in icebreakers"
                :key="idx"
                type="button"
                @click="quickMsg = line"
                class="shrink-0 max-w-[230px] truncate px-2.5 py-1 rounded-full bg-linen hover:bg-mint hover:text-jade text-[11px] font-semibold text-ink/80 transition"
                :title="line"
              >
                💬 {{ line }}
              </button>
            </div>

            <SendStatus :status="status" :cooldown="cooldown" />
            <form @submit.prevent="sendDirectMessage" class="flex items-center gap-2">
              <input
                v-model="quickMsg" :readonly="sending"
                type="text"
                placeholder="免匹配直接发私信，点上方快捷破冰语或自行输入…"
                class="min-w-0 flex-1 px-3.5 py-2.5 rounded-xl border border-line bg-paper text-sm text-ink placeholder:text-muted/75 focus:outline-none focus:border-jade focus:bg-cream transition"
              />
              <button
                type="submit"
                :disabled="sending || !quickMsg.trim()"
                class="disabled:opacity-50 px-4 py-2.5 rounded-xl bg-jade hover:bg-pine text-white text-sm font-bold flex items-center gap-1.5 shrink-0 transition active:scale-[0.98]"
              >
                <Send class="w-4 h-4" /> 直聊发送
              </button>
            </form>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.spec-box {
  @apply flex items-center gap-1.5 px-2.5 py-1.5 rounded-xl bg-paper border border-line/80 text-ink min-w-0;
}
</style>
