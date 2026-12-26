<script setup>
import { useLetter } from '@/composables/useLetter';
import SendStatus from '@/components/SendStatus.vue';
import { ref, computed, onMounted, onUnmounted, watch, nextTick } from 'vue';
import MemberPhoto from '@/components/MemberPhoto.vue';
import { useRoute, useRouter } from 'vue-router';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import http from '@/api/http';
import MoreActions from '@/components/MoreActions.vue';
import { cityLabel } from '@/i18n/member';
import { chatTime, showTime, filterConversations } from '@/i18n/chat';
import {
  ArrowLeft, BadgeCheck, Crown, Send, Languages, ShieldAlert, CheckCheck,
  RotateCcw, AlertTriangle, ImagePlus, Search, X, Timer, UserRound, MailOpen, IdCard
} from 'lucide-vue-next';

const route = useRoute();
const router = useRouter();
const auth = useAuthStore();
const ui = useUiStore();

const conversations = ref([]);
const activePartnerId = computed(() => Number(route.params.partnerId) || null);
const { status, cooldown, refreshStatus, sendLetter, sending, previewUrl, selectPhoto, removePhoto } =
  useLetter(() => activePartnerId.value);
const demoTools = import.meta.env.DEV;
const stream = ref(null);
const owner = auth.user?.id;
let inboxRequest = 0;
let messageRequest = 0;
let disposed = false;
const currentSession = () => !disposed && owner === auth.user?.id;
const messages = ref([]);
const MESSAGE_PAGE_SIZE = 50;
const INBOX_PAGE_SIZE = 50;
const hasMoreMessages = ref(false);
const loadingOlder = ref(false);
const hasMoreInbox = ref(false);
const loadingMoreInbox = ref(false);
const drafts = ref({});
const draft = computed({
  get: () => drafts.value[activePartnerId.value] || '',
  set: value => { drafts.value[activePartnerId.value] = value; }
});
const inboxTab = ref('all');
const search = ref('');
const searchField = ref(null);
const searchOpen = ref(false);
const visibleConversations = computed(() => filterConversations(conversations.value, inboxTab.value, search.value));

async function toggleSearch() {
  searchOpen.value = !searchOpen.value;
  search.value = '';
  await nextTick();
  searchField.value?.focus();
}

// Keep the last message visible across rotations and keyboard resizes
// without interrupting someone reading older messages.
let atEnd = true;
function rememberPosition() {
  const el = stream.value;
  if (el) atEnd = el.scrollHeight - el.scrollTop - el.clientHeight < 40;
}
watch(stream, (el, previous, onCleanup) => {
  if (!el) return;
  const observer = new ResizeObserver(() => {
    if (atEnd) scrollToLatest();
  });
  observer.observe(el);
  onCleanup(() => observer.disconnect());
});

const chatFileInput = ref(null);
const translations = ref({});
const translatingId = ref(null);
const partnerTyping = ref(false);
let partnerTypingTimer = null;
let lastTypingSentAt = 0;

function emitTyping() {
  if (!activePartnerId.value) return;
  const now = Date.now();
  if (now - lastTypingSentAt < 2500) return;
  lastTypingSentAt = now;
  auth.sendWsEvent({ type: 'TYPING', toUserId: activePartnerId.value });
}

const activeConversation = computed(() =>
  conversations.value.find((c) => c.partnerId === Number(activePartnerId.value)) || null
);

// A new conversation has no inbox entry until the first message is sent.
const newContact = ref(null);
const partner = computed(() => activeConversation.value || newContact.value);

async function findContact(id) {
  if (!id || activeConversation.value) return;
  try {
    const person = await http.get('/members/' + id);
    if (!currentSession() || activePartnerId.value !== id) return;
    newContact.value = {
      partnerAvatar: person.avatarUrl, partnerNickname: person.nickname,
      partnerVerified: person.isFaceVerified, partnerOnline: person.online, partnerCity: person.city
    };
  } catch {
    if (currentSession() && activePartnerId.value === id) ui.notify(ui.t.noProfile, 'error');
  }
}

function syncUnread() {
  if (currentSession()) auth.user.unreadCount = conversations.value.reduce((n, c) => n + c.unreadCount, 0);
}

async function loadInbox() {
  const request = ++inboxRequest;
  try {
    const limit = Math.min(100, Math.max(INBOX_PAGE_SIZE, conversations.value.length || INBOX_PAGE_SIZE));
    const data = await http.get('/chat/conversations', { params: { limit, offset: 0 } });
    if (!currentSession() || request !== inboxRequest) return false;
    conversations.value = data;
    hasMoreInbox.value = data.length >= limit;
    syncUnread();
    return true;
  } catch (err) {
    if (currentSession() && request === inboxRequest) ui.notify(err.message || '会话加载失败', 'error');
    return false;
  }
}

async function loadMoreInbox() {
  if (loadingMoreInbox.value || !hasMoreInbox.value) return;
  loadingMoreInbox.value = true;
  try {
    const data = await http.get('/chat/conversations', {
      params: { limit: INBOX_PAGE_SIZE, offset: conversations.value.length }
    });
    if (!currentSession()) return;
    const seen = new Set(conversations.value.map(c => c.id));
    const appended = data.filter(c => !seen.has(c.id));
    conversations.value = [...conversations.value, ...appended];
    hasMoreInbox.value = data.length >= INBOX_PAGE_SIZE;
    syncUnread();
  } catch (err) {
    if (currentSession()) ui.notify(err.message || '加载更多会话失败', 'error');
  } finally {
    loadingMoreInbox.value = false;
  }
}

async function scrollToLatest() {
  await nextTick();
  if (!stream.value) return;
  atEnd = true;
  stream.value.scrollTop = stream.value.scrollHeight;
}

async function loadMessages(partnerId, scroll = true) {
  if (!partnerId || !currentSession()) return;
  const request = ++messageRequest;
  try {
    const data = await http.get(`/chat/messages/${partnerId}`, { params: { limit: MESSAGE_PAGE_SIZE } });
    if (!currentSession() || request !== messageRequest || partnerId !== activePartnerId.value) return;
    if (messages.value.length > MESSAGE_PAGE_SIZE) {
      const byId = new Map(messages.value.map(m => [m.id, m]));
      for (const m of data) byId.set(m.id, m);
      messages.value = [...byId.values()].sort((a, b) => a.id - b.id);
    } else {
      messages.value = data;
      hasMoreMessages.value = data.length >= MESSAGE_PAGE_SIZE;
    }
    if (activeConversation.value) activeConversation.value.unreadCount = 0;
    syncUnread();
    if (scroll) scrollToLatest();
  } catch (err) {
    if (currentSession() && request === messageRequest) ui.notify(err.message || '消息加载失败', 'error');
  }
}

async function loadOlderMessages() {
  const partnerId = activePartnerId.value;
  if (!partnerId || !hasMoreMessages.value || loadingOlder.value || !messages.value.length) return;
  const beforeId = messages.value[0].id;
  const el = stream.value;
  const prevHeight = el?.scrollHeight || 0;
  const prevTop = el?.scrollTop || 0;
  loadingOlder.value = true;
  try {
    const data = await http.get(`/chat/messages/${partnerId}`, {
      params: { beforeId, limit: MESSAGE_PAGE_SIZE }
    });
    if (!currentSession() || partnerId !== activePartnerId.value) return;
    const existing = new Set(messages.value.map(m => m.id));
    const older = data.filter(m => !existing.has(m.id));
    if (older.length) {
      messages.value = [...older, ...messages.value];
      await nextTick();
      if (el) el.scrollTop = prevTop + (el.scrollHeight - prevHeight);
    }
    hasMoreMessages.value = data.length >= MESSAGE_PAGE_SIZE;
  } catch (err) {
    if (currentSession()) ui.notify(err.message || '历史消息加载失败', 'error');
  } finally {
    loadingOlder.value = false;
  }
}

async function sendChat() {
  const text = draft.value;
  const partnerId = activePartnerId.value;
  if (!currentSession() || !partnerId) return;
  const res = await sendLetter(text);
  if (!res || !currentSession()) return;
  if (drafts.value[partnerId] === text) delete drafts.value[partnerId];
  if (partnerId === activePartnerId.value) {
    if (!messages.value.some(m => m.id === res.message.id)) messages.value.push(res.message);
    scrollToLatest();
  }
  await loadInbox();
}

async function translateBubble(msg) {
  const targetLang = ui.lang;
  const id = activePartnerId.value;
  translatingId.value = msg.id;
  try {
    const res = await http.post('/chat/translate', {
      text: msg.content,
      targetLang: ui.lang,
      hometownCity: auth.user?.hometownCity || ''
    });
    if (!currentSession() || targetLang !== ui.lang || id !== activePartnerId.value) return;
    translations.value[msg.id] = {
      text: res.translatedText,
      dialect: res.dialectLabel || ''
    };
    if (atEnd) scrollToLatest();
  } catch (err) {
    ui.notify(err.message || '翻译失败', 'error');
  } finally {
    if (translatingId.value === msg.id) translatingId.value = null;
  }
}

async function resetDemoCooldown() {
  const receiverId = activePartnerId.value;
  if (!receiverId || !demoTools) return;
  try {
    await http.post('/chat/demo-reset-cooldown', null, { params: { receiverId } });
    if (receiverId === activePartnerId.value) await refreshStatus();
  } catch (error) {
    ui.notify(error.message, 'error');
  }
}

async function reportAndBlockPartner() {
  if (!activePartnerId.value) return;
  await http.post('/interactions/report', {
    reportedUserId: Number(activePartnerId.value),
    category: 'SCAM_COC',
    details: '用户在私聊防诈预警横幅点击一键举报拉黑（疑似越南定金 Cọc 或范五老街酒托）'
  });
  ui.notify('已成功拉黑该高危账号并移交风控后台封禁！', 'success');
  await router.replace('/chat');
  await loadInbox();
}

async function refreshChat() {
  if (await loadInbox()) {
    findContact(activePartnerId.value);
    await loadMessages(activePartnerId.value);
  }
}

const stopWsListener = auth.onWsEvent(async evt => {
  if (evt.type === 'RECONNECTED') {
    await refreshChat();
  } else if (evt.type === 'NEW_MESSAGE') {
    if (evt.message?.senderId === activePartnerId.value) {
      partnerTyping.value = false;
      clearTimeout(partnerTypingTimer);
    }
    if (await loadInbox() && activePartnerId.value === evt.message.senderId) {
      await loadMessages(activePartnerId.value);
    }
  } else if (evt.type === 'MESSAGES_READ' && activePartnerId.value === evt.readerId) {
    await loadMessages(activePartnerId.value, false);
  } else if (evt.type === 'PARTNER_TYPING' && Number(evt.fromUserId) === activePartnerId.value) {
    partnerTyping.value = true;
    clearTimeout(partnerTypingTimer);
    partnerTypingTimer = setTimeout(() => { partnerTyping.value = false; }, 3500);
  }
});

onMounted(() => {
  window.scrollTo(0, 0);
  refreshChat();
});

watch(() => ui.lang, () => { translations.value = {}; });
onUnmounted(() => {
  disposed = true;
  clearTimeout(partnerTypingTimer);
  stopWsListener();
});

watch(activePartnerId, partnerId => {
  messageRequest++;
  messages.value = [];
  hasMoreMessages.value = false;
  loadingOlder.value = false;
  translations.value = {};
  translatingId.value = null;
  newContact.value = null;
  findContact(partnerId);
  partnerTyping.value = false;
  clearTimeout(partnerTypingTimer);
  loadMessages(partnerId);
});
</script>

<template>
  <div class="mail-layout" :class="{ 'chat-open': activePartnerId }">
    <aside class="mail-index" :class="activePartnerId ? 'hidden md:flex' : 'flex'">
      <div class="flex items-center gap-2 px-2 pt-1 xl:gap-4">
        <h1 class="shrink-0 text-xl font-extrabold xl:text-2xl">{{ ui.t.inboxTitle }}</h1>
        <span v-if="auth.user?.unreadCount" class="truncate rounded-lg bg-mint px-2 py-1.5 text-xs font-bold text-jade xl:px-3">
          {{ ui.t.unreadCount.replace('{n}', auth.user.unreadCount) }}
        </span>
        <button class="letter-action ml-auto" :aria-label="ui.t.inboxSearch" :aria-expanded="searchOpen" @click="toggleSearch">
          <component :is="searchOpen ? X : Search" class="h-5 w-5" />
        </button>
      </div>
      <input v-if="searchOpen" v-model="search" ref="searchField" type="search" @keydown.esc="toggleSearch"
        class="mx-2 mt-2 min-h-11 rounded-lg border border-line bg-paper px-3 text-sm"
        :placeholder="ui.t.inboxSearch" :aria-label="ui.t.inboxSearch" />
      <div class="mx-2 mb-4 mt-1 flex gap-8 border-b border-line text-[15px] text-muted">
        <button v-for="tab in ['all', 'unread']" :key="tab" @click="inboxTab = tab" :aria-pressed="inboxTab === tab"
          class="-mb-px min-h-12 border-b-2" :class="inboxTab === tab ? 'border-jade font-bold text-jade' : 'border-transparent'">
          {{ tab === 'all' ? ui.t.inboxAll : ui.t.unread }}
        </button>
      </div>

      <div class="min-h-0 flex-1 overflow-y-auto">
        <p v-if="!conversations.length" class="p-4 text-sm text-muted">
          {{ ui.t.emptyInbox }} <router-link to="/browse" class="font-semibold text-jade underline">{{ ui.t.goDiscover }}</router-link>
        </p>
        <p v-else-if="!visibleConversations.length" class="p-4 text-sm text-muted">{{ ui.t.noChats }}</p>

        <router-link v-for="conv in visibleConversations" :key="conv.id" :to="'/chat/' + conv.partnerId"
          class="inbox-item" :class="{ selected: activePartnerId === conv.partnerId }">
          <span class="relative shrink-0">
            <MemberPhoto :src="conv.partnerAvatar" :name="conv.partnerNickname" :autoplay="false" class="h-12 w-12 rounded-full object-cover" />
            <span v-if="conv.partnerOnline" class="online-dot"></span>
          </span>
          <div class="min-w-0 flex-1">
            <div class="flex items-center gap-1">
              <span class="truncate font-bold">{{ conv.partnerNickname }}</span>
              <BadgeCheck v-if="conv.partnerVerified" class="letter-verified h-4 w-4" :aria-label="ui.t.verifiedBlue" />
              <Crown v-if="conv.lastSenderVip" class="h-4 w-4 shrink-0 text-amber-600" aria-label="VIP" />
              <time class="ml-auto shrink-0 text-xs text-muted" :datetime="conv.lastMessageAt">{{ chatTime(conv.lastMessageAt, ui.t, ui.lang) }}</time>
            </div>
            <div class="mt-1.5 flex items-center gap-2">
              <ShieldAlert v-if="conv.hasRiskWarning" class="h-4 w-4 shrink-0 text-rose-600" :aria-label="ui.t.riskLabel" />
              <span class="truncate text-sm text-muted">{{ auth.user?.showMessagePreview === false ? ui.t.settings.hiddenPreview : conv.lastMessagePreview }}</span>
              <span v-if="conv.unreadCount" class="ml-auto min-w-5 rounded-full bg-rose-600 px-1 text-center text-xs font-bold leading-5 text-white">
                {{ conv.unreadCount }}
              </span>
            </div>
          </div>
        </router-link>
        <div v-if="hasMoreInbox && !search && inboxTab === 'all'" class="p-3 text-center">
          <button type="button" @click="loadMoreInbox" :disabled="loadingMoreInbox"
            class="letter-secondary h-9 px-4 text-xs text-jade">
            {{ loadingMoreInbox ? '加载中…' : '加载更多会话' }}
          </button>
        </div>
      </div>
    </aside>

    <section :class="activePartnerId ? 'flex' : 'hidden md:flex'" class="thread">
      <div v-if="!activePartnerId" class="flex flex-1 flex-col items-center justify-center gap-4 p-8 text-center text-muted">
        <MailOpen class="h-10 w-10 text-jade" :stroke-width="1.3" />
        <p>{{ ui.t.selectConvHint }}</p>
      </div>
      <template v-else>
        <header class="thread-head">
          <router-link to="/chat" :aria-label="ui.t.backBtn" class="letter-action md:hidden"><ArrowLeft class="h-5 w-5" /></router-link>
          <router-link v-if="partner" :to="'/member/' + activePartnerId" class="flex min-w-0 flex-1 items-center gap-3">
            <span class="relative shrink-0">
              <MemberPhoto :src="partner.partnerAvatar" :name="partner.partnerNickname" :autoplay="false" class="h-10 w-10 rounded-full object-cover md:h-11 md:w-11" />
              <span v-if="partner.partnerOnline" class="online-dot"></span>
            </span>
            <div class="min-w-0">
              <h2 class="flex items-center gap-1.5">
                <span class="letter-name truncate text-xl md:text-2xl">{{ partner.partnerNickname }}</span>
                <BadgeCheck v-if="partner.partnerVerified" class="letter-verified h-4 w-4" :aria-label="ui.t.verifiedBlue" />
              </h2>
              <p class="mt-0.5 truncate text-xs text-muted">
                <span v-if="partnerTyping" class="font-bold text-jade">{{ ui.t.typingNow }}</span>
                <span v-else>{{ [cityLabel(partner.partnerCity, ui.t), partner.partnerOnline && ui.t.online].filter(Boolean).join('  ·  ') }}</span>
              </p>
            </div>
          </router-link>
          <div v-else class="flex-1">{{ ui.t.inboxTitle }}</div>
          <router-link :to="'/member/' + activePartnerId" class="letter-action hidden shrink-0 bg-paper px-4 text-jade lg:inline-flex">
            <UserRound class="h-4 w-4" />{{ ui.t.memberProfile }}
          </router-link>
          <MoreActions :key="activePartnerId">
            <p v-if="activeConversation" class="border-b border-line px-3 py-2 text-xs text-muted">
              {{ activeConversation.mutualRounds }} {{ ui.t.roundsUnit }}
            </p>
            <router-link :to="'/member/' + activePartnerId"><UserRound class="h-4 w-4" />{{ ui.t.memberProfile }}</router-link>
            <button @click="ui.openMemberDetail(activePartnerId)"><IdCard class="h-4 w-4" />{{ ui.t.verifiedQuickView }}</button>
            <router-link to="/profile"><Languages class="h-4 w-4" />{{ auth.user?.hometownCity || ui.t.chooseCountryShort }}</router-link>
            <button v-if="demoTools && cooldown" @click="resetDemoCooldown"><RotateCcw class="h-4 w-4" />{{ ui.t.demoReset }}</button>
            <button v-if="demoTools && !auth.isVip" :disabled="sending || !!draft || !!previewUrl"
              @click="draft = 'Hi! Add my Zalo 0901234567 so we can chat outside!'">
              <ShieldAlert class="h-4 w-4" />测试 Zalo 截流拦截
            </button>
          </MoreActions>
        </header>
        <div v-if="activeConversation?.hasRiskWarning"
          class="flex max-h-[23dvh] shrink-0 flex-wrap items-center justify-between gap-2 overflow-auto border-b border-rose-200 bg-rose-50 px-4 py-3 text-xs text-rose-800" role="alert">
          <div class="flex min-w-[180px] flex-1 items-start gap-2">
            <ShieldAlert class="h-5 w-5 shrink-0 text-rose-600" />
            <div>
              <p class="font-bold">{{ ui.t.scamBannerTitle }}</p>
              <p class="mt-1 leading-relaxed">{{ ui.t.scamBannerDesc }}</p>
            </div>
          </div>
          <button @click="reportAndBlockPartner" class="min-h-11 rounded-lg bg-rose-700 px-4 text-xs font-bold text-white hover:bg-rose-800">
            {{ ui.t.reportBlockBtn }}
          </button>
        </div>

        <div ref="stream" @scroll.passive="rememberPosition"
          class="min-h-0 flex-1 space-y-4 overflow-y-auto p-4 [overflow-wrap:anywhere] md:p-6" role="log">
          <div v-if="hasMoreMessages" class="pb-1 text-center">
            <button type="button" @click="loadOlderMessages" :disabled="loadingOlder"
              class="rounded-full border border-line bg-cream px-3.5 py-1.5 text-xs font-semibold text-jade hover:border-jade disabled:opacity-50">
              {{ loadingOlder ? '加载更早消息…' : '查看更早消息' }}
            </button>
          </div>
          <template v-for="(m, index) in messages" :key="m.id">
            <time v-if="showTime(m, messages[index - 1])" class="block pb-1 text-center text-xs text-muted" :datetime="m.createdAt">
              {{ chatTime(m.createdAt, ui.t, ui.lang, true) }}
            </time>
            <div class="chat-row" :class="{ outgoing: m.senderId === owner }">
              <div v-if="m.senderId !== owner" class="hidden w-9 shrink-0 md:block">
                <MemberPhoto v-if="partner && (index === 0 || messages[index - 1].senderId !== m.senderId || showTime(m, messages[index - 1]))"
                  :src="partner.partnerAvatar" :name="partner.partnerNickname" :autoplay="false" class="h-9 w-9 rounded-full object-cover" />
              </div>
              <div class="flex min-w-0 max-w-[86%] flex-col items-start sm:max-w-[75%]">
                <div class="bubble" :class="{ flagged: m.riskFlag, photo: m.mediaUrl }">
                  <div v-if="m.riskFlag" class="mb-1 flex items-center gap-1 text-xs font-bold text-rose-700" :title="m.riskFlag">
                    <AlertTriangle class="h-4 w-4" />{{ ui.t.riskLabel }}
                  </div>
                  <div v-if="m.mediaUrl" class="relative mb-1.5 overflow-hidden rounded-lg">
                    <img :src="m.mediaUrl" alt="" class="max-h-64 w-full object-cover" @load="atEnd && scrollToLatest()" />
                    <span class="absolute bottom-1.5 left-1.5 flex items-center gap-1 rounded-full bg-black/65 px-2 py-1 text-[11px] text-white">
                      <Timer class="h-3 w-3" />{{ ui.t.expires }}
                    </span>
                  </div>
                  <p class="whitespace-pre-wrap" :class="{ 'px-1': m.mediaUrl }">{{ m.content }}</p>
                  <div v-if="translations[m.id]" class="translation" :lang="ui.lang">
                    <Languages class="mt-0.5 h-4 w-4 shrink-0" />
                    <div>
                      <p v-if="translations[m.id].dialect" class="text-xs font-bold">{{ translations[m.id].dialect }}</p>
                      <p class="whitespace-pre-wrap">{{ translations[m.id].text }}</p>
                    </div>
                  </div>
                </div>
                <div class="bubble-tools">
                  <button v-if="!translations[m.id]" @click="translateBubble(m)" :disabled="translatingId === m.id"
                    class="translate" :title="ui.t.showTranslation">
                    <Languages class="h-4 w-4" />
                    <span :class="{ 'sr-only': m.senderId === owner && translatingId !== m.id }">
                      {{ translatingId === m.id ? ui.t.translating : ui.t.showTranslation }}
                    </span>
                  </button>
                  <template v-if="m.senderId === owner">
                    <span v-if="auth.isVip && m.readAt" class="flex items-center gap-1">
                      <CheckCheck class="h-4 w-4 text-jade" />{{ ui.t.readReceiptOk }}
                    </span>
                    <button v-else-if="!auth.isVip" @click="ui.openPaywall(ui.t.readReceiptVip)"
                      class="hover:text-amber-700">{{ ui.t.readReceiptVip }}</button>
                  </template>
                </div>
              </div>
            </div>
          </template>
        </div>

        <SendStatus :status="status" :cooldown="cooldown" class="send-status" />
        <div v-if="previewUrl" class="flex shrink-0 items-center gap-3 border-t border-line bg-paper px-4 py-2 text-xs text-muted">
          <img :src="previewUrl" :alt="ui.t.addPhoto" class="h-14 w-14 rounded-lg object-cover" />
          <span>{{ ui.t.expires }}</span>
          <button type="button" @click="removePhoto" :disabled="sending" class="letter-action ml-auto" :aria-label="ui.t.removeMedia">
            <X class="h-5 w-5" />
          </button>
        </div>
        <form @submit.prevent="sendChat()" class="chat-composer">
          <input ref="chatFileInput" type="file" accept="image/jpeg,image/png,image/webp" class="hidden" @change="selectPhoto" />
          <button type="button" @click="chatFileInput?.click()" :disabled="sending"
            :aria-label="ui.t.addPhoto" :title="ui.t.addPhoto" class="letter-action text-muted">
            <ImagePlus class="h-[22px] w-[22px]" />
          </button>
          <input v-model="draft" @input="emitTyping" @focus="scrollToLatest" type="text"
            :placeholder="ui.t.writeMessage" :aria-label="ui.t.writeMessage" class="min-w-0 flex-1 placeholder:text-muted" />
          <button type="submit" :disabled="sending || (!draft.trim() && !previewUrl)"
            :aria-label="ui.t.sendBtn" class="letter-primary h-11 w-11 shrink-0 rounded-full px-0 md:w-auto md:rounded-lg md:px-6">
            <Send class="h-5 w-5" /> <span class="hidden md:inline">{{ ui.t.sendBtn }}</span>
          </button>
        </form>
      </template>
    </section>
  </div>
</template>

<style scoped>
.mail-layout {
  @apply mx-auto grid max-w-7xl grid-cols-1 gap-5;
  height: calc(100dvh - var(--nav-top) - var(--nav-bottom));
  grid-template-rows: minmax(0, 1fr);
}
.mail-index, .thread {
  @apply min-h-0 min-w-0 flex-col bg-cream;
}
.mail-index { padding: 14px 10px 0; }
.inbox-item {
  @apply relative flex min-h-[86px] items-center gap-3 rounded-xl px-3 py-3 hover:bg-paper;
}
.inbox-item.selected { @apply bg-mint; }
.inbox-item:not(.selected) + .inbox-item:not(.selected)::before {
  content: '';
  position: absolute;
  inset: 0 12px auto 72px;
  border-top: 1px solid theme('colors.line');
}
.online-dot {
  @apply absolute bottom-0 right-0 h-3 w-3 rounded-full border-2 border-cream bg-emerald-500;
}
.thread { @apply bg-paper; }
.thread-head {
  @apply z-10 flex shrink-0 items-center gap-1 border-b border-line bg-cream px-1 pb-3 pt-3 md:gap-3 md:p-5;
}
.chat-row { @apply flex items-start gap-3; }
.outgoing { @apply justify-end; }
.chat-row.outgoing > div { @apply items-end; }
.bubble {
  @apply max-w-full rounded-2xl rounded-bl-md border border-line/85 bg-cream px-3.5 py-2.5 text-[15px] leading-relaxed shadow-[0_4px_14px_-10px_rgba(32,24,18,0.18)];
}
.outgoing .bubble { @apply rounded-2xl rounded-br-md border-jade bg-jade text-white shadow-[0_6px_16px_-10px_rgba(19,90,75,0.4)]; }
.bubble.photo { @apply w-[min(270px,65vw)] p-1.5 pb-2; }
.chat-row .bubble.flagged { @apply border-rose-400 bg-rose-50 text-ink; }
.translation {
  @apply mt-2 flex items-start gap-2 rounded-xl bg-paper/80 border border-line/70 px-2.5 py-2 text-sm text-jade;
}
.outgoing .bubble:not(.flagged) .translation { @apply bg-white/15 border-white/20 text-white; }
.bubble-tools { @apply flex items-center gap-3 text-xs text-muted; }
.bubble-tools:not(:empty) { @apply mt-1; }
.translate { @apply flex min-h-6 items-center gap-1 text-xs text-jade hover:underline; }
.outgoing .translate { @apply w-6 justify-center; }
.send-status {
  @apply border-t border-line bg-cream px-4;
}
.chat-composer {
  @apply flex shrink-0 items-center gap-2 border-t border-line bg-cream p-2;
  padding-bottom: calc(10px + env(safe-area-inset-bottom));
}
.chat-composer input[type=text] {
  @apply min-h-11 rounded-full border border-line bg-paper px-4 text-base outline-none focus:border-jade;
}
@media (max-width: 767px) {
  .chat-open { height: 100dvh; }
  .thread-head { padding-top: calc(12px + env(safe-area-inset-top)); }
  .translate { position: relative; min-height: 32px; }
  .translate::after { content: ""; position: absolute; inset: -6px; }
  .outgoing .translate { width: 32px; }
}
@media (min-width: 768px) {
  .mail-layout {
    grid-template-columns: clamp(254px, 28vw, 356px) minmax(0, 1fr);
    padding: clamp(12px, 2.8vh, 24px) clamp(14px, 2.5vw, 32px);
  }
  .mail-index, .thread { @apply overflow-hidden rounded-2xl; }
  .mail-index { padding: 16px 12px 12px; }
  .thread { @apply bg-linen; }
  .outgoing .translate { opacity: .75; }
  .outgoing .translate:hover, .outgoing .translate:focus-visible { opacity: 1; }
  .chat-composer {
    @apply m-4 mt-0 rounded-xl border border-line p-2.5 focus-within:border-jade;
  }
  .chat-composer input[type=text] { @apply border-0 bg-transparent px-1; }
  .send-status { @apply mx-4 mb-2 rounded-lg border; }
}
@media (min-width: 768px) and (max-width: 1023px) {
  .mail-layout { gap: 12px; }
  .mail-index { padding: 8px; }
  .inbox-item { gap: 8px; padding: 10px 6px; }
}
</style>
