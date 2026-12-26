<script setup>
import { ref, computed, watch, nextTick, onMounted, onUnmounted } from 'vue';
import { pullProgress } from '@/api/touchGesture';
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router';
import { useUiStore } from '@/stores/uiStore';
import { useAuthStore } from '@/stores/authStore';
import MemberPhoto from '@/components/MemberPhoto.vue';
import NearbySettings from '@/components/NearbySettings.vue';
import { distanceLabel, distanceOptions } from '@/api/nearby';
import { cityLabel, languageLabels } from '@/i18n/member';
import http from '@/api/http';
import {
  parsePrevtimes,
  serializePrevtimes,
  buildNextCursor,
  appendBrowseMembers,
  hasNextBatch,
  buildPageNumbers,
  formatRelativeActivity,
  buildSavedSearchLabel,
  addSavedSearch,
  removeSavedSearch
} from '@/api/browseCursor';
import {
  BadgeCheck,
  Volume2,
  MapPin,
  Navigation,
  Lock,
  Search,
  Zap,
  Crown,
  MessageCircle,
  ChevronLeft,
  ChevronRight,
  ChevronsLeft,
  SlidersHorizontal,
  X,
  SearchX,
  RefreshCw,
  ArrowUp,
  LoaderCircle,
  Heart,
  Star,
  Sparkles,
  Flame,
  Radio,
  Camera,
  Bookmark,
  BookmarkPlus
} from 'lucide-vue-next';

const route = useRoute();
const router = useRouter();
const ui = useUiStore();
const auth = useAuthStore();

const members = ref([]);
const loading = ref(false);
const loadError = ref('');
const totalElements = ref(0);
const pageNumber = ref(1);
const currentStarttime = ref(null);
const nextStarttime = ref(null);
const nextStartId = ref(null);
const prevtimes = ref([]);
const hasNext = ref(false);
const hasPrev = ref(false);

const smallScreen = window.matchMedia('(max-width: 1023px)');
const mobile = ref(smallScreen.matches);
const moreAnchor = ref(null);
const loadingMore = ref(false);
const moreFailed = ref(false);
const manualMore = ref(false);
let savedPosition = null;

const advanced = ref(false);
const compact = ref(localStorage.getItem('vf_browse_compact') === '1');
const pageSizeOptions = [12, 20, 30];
const defaultPageSize = () => (compact.value ? 20 : 12);
const gridModes = [
  { compact: false, label: 'standardGrid' },
  { compact: true, label: 'compactGrid' }
];
const queryInput = ref('');
const busyCardIds = ref(new Set());
const savingSearchOpen = ref(false);
const saveSearchName = ref('');
const announcements = ref([]);
const dismissedAnnIds = ref(new Set());

async function loadActiveAnnouncements() {
  try {
    const res = await http.get('/announcements/active');
    announcements.value = Array.isArray(res) ? res : [];
  } catch {
    announcements.value = [];
  }
}
loadActiveAnnouncements();

function dismissAnnouncement(id) {
  dismissedAnnIds.value = new Set([...dismissedAnnIds.value, id]);
}

const savedStorageKey = computed(() => `vf_saved_searches_${auth.user?.id || 'guest'}`);
const savedSearches = ref([]);

const hotPresets = computed(() => [
  { id: 'hcmc_online_f', label: [ui.t.hcmc, ui.t.genderFemale, ui.t.online].join(' · '), vip: false, filters: { tab: 'online', city: 'Ho Chi Minh City', gender: 'FEMALE', onlineOnly: true } },
  { id: 'hanoi_new', label: ui.t.hanoi + ' · ' + ui.t.tabNew, vip: false, filters: { tab: 'new', city: 'Hanoi' } },
  { id: 'danang_pop', label: ui.t.danang + ' · ' + ui.t.tabPopular, vip: false, filters: { tab: 'popular', city: 'Da Nang' } },
  { id: 'young_nokids', label: '20-28 · ' + ui.t.childrenNo, vip: false, filters: { tab: 'online', minAge: '20', maxAge: '28', hasChildren: 'false' } },
  { id: 'vip_zh_blue', label: ui.t.verifiedBlue + ' · ' + languageLabels(['zh'], ui.lang) + ' (VIP)', vip: true, filters: { tab: 'popular', verifiedOnly: true, language: 'zh' } }
]);

function loadSavedSearches() {
  try {
    const raw = localStorage.getItem(savedStorageKey.value);
    const parsed = raw ? JSON.parse(raw) : [];
    savedSearches.value = Array.isArray(parsed) ? parsed : [];
  } catch {
    savedSearches.value = [];
  }
}

function persistSavedSearches(next) {
  savedSearches.value = next;
  try {
    localStorage.setItem(savedStorageKey.value, JSON.stringify(next));
  } catch {
  }
}

function openSaveSearchInput() {
  saveSearchName.value = buildSavedSearchLabel(filters.value);
  savingSearchOpen.value = true;
}

function confirmSaveSearch() {
  const next = addSavedSearch(savedSearches.value, saveSearchName.value, filters.value);
  persistSavedSearches(next);
  savingSearchOpen.value = false;
  saveSearchName.value = '';
  ui.notify('已保存为常用筛选条件', 'success');
}

function deleteSavedSearch(id) {
  persistSavedSearches(removeSavedSearch(savedSearches.value, id));
}

function applyPresetFilters(presetFilters, requiresVip = false) {
  const needsVip = requiresVip || Boolean(
    presetFilters.verifiedOnly || presetFilters.voiceOnly || presetFilters.language ||
    presetFilters.education || presetFilters.minHeight || presetFilters.maxHeight ||
    presetFilters.minWeight || presetFilters.maxWeight
  );
  if (needsVip && !auth.isLoggedIn) {
    ui.openAuthPrompt('登录或注册后即可使用快捷高级筛选条件');
    return;
  }
  if (needsVip && !auth.isVip) {
    ui.openPaywall('该快捷筛选包含 VIP 专属条件（如蓝标 / 语言 / 身高体重），升级 VIP 即可一键使用。');
    return;
  }
  navigateBrowse({
    filters: { ...defaultFilters(), size: filters.value.size, ...presetFilters }
  });
}

const defaultFilters = () => ({
  tab: 'online',
  maxDistanceKm: null,
  city: 'ALL',
  gender: 'ALL',
  identityTag: 'ALL',
  minAge: '',
  maxAge: '',
  hasChildren: 'ALL',
  minHeight: '',
  maxHeight: '',
  minWeight: '',
  maxWeight: '',
  education: 'ALL',
  onlineOnly: false,
  verifiedOnly: false,
  voiceOnly: false,
  language: 'ALL',
  keyword: '',
  size: defaultPageSize()
});

const filters = ref(defaultFilters());

const nearby = computed(() => filters.value.tab === 'nearby');
const needsLocation = computed(() => nearby.value && !auth.user?.nearbyUntil);

const tabs = computed(() => [
  { id: 'online', label: ui.t.tabOnline, icon: Radio },
  { id: 'new', label: ui.t.tabNew, icon: Sparkles },
  { id: 'popular', label: ui.t.tabPopular, icon: Flame },
  { id: 'nearby', label: ui.t.tabNearby, icon: Navigation }
]);

const cities = computed(() => [
  ['ALL', ui.t.allCities],
  ['Ho Chi Minh City', ui.t.hcmc],
  ['Hanoi', ui.t.hanoi],
  ['Da Nang', ui.t.danang]
]);

const ageOptions = [18, 20, 22, 25, 28, 30, 35, 40, 45, 50, 55, 60];
const heightOptions = [150, 155, 160, 165, 170, 175, 180, 185, 190];
const weightOptions = [40, 45, 50, 55, 60, 65, 70, 75, 80, 90];

const advancedActiveCount = computed(() => {
  let n = 0;
  if (filters.value.identityTag !== 'ALL') n++;
  if (filters.value.language !== 'ALL') n++;
  if (filters.value.education !== 'ALL') n++;
  if (filters.value.minHeight || filters.value.maxHeight) n++;
  if (filters.value.minWeight || filters.value.maxWeight) n++;
  if (filters.value.verifiedOnly) n++;
  if (filters.value.voiceOnly) n++;
  return n;
});

const hasAnyFilter = computed(() => (
  filters.value.maxDistanceKm !== null ||
  filters.value.city !== 'ALL' ||
  filters.value.gender !== 'ALL' ||
  filters.value.minAge !== '' ||
  filters.value.maxAge !== '' ||
  filters.value.hasChildren !== 'ALL' ||
  filters.value.onlineOnly ||
  filters.value.keyword !== '' ||
  advancedActiveCount.value > 0
));

const totalPages = computed(() => Math.max(1, Math.ceil(totalElements.value / filters.value.size)));
const visiblePages = computed(() => buildPageNumbers(pageNumber.value, totalPages.value));

let controller;
let searchTimer;

function readQueryIntoState(q) {
  const f = defaultFilters();
  const tab = String(q.tab || '').toLowerCase();
  if (tabs.value.some(option => option.id === tab)) f.tab = tab;
  if (tab === 'nearby' && distanceOptions.includes(Number(q.maxDistanceKm))) {
    f.maxDistanceKm = Number(q.maxDistanceKm);
  }
  if (q.city) f.city = String(q.city);
  if (q.gender) f.gender = String(q.gender).toUpperCase();
  if (q.identityTag) f.identityTag = String(q.identityTag).toUpperCase();
  if (q.minAge) f.minAge = String(q.minAge);
  if (q.maxAge) f.maxAge = String(q.maxAge);
  if (q.hasChildren === 'true' || q.hasChildren === 'false') f.hasChildren = q.hasChildren;
  if (q.minHeight) f.minHeight = String(q.minHeight);
  if (q.maxHeight) f.maxHeight = String(q.maxHeight);
  if (q.minWeight) f.minWeight = String(q.minWeight);
  if (q.maxWeight) f.maxWeight = String(q.maxWeight);
  if (q.education) f.education = String(q.education);
  f.onlineOnly = q.onlineOnly === 'true' || q.onlineOnly === '1';
  f.verifiedOnly = q.verifiedOnly === 'true' || q.verifiedOnly === '1';
  f.voiceOnly = q.voiceOnly === 'true' || q.voiceOnly === '1';
  if (q.language) f.language = String(q.language);
  if (q.keyword) f.keyword = String(q.keyword);
  const fallbackSize = defaultPageSize();
  const parsedSize = Number.parseInt(String(q.size || fallbackSize), 10);
  f.size = pageSizeOptions.includes(parsedSize) ? parsedSize : fallbackSize;

  filters.value = f;
  queryInput.value = f.keyword;
  if (advancedActiveCount.value > 0) advanced.value = true;

  const parsedStart = Number.parseInt(String(q.starttime || ''), 10);
  const parsedStartId = Number.parseInt(String(q.startid || ''), 10);
  const history = parsePrevtimes(q.prevtimes);
  const page = Number(q.page);
  return {
    // Old bookmarks encode the page in the length of the cursor history.
    page: Number.isSafeInteger(page) && page > 0 && (page - 1) * f.size <= 2147483647
      ? page : history.length + 1,
    starttime: Number.isFinite(parsedStart) && parsedStart > 0 ? parsedStart : undefined,
    prevtimes: history,
    startid: Number.isFinite(parsedStartId) && parsedStartId > 0 ? parsedStartId : undefined
  };
}

function buildRouteQuery(overrides = {}) {
  const f = { ...filters.value, ...(overrides.filters || {}) };
  const q = {};
  if (f.tab && f.tab !== 'online') q.tab = f.tab;
  if (f.tab === 'nearby' && f.maxDistanceKm) q.maxDistanceKm = String(f.maxDistanceKm);
  if (overrides.page > 1) q.page = String(overrides.page);

  if (f.city !== 'ALL') q.city = f.city;
  if (f.gender !== 'ALL') q.gender = f.gender;
  if (f.identityTag !== 'ALL') q.identityTag = f.identityTag;
  if (f.minAge) q.minAge = String(f.minAge);
  if (f.maxAge) q.maxAge = String(f.maxAge);
  if (f.hasChildren !== 'ALL') q.hasChildren = f.hasChildren;
  if (f.minHeight) q.minHeight = String(f.minHeight);
  if (f.maxHeight) q.maxHeight = String(f.maxHeight);
  if (f.minWeight) q.minWeight = String(f.minWeight);
  if (f.maxWeight) q.maxWeight = String(f.maxWeight);
  if (f.education !== 'ALL') q.education = f.education;
  if (f.onlineOnly) q.onlineOnly = '1';
  if (f.verifiedOnly) q.verifiedOnly = '1';
  if (f.voiceOnly) q.voiceOnly = '1';
  if (f.language !== 'ALL') q.language = f.language;
  if (f.keyword) q.keyword = f.keyword;
  if (f.size !== defaultPageSize()) q.size = String(f.size);
  return q;
}

function navigateBrowse(overrides = {}, replace = false) {
  const target = { path: '/browse', query: buildRouteQuery(overrides) };
  if (replace) router.replace(target);
  else router.push(target);
}

function updateFilter(patch, replace = false) {
  navigateBrowse({ filters: patch }, replace);
}

function setVipFilter(key, value) {
  const isActivating = Boolean(value) && value !== 'ALL';
  if (!auth.isLoggedIn && isActivating) {
    ui.openAuthPrompt('登录或注册后即可使用身高、体重、学历、蓝标等高级筛选功能');
    return;
  }
  if (!auth.isVip && isActivating) {
    ui.openPaywall('升级 VIP 解锁身高、体重、学历、蓝标、语音和语言高级筛选。');
    return;
  }
  updateFilter({ [key]: value });
}

function identityLabel(tag) {
  if (!tag) return '';
  const zh = ui.lang === 'zh';
  const map = {
    LOCAL: zh ? '越南本地' : 'Local',
    VIET_KIEU: zh ? '海外越侨' : 'Viet Kieu',
    TRAVELER: zh ? '赴越差旅' : 'Traveler',
    EXPAT: zh ? '常驻外派' : 'Expat'
  };
  return map[String(tag).toUpperCase()] || tag;
}

function toggleDensity(nextCompact) {
  if (compact.value === nextCompact) return;
  compact.value = nextCompact;
  localStorage.setItem('vf_browse_compact', nextCompact ? '1' : '0');
  const targetSize = defaultPageSize();
  const nextQuery = buildRouteQuery({ filters: { size: targetSize } });
  const targetPath = router.resolve({ path: '/browse', query: nextQuery }).fullPath;
  if (targetPath !== route.fullPath) {
    router.replace({ path: '/browse', query: nextQuery });
  } else if (filters.value.size !== targetSize) {
    loadRoute();
  }
}

function applySearch() {
  clearTimeout(searchTimer);
  const kw = queryInput.value.trim();
  if (kw === filters.value.keyword) return;
  updateFilter({ keyword: kw }, true);
}

function resetAll() {
  clearTimeout(searchTimer);
  queryInput.value = '';
  navigateBrowse({ filters: defaultFilters() });
}

function goFirstPage() {
  if (loading.value) return;
  navigateBrowse();
  scrollToTop();
}

function goPage(page) {
  if (loading.value || page === pageNumber.value || page < 1 || page > totalPages.value) return;
  navigateBrowse({ page });
  scrollToTop();
}

function nextCursor() {
  if (nearby.value) return { page: pageNumber.value + 1 };
  return buildNextCursor({
    starttime: currentStarttime.value,
    nextStarttime: nextStarttime.value,
    nextStartId: nextStartId.value,
    prevtimes: prevtimes.value
  });
}

function scrollToTop() {
  window.scrollTo({ top: 0, behavior: 'smooth' });
}

function loadMore() {
  if (route.name !== 'explore' || !mobile.value || !hasNext.value ||
      loading.value || loadingMore.value || refreshing.value) return;
  const cursor = nextCursor();
  if (cursor) fetchBrowse(cursor, true);
}

const pull = ref(0);
const refreshing = ref(false);
let touchStart = null;

function cancelPull() {
  touchStart = null;
  pull.value = 0;
}

function startPull(event) {
  cancelPull();
  if (needsLocation.value || event.touches.length !== 1 || window.scrollY > 0 || loading.value || refreshing.value ||
      event.target.closest('input, textarea, select, [contenteditable], dialog, .overflow-y-auto')) return;
  touchStart = event.touches[0];
}

function trackPull(event) {
  if (!touchStart) return;
  if (event.touches.length !== 1 || window.scrollY > 0 || loading.value) return cancelPull();
  const point = event.touches[0];
  const value = pullProgress(point.clientX - touchStart.clientX, point.clientY - touchStart.clientY);
  if (value === null) return cancelPull();
  if (value && event.cancelable) event.preventDefault();
  pull.value = value;
}

async function endPull(event) {
  const ready = pull.value >= 1 && !event.touches.length && !loading.value && !refreshing.value;
  cancelPull();
  if (!ready) return;
  if (event.cancelable) event.preventDefault();
  refreshing.value = true;
  // A fresh first page must drop the old cursor, including the previous-page history.
  if (route.query.starttime || route.query.startid || route.query.prevtimes) {
    const failure = await router.replace({ path: '/browse', query: buildRouteQuery() });
    if (!failure) return; // The route watcher owns this request.
  }
  await fetchBrowse({ prevtimes: [] });
}

// The button is also the fallback for browsers without IntersectionObserver.
watch([moreAnchor, () => route.name, manualMore], ([anchor, name, manual], previous, onCleanup) => {
  if (!anchor || name !== 'explore' || manual || !window.IntersectionObserver) return;
  const observer = new IntersectionObserver(entries => {
    if (anchor === moreAnchor.value && entries.some(entry => entry.isIntersecting)) loadMore();
  }, { rootMargin: '0px 0px 180px 0px' });
  observer.observe(anchor);
  onCleanup(() => observer.disconnect());
}, { flush: 'post' });

async function fetchBrowse(cursor, append = false) {
  controller?.abort();
  const request = new AbortController();
  controller = request;
  loading.value = !append;
  loadingMore.value = append;
  moreFailed.value = false;
  manualMore.value = false;
  loadError.value = '';

  const f = filters.value;
  const params = {
    tab: f.tab,
    size: f.size,
    city: f.city,
    gender: f.gender,
    identityTag: f.identityTag,
    onlineOnly: f.onlineOnly,
    verifiedOnly: f.verifiedOnly,
    voiceOnly: f.voiceOnly,
    language: f.language
  };
  if (nearby.value && f.maxDistanceKm) params.maxDistanceKm = f.maxDistanceKm;
  // Proximity has no time cursor. Mobile appends the next distance-ranked page.
  const numbered = !mobile.value || nearby.value;
  if (numbered) {
    params.page = cursor.page || 1;
  } else {
    if (cursor.starttime) params.starttime = cursor.starttime;
    if (cursor.prevtimes.length) params.prevtimes = serializePrevtimes(cursor.prevtimes);
    if (cursor.startid) params.startid = cursor.startid;
  }
  if (f.minAge) params.minAge = Number(f.minAge);
  if (f.maxAge) params.maxAge = Number(f.maxAge);
  if (f.hasChildren === 'true' || f.hasChildren === 'false') params.hasChildren = f.hasChildren === 'true';
  if (f.minHeight) params.minHeight = Number(f.minHeight);
  if (f.maxHeight) params.maxHeight = Number(f.maxHeight);
  if (f.minWeight) params.minWeight = Number(f.minWeight);
  if (f.maxWeight) params.maxWeight = Number(f.maxWeight);
  if (f.education !== 'ALL') params.education = f.education;
  if (f.keyword) params.keyword = f.keyword;

  try {
    const res = await http.get('/members/browse', {
      signal: request.signal,
      params
    });
    if (request.signal.aborted) return;
    const batch = res.content || [];
    const next = append ? appendBrowseMembers(members.value, batch) : batch;
    // An overlapping batch must not create a loop of background requests.
    manualMore.value = append && next.length === members.value.length;
    members.value = next;
    if (refreshing.value) ui.notify(ui.t.refreshDone, 'success');
    totalElements.value = res.totalElements || 0;
    pageNumber.value = res.pageNumber || 1;
    currentStarttime.value = res.starttime || null;
    nextStarttime.value = res.nextStarttime || null;
    nextStartId.value = res.nextStartId || null;
    prevtimes.value = res.prevtimes || [];
    hasNext.value = numbered ? Boolean(res.hasNext) : hasNextBatch(cursor, res);
    hasPrev.value = Boolean(res.hasPrev);
    if (numbered && !append && pageNumber.value !== params.page) {
      navigateBrowse({ page: pageNumber.value }, true);
    }
  } catch (err) {
    if (request.signal.aborted) return;
    if (err.code === 'NEARBY_DISABLED' && auth.user) {
      auth.user.nearbyUntil = null;
    } else if (err.code === 'VIP_FILTER_REQUIRED') {
      ui.openPaywall(err.message);
      updateFilter({
        verifiedOnly: false,
        voiceOnly: false,
        language: 'ALL',
        education: 'ALL',
        minHeight: '',
        maxHeight: '',
        minWeight: '',
        maxWeight: ''
      }, true);
    } else if (append) {
      moreFailed.value = true;
    } else if (refreshing.value && members.value.length) {
      ui.notify(ui.t.refreshError, 'error');
    } else {
      loadError.value = err.message || '加载成员目录失败，请检查网络后重试。';
    }
  } finally {
    if (!request.signal.aborted) {
      loading.value = false;
      loadingMore.value = false;
      refreshing.value = false;
    }
  }
}

async function quickReact(member, action) {
  if (!auth.isLoggedIn) {
    ui.openAuthPrompt(
      action === 'favorite'
        ? `登录或免费注册后，即可收藏 ${member.nickname} 到你的专属清单`
        : `登录或免费注册后，即可向 ${member.nickname} 发送心动提醒`
    );
    return;
  }
  if (busyCardIds.value.has(member.id)) return;
  busyCardIds.value = new Set([...busyCardIds.value, member.id]);
  try {
    const res = await http.post(`/interactions/${member.id}/${action}`);
    if (action === 'favorite') {
      member.isFavorited = Boolean(res.favorited);
      ui.notify(member.isFavorited ? `已收藏 ${member.nickname}` : `已取消收藏 ${member.nickname}`, 'info');
    } else {
      member.isInterested = true;
      ui.notify(`已向 ${member.nickname} 发送心动！`, 'success');
    }
  } catch (err) {
    ui.notify(err.message || '操作失败', 'error');
  } finally {
    const next = new Set(busyCardIds.value);
    next.delete(member.id);
    busyCardIds.value = next;
  }
}

function openMemberFromGrid(memberId, writeLetter = false) {
  const path = writeLetter ? `/chat/${memberId}` : `/member/${memberId}`;
  if (!auth.isLoggedIn) {
    const target = members.value.find((m) => m.id === memberId);
    const label = target?.nickname ? ` ${target.nickname} 的` : '';
    ui.openAuthPrompt(`登录或免费注册后，即可查看${label}完整主页、照片/视频并直接发私信`, path);
    return;
  }
  ui.setBrowseStrip(members.value);
  router.push(path);
}

function playCardVoice(member) {
  if (!auth.isLoggedIn) {
    ui.openAuthPrompt(`登录或免费注册后，即可收听 ${member.nickname} 的真人语音名片`);
    return;
  }
  ui.playVoice(member.voiceIntroUrl, member.voiceIntroText);
}

watch(
  () => ui.memberReactionSync,
  (patch) => {
    if (!patch) return;
    const target = members.value.find((m) => m.id === patch.memberId);
    if (!target) return;
    if (typeof patch.isFavorited === 'boolean') target.isFavorited = patch.isFavorited;
    if (typeof patch.isInterested === 'boolean') target.isInterested = patch.isInterested;
  }
);

watch(savedStorageKey, loadSavedSearches, { immediate: true });

watch(queryInput, (val) => {
  if (val.trim() === filters.value.keyword) return;
  clearTimeout(searchTimer);
  searchTimer = setTimeout(applySearch, 350);
});

onBeforeRouteLeave((to, from) => {
  clearTimeout(searchTimer);
  cancelPull();
  if (to.name === 'member-profile' && mobile.value) {
    savedPosition = { path: from.fullPath, top: window.scrollY };
  }
});

watch(
  [() => route.name === 'explore' ? route.fullPath : null, () => auth.user?.nearbyUntil],
  ([path, until], [, previousUntil]) => {
    if (until !== previousUntil) savedPosition = null;
    if (!path) return;
    const previous = savedPosition;
    savedPosition = null;
    if (mobile.value && previous?.path === path) {
      nextTick(() => window.scrollTo(0, previous.top));
      return;
    }
    loadRoute();
  },
  { immediate: true }
);

function loadRoute() {
  const cursor = readQueryIntoState(route.query);
  if (needsLocation.value) {
    controller?.abort();
    members.value = [];
    totalElements.value = 0;
    pageNumber.value = 1;
    hasNext.value = hasPrev.value = false;
    loading.value = loadingMore.value = refreshing.value = false;
    loadError.value = '';
    return;
  }
  if (mobile.value && route.query.page) {
    // Mobile starts a continuous list at the first result, preserving the filters.
    navigateBrowse({}, true);
    return;
  }
  fetchBrowse(cursor);
}

function updateLayout() {
  mobile.value = smallScreen.matches;
  if (route.name === 'explore') loadRoute();
}

onMounted(() => {
  smallScreen.addEventListener('change', updateLayout);
  if (route.hash === '#member-search') {
    const input = document.getElementById('member-search');
    input?.focus({ preventScroll: true });
    input?.scrollIntoView({ block: 'center' });
  }
});

onUnmounted(() => {
  smallScreen.removeEventListener('change', updateLayout);
  controller?.abort();
  clearTimeout(searchTimer);
});
</script>

<template>
  <section class="browse-surface space-y-3.5 sm:space-y-4"
    @touchstart.passive="startPull" @touchmove="trackPull" @touchend="endPull" @touchcancel="cancelPull">
    <div v-if="pull || refreshing" class="pointer-events-none flex items-center justify-center overflow-hidden"
      :style="{ height: (refreshing ? 44 : 50 * pull) + 'px' }">
      <span role="status" class="inline-flex items-center gap-2 text-xs font-bold text-jade">
        <RefreshCw class="h-4 w-4" :class="{ 'animate-spin': refreshing }"
          :style="refreshing ? {} : { transform: 'rotate(' + pull * 300 + 'deg)' }" />
        {{ refreshing ? ui.t.refreshingMembers : pull >= 1 ? ui.t.releaseRefresh : ui.t.pullRefresh }}
      </span>
    </div>
    <!-- Platform Official Announcements Banner (Managed from Standalone Admin Console) -->
    <div
      v-for="ann in announcements.filter(a => !dismissedAnnIds.has(a.id))"
      :key="ann.id"
      class="rounded-2xl border px-3.5 py-2.5 flex items-start justify-between gap-3 text-xs sm:text-sm shadow-xs"
      :class="ann.level === 'WARNING'
        ? 'bg-rose-50 border-rose-200 text-rose-900'
        : ann.level === 'PROMO'
          ? 'bg-amber-50 border-amber-200 text-amber-950'
          : 'bg-sky-50 border-sky-200 text-sky-950'"
    >
      <div class="min-w-0 leading-relaxed">
        <span class="font-extrabold mr-1.5">📢 {{ ann.title }}：</span>
        <span>{{ ann.content }}</span>
      </div>
      <button type="button" @click="dismissAnnouncement(ann.id)" aria-label="关闭公告" class="p-1 rounded-lg hover:bg-black/5 shrink-0">
        <X class="w-4 h-4" />
      </button>
    </div>

    <header class="flex items-center justify-between gap-3 px-1 py-1 sm:py-3">
      <div class="min-w-0">
        <p class="letter-label mb-1 hidden sm:block">{{ ui.t.heroTag }}</p>
        <h1 class="letter-name truncate text-3xl sm:text-[2.75rem]">Xin chào{{ auth.user?.nickname ? ', ' + auth.user.nickname : '' }}!</h1>
        <p class="mt-1 text-xs text-muted sm:text-sm">{{ auth.isLoggedIn ? ui.t.freeMsgHint : ui.t.loginHeroSub }}</p>
      </div>
      <div v-if="!auth.isLoggedIn" class="hidden shrink-0 gap-2 sm:flex">
        <router-link to="/login" class="letter-secondary px-4">{{ ui.t.loginHaveAccount }}</router-link>
        <router-link :to="{ path: '/login', query: { mode: 'register' } }" class="letter-primary">{{ ui.t.joinWriteBtn }}</router-link>
      </div>
      <router-link v-else to="/play" class="letter-secondary shrink-0 bg-mint px-3 text-jade sm:px-6">
        <Flame class="h-4 w-4" />{{ ui.t.navPlay }}
      </router-link>
    </header>

    <!-- Command & Filter Bar (Hoi An Letter Paper Style) -->
    <div class="rounded-2xl bg-cream border border-line/90 p-3 sm:p-4 space-y-2.5 sm:space-y-3 shadow-[0_8px_24px_-20px_rgba(72,42,24,0.22)]">
      <!-- Row 1: Browse Mode Tabs + Search + Grid Density -->
      <div class="flex flex-col gap-2.5 lg:flex-row lg:items-center lg:justify-between">
        <div class="grid min-w-0 grid-cols-4 items-center gap-1 rounded-xl bg-linen p-1 sm:gap-1.5 lg:flex lg:shrink-0" role="tablist" aria-label="浏览排序模式">
          <button
            v-for="tab in tabs"
            :key="tab.id"
            type="button"
            role="tab"
            :aria-selected="filters.tab === tab.id"
            @click="updateFilter({ tab: tab.id })"
            class="inline-flex items-center justify-center gap-1.5 px-1 sm:px-2.5 xl:px-3 py-2 sm:py-1.5 rounded-lg text-xs sm:text-sm font-bold transition"
            :class="filters.tab === tab.id
              ? 'bg-cream text-jade shadow-sm'
              : 'text-muted hover:text-ink'"
          >
            <component :is="tab.icon" class="hidden sm:block w-3.5 h-3.5 shrink-0" />
            <span class="truncate">{{ tab.label }}</span>
          </button>
        </div>

        <div class="flex min-w-0 items-center justify-end gap-2 lg:flex-1">
          <form class="relative min-w-0 flex-1 lg:max-w-[17rem]" role="search" @submit.prevent="applySearch">
            <Search class="w-4 h-4 text-muted absolute left-3 top-1/2 -translate-y-1/2" />
            <input
              id="member-search"
              v-model="queryInput"
              type="text"
              :placeholder="mobile ? ui.t.searchShort : ui.t.searchHint"
              :aria-label="ui.t.searchHint"
              class="h-10 w-full rounded-xl border border-line bg-paper pl-9 text-xs text-ink placeholder:text-muted/75 focus:border-jade focus:bg-cream focus:outline-none focus:ring-2 focus:ring-jade/15 sm:text-sm transition"
              :class="queryInput ? 'pr-8' : 'pr-3'"
            />
            <button
              v-if="queryInput"
              type="button"
              @click="queryInput = ''; applySearch()"
              aria-label="清除搜索"
              class="absolute right-1.5 top-1/2 -translate-y-1/2 p-1 text-muted hover:text-ink"
            >
              <X class="w-3.5 h-3.5" />
            </button>
          </form>

          <button
            type="button"
            @click="advanced = !advanced"
            :aria-expanded="advanced"
            :aria-label="ui.t.filters"
            class="relative inline-flex h-10 w-10 shrink-0 items-center justify-center rounded-xl border transition sm:hidden"
            :class="advanced || advancedActiveCount
              ? 'border-jade/40 bg-mint text-jade'
              : 'border-line bg-paper text-muted hover:border-jade/40 hover:text-jade'"
          >
            <SlidersHorizontal class="h-4 w-4" />
            <span
              v-if="advancedActiveCount > 0"
              class="absolute -right-1 -top-1 grid h-4 min-w-4 place-items-center rounded-full bg-jade px-1 text-[10px] font-bold text-white"
            >
              {{ advancedActiveCount }}
            </span>
          </button>

          <div role="group" :aria-label="ui.t.gridLayout"
            class="relative grid h-10 shrink-0 grid-cols-2 rounded-xl bg-linen p-0.5">
            <span aria-hidden="true"
              class="pointer-events-none absolute inset-y-1 left-1 w-[calc(50%_-_0.25rem)] rounded-lg bg-jade shadow-sm motion-safe:transition-transform motion-safe:duration-200"
              :class="{ 'translate-x-full': compact }"></span>
            <button
              v-for="mode in gridModes"
              :key="mode.label"
              type="button"
              :aria-pressed="compact === mode.compact"
              :title="ui.t[mode.label]"
              @click="toggleDensity(mode.compact)"
              class="relative flex min-w-10 items-center justify-center gap-1.5 rounded-lg text-[13px] font-bold transition-colors sm:min-w-[4.75rem] sm:px-3.5"
              :class="compact === mode.compact ? 'text-white' : 'text-muted hover:text-jade'"
            >
              <span aria-hidden="true" class="grid h-4 w-4 shrink-0 auto-rows-fr gap-0.5"
                :class="mode.compact ? 'grid-cols-3' : 'grid-cols-2'">
                <span v-for="cell in mode.compact ? 9 : 4" :key="cell" class="rounded-[1px] bg-current"></span>
              </span>
              <span class="sr-only sm:not-sr-only">{{ ui.t[mode.label] }}</span>
            </button>
          </div>

          <select
            :value="filters.size"
            @change="updateFilter({ size: Number($event.target.value) })"
            :aria-label="ui.t.perPage"
            class="hidden h-10 shrink-0 rounded-xl border border-line bg-paper px-2.5 text-xs font-semibold text-ink hover:border-jade focus:border-jade focus:outline-none sm:block"
          >
            <option v-for="size in pageSizeOptions" :key="size" :value="size">
              {{ size }} / {{ ui.t.pageSuffix || ui.t.pagePrefix.toLowerCase() }}
            </option>
          </select>
        </div>
      </div>

      <!-- Row 2: Inline Free Quick Filters (Horizontally swipeable single row on mobile) -->
      <div class="flex flex-nowrap sm:flex-wrap items-center gap-1.5 sm:gap-2 pt-2.5 border-t border-line/60 text-xs sm:text-sm overflow-x-auto no-scrollbar -mx-1 px-1 pb-0.5">
        <select
          :value="filters.gender"
          @change="updateFilter({ gender: $event.target.value })"
          aria-label="性别筛选"
          class="tf-select shrink-0"
        >
          <option value="ALL">{{ ui.t.genderAll }}</option>
          <option value="FEMALE">{{ ui.t.genderFemale }}</option>
          <option value="MALE">{{ ui.t.genderMale }}</option>
        </select>

        <!-- Age range -->
        <div class="tf-range shrink-0">
          <span class="text-xs font-semibold text-muted shrink-0">{{ ui.t.ageLabel }}</span>
          <div class="inline-flex items-center gap-0.5">
            <select
              :value="filters.minAge"
              @change="updateFilter({ minAge: $event.target.value })"
              aria-label="最小年龄"
              class="bg-transparent text-xs sm:text-sm font-semibold text-ink focus:outline-none cursor-pointer"
            >
              <option value="">18</option>
              <option v-for="age in ageOptions" :key="'min-' + age" :value="String(age)">{{ age }}</option>
            </select>
            <span class="text-muted/60">–</span>
            <select
              :value="filters.maxAge"
              @change="updateFilter({ maxAge: $event.target.value })"
              aria-label="最大年龄"
              class="bg-transparent text-xs sm:text-sm font-semibold text-ink focus:outline-none cursor-pointer"
            >
              <option value="">60+</option>
              <option v-for="age in ageOptions" :key="'max-' + age" :value="String(age)">{{ age }}</option>
            </select>
          </div>
        </div>

        <!-- City -->
        <select
          :value="filters.city"
          @change="updateFilter({ city: $event.target.value })"
          aria-label="城市"
          class="tf-select shrink-0"
        >
          <option v-for="[id, label] in cities" :key="id" :value="id">{{ label }}</option>
        </select>

        <!-- Children (Free ThaiFriendly filter) -->
        <select
          :value="filters.hasChildren"
          @change="updateFilter({ hasChildren: $event.target.value })"
          aria-label="子女情况"
          class="tf-select shrink-0"
        >
          <option value="ALL">{{ ui.t.childrenAll }}</option>
          <option value="false">{{ ui.t.childrenNo }}</option>
          <option value="true">{{ ui.t.childrenYes }}</option>
        </select>

        <!-- Online Now pill -->
        <button
          type="button"
          @click="updateFilter({ onlineOnly: !filters.onlineOnly })"
          :aria-pressed="filters.onlineOnly"
          class="tf-pill shrink-0"
          :class="filters.onlineOnly
            ? '!border-jade/50 !bg-mint !text-jade'
            : ''"
        >
          <span class="w-2 h-2 rounded-full bg-emerald-500"></span>
          {{ ui.t.onlineNow }}
        </button>

        <!-- Desktop advanced filters -->
        <button
          type="button"
          @click="advanced = !advanced"
          :aria-expanded="advanced"
          class="tf-pill hidden sm:inline-flex shrink-0"
          :class="advanced || advancedActiveCount > 0
            ? '!border-jade/50 !bg-mint !text-jade'
            : ''"
        >
          <SlidersHorizontal class="w-3.5 h-3.5" />
          {{ ui.t.filters }}
          <span
            v-if="advancedActiveCount > 0"
            class="px-1.5 py-0.5 rounded-full bg-jade text-white text-[10px] leading-none"
          >
            {{ advancedActiveCount }}
          </span>
        </button>

        <button
          v-if="hasAnyFilter"
          type="button"
          @click="openSaveSearchInput"
          class="h-9 px-3 rounded-xl border border-amber-300/70 bg-amber-50/75 text-amber-900 hover:bg-amber-100/80 text-xs font-bold inline-flex items-center gap-1 shrink-0 transition"
        >
          <BookmarkPlus class="w-3.5 h-3.5" /> 保存筛选
        </button>

        <button
          v-if="hasAnyFilter"
          type="button"
          @click="resetAll"
          class="h-9 px-2.5 text-xs font-bold text-jade hover:underline sm:ml-auto shrink-0"
        >
          {{ ui.t.reset }}
        </button>
      </div>

      <!-- Inline Save Search Name Bar -->
      <form
        v-if="savingSearchOpen"
        @submit.prevent="confirmSaveSearch"
        class="flex flex-wrap items-center gap-2 pt-2 border-t border-line/60 text-xs"
      >
        <input
          v-model="saveSearchName"
          type="text"
          maxlength="32"
          placeholder="给这组常用筛选起个名字…"
          class="flex-1 min-w-[180px] h-8 px-3 rounded-lg border border-amber-300 bg-paper focus:bg-cream focus:outline-none text-xs text-ink"
        />
        <button type="submit" class="h-8 px-3 rounded-lg bg-jade text-white font-bold">确认保存</button>
        <button type="button" @click="savingSearchOpen = false" class="h-8 px-2.5 text-muted">取消</button>
      </form>

      <!-- Row 2.5: Hot Presets & Saved Searches Strip (Swipeable single row on mobile) -->
      <div class="flex flex-nowrap sm:flex-wrap items-center gap-1.5 pt-2 border-t border-line/60 text-[11px] overflow-x-auto no-scrollbar -mx-1 px-1">
        <span class="font-bold text-muted/80 mr-0.5 shrink-0">{{ ui.t.hotPresetsLabel }}</span>
        <button
          v-for="preset in hotPresets"
          :key="preset.id"
          type="button"
          @click="applyPresetFilters(preset.filters, preset.vip)"
          class="inline-flex items-center gap-1 px-2.5 py-1 rounded-full bg-linen/85 hover:bg-mint hover:text-jade text-ink/80 font-semibold transition shrink-0"
        >
          <Lock v-if="preset.vip && !auth.isVip" class="w-3 h-3 text-amber-600" />
          {{ preset.label }}
        </button>

        <template v-if="savedSearches.length">
          <span class="h-3.5 border-l border-line mx-1 shrink-0"></span>
          <span class="font-bold text-amber-800 inline-flex items-center gap-0.5 shrink-0">
            <Bookmark class="w-3 h-3" /> {{ ui.t.savedLabel }}
          </span>
          <span
            v-for="item in savedSearches"
            :key="item.id"
            class="inline-flex items-center gap-1 pl-2.5 pr-1 py-1 sm:py-0.5 rounded-full bg-amber-50/90 border border-amber-200/80 text-amber-900 font-semibold shrink-0"
          >
            <button type="button" @click="applyPresetFilters(item.filters)" class="hover:underline">
              {{ item.name }}
            </button>
            <button
              type="button"
              @click="deleteSavedSearch(item.id)"
              :aria-label="'删除筛选 ' + item.name"
              class="p-0.5 rounded-full hover:bg-amber-200/80 text-amber-700"
            >
              <X class="w-3 h-3" />
            </button>
          </span>
        </template>
      </div>

      <!-- Row 3: Expandable Advanced / VIP Filter Drawer (Clean symmetrical layout) -->
      <div
        v-if="advanced"
        class="pt-2.5 border-t border-line/60 space-y-2 lg:space-y-0 lg:flex lg:flex-wrap lg:items-center lg:gap-2 text-xs sm:text-sm"
      >
        <!-- 3 Compact Dropdowns Row -->
        <div class="grid grid-cols-3 gap-1.5 sm:gap-2 lg:contents">
          <select
            :value="filters.identityTag"
            @change="updateFilter({ identityTag: $event.target.value })"
            aria-label="身份标签"
            class="tf-select min-w-0"
          >
            <option value="ALL">全部身份</option>
            <option value="LOCAL">越南本地</option>
            <option value="VIET_KIEU">海外越侨</option>
            <option value="TRAVELER">赴越差旅</option>
            <option value="EXPAT">常驻外派</option>
          </select>

          <select
            :value="filters.education"
            @change="setVipFilter('education', $event.target.value); $event.target.value = filters.education"
            aria-label="学历筛选"
            class="tf-select min-w-0"
          >
            <option value="ALL">{{ auth.isVip ? '学历不限' : '学历 VIP' }}</option>
            <option value="High School">高中</option>
            <option value="Bachelor">本科</option>
            <option value="Master">硕士+</option>
          </select>

          <select
            :value="filters.language"
            @change="setVipFilter('language', $event.target.value); $event.target.value = filters.language"
            aria-label="外语能力"
            class="tf-select min-w-0"
          >
            <option value="ALL">{{ auth.isVip ? '外语不限' : '外语 VIP' }}</option>
            <option value="zh">中文</option>
            <option value="en">English</option>
            <option value="ko">한국어</option>
            <option value="vi">Tiếng Việt</option>
          </select>
        </div>

        <!-- Height & Weight Single-Line Range Rows -->
        <div class="grid grid-cols-1 sm:grid-cols-2 gap-1.5 sm:gap-2 lg:contents">
          <div class="tf-range justify-between lg:justify-start">
            <span class="inline-flex items-center gap-1 text-xs font-semibold text-muted whitespace-nowrap">
              <Lock v-if="!auth.isVip" class="w-3 h-3 text-amber-600 shrink-0" />
              {{ ui.t.heightLabel }}
            </span>
            <div class="inline-flex items-center gap-1 shrink-0">
              <select
                :value="filters.minHeight"
                @change="setVipFilter('minHeight', $event.target.value); $event.target.value = filters.minHeight"
                aria-label="最小身高"
                class="bg-transparent text-xs font-semibold text-ink focus:outline-none cursor-pointer"
              >
                <option value="">不限</option>
                <option v-for="h in heightOptions" :key="'hmin-' + h" :value="String(h)">{{ h }}</option>
              </select>
              <span class="text-muted/60">–</span>
              <select
                :value="filters.maxHeight"
                @change="setVipFilter('maxHeight', $event.target.value); $event.target.value = filters.maxHeight"
                aria-label="最大身高"
                class="bg-transparent text-xs font-semibold text-ink focus:outline-none cursor-pointer"
              >
                <option value="">不限</option>
                <option v-for="h in heightOptions" :key="'hmax-' + h" :value="String(h)">{{ h }}</option>
              </select>
            </div>
          </div>

          <div class="tf-range justify-between lg:justify-start">
            <span class="inline-flex items-center gap-1 text-xs font-semibold text-muted whitespace-nowrap">
              <Lock v-if="!auth.isVip" class="w-3 h-3 text-amber-600 shrink-0" />
              {{ ui.t.weightLabel }}
            </span>
            <div class="inline-flex items-center gap-1 shrink-0">
              <select
                :value="filters.minWeight"
                @change="setVipFilter('minWeight', $event.target.value); $event.target.value = filters.minWeight"
                aria-label="最小体重"
                class="bg-transparent text-xs font-semibold text-ink focus:outline-none cursor-pointer"
              >
                <option value="">不限</option>
                <option v-for="w in weightOptions" :key="'wmin-' + w" :value="String(w)">{{ w }}</option>
              </select>
              <span class="text-muted/60">–</span>
              <select
                :value="filters.maxWeight"
                @change="setVipFilter('maxWeight', $event.target.value); $event.target.value = filters.maxWeight"
                aria-label="最大体重"
                class="bg-transparent text-xs font-semibold text-ink focus:outline-none cursor-pointer"
              >
                <option value="">不限</option>
                <option v-for="w in weightOptions" :key="'wmax-' + w" :value="String(w)">{{ w }}</option>
              </select>
            </div>
          </div>
        </div>

        <!-- Symmetrical 2-Column Verified & Voice Toggles -->
        <div class="grid grid-cols-2 gap-1.5 sm:gap-2 lg:contents">
          <button
            type="button"
            :aria-pressed="filters.verifiedOnly"
            @click="setVipFilter('verifiedOnly', !filters.verifiedOnly)"
            class="tf-pill"
            :class="filters.verifiedOnly ? '!border-sky-300 !bg-sky-50 !text-sky-800' : ''"
          >
            <component :is="auth.isVip ? BadgeCheck : Lock" class="w-3.5 h-3.5 shrink-0" />
            <span class="truncate">{{ ui.t.verifiedBlue }}</span>
          </button>

          <button
            type="button"
            :aria-pressed="filters.voiceOnly"
            @click="setVipFilter('voiceOnly', !filters.voiceOnly)"
            class="tf-pill"
            :class="filters.voiceOnly ? '!border-jade/50 !bg-mint !text-jade' : ''"
          >
            <component :is="auth.isVip ? Volume2 : Lock" class="w-3.5 h-3.5 shrink-0" />
            <span class="truncate">{{ ui.t.voiceCard }}</span>
          </button>
        </div>
      </div>
    </div>

    <NearbySettings v-if="nearby" :key="auth.user?.id" :radius="filters.maxDistanceKm"
      @radius="updateFilter({ maxDistanceKm: $event })" />

    <template v-if="!needsLocation">
    <div v-if="mobile && !loadError && (!loading || refreshing)" class="flex items-center justify-between px-1 text-xs text-muted">
      <span>{{ totalElements }} {{ ui.t.members }}</span>
      <button v-if="route.query.prevtimes || route.query.starttime" type="button" class="pg-btn" @click="goFirstPage">
        <ChevronsLeft class="h-4 w-4" />{{ ui.t.firstPage }}
      </button>
    </div>
    <div v-else-if="!mobile" class="flex flex-wrap items-center justify-between gap-2 px-1 text-xs text-muted">
      <div class="flex flex-wrap items-center gap-2 sm:gap-3">
        <span class="font-bold text-slate-900">
          {{ ui.t.pagePrefix }} {{ pageNumber }} / {{ totalPages }} {{ ui.t.pageSuffix }}
        </span>
        <span aria-live="polite" v-if="!loadError && (!loading || refreshing)">
          · {{ totalElements }} {{ ui.t.members }}
        </span>
      </div>

      <div v-if="hasPrev || hasNext" class="flex items-center gap-1.5">
        <button
          type="button"
          :disabled="loading || !hasPrev"
          @click="goFirstPage"
          class="pg-btn"
          :title="ui.t.firstPage"
        >
          <ChevronsLeft class="w-4 h-4" />
          <span class="hidden sm:inline">{{ ui.t.firstPage }}</span>
        </button>
        <button
          type="button"
          :disabled="loading || !hasPrev"
          @click="goPage(pageNumber - 1)"
          class="pg-btn"
        >
          <ChevronLeft class="w-4 h-4" />
          {{ ui.t.prevPage }}
        </button>
        <button
          type="button"
          :disabled="loading || !hasNext"
          @click="goPage(pageNumber + 1)"
          class="pg-btn pg-btn-primary"
        >
          {{ ui.t.nextPage }}
          <ChevronRight class="w-4 h-4" />
        </button>
      </div>
    </div>

    <!-- Empty or Error State -->
    <div v-if="loadError || (!loading && !members.length)" class="rounded-2xl bg-white border border-slate-200 text-center p-12">
      <component :is="loadError ? RefreshCw : SearchX" class="w-8 h-8 text-slate-400 mx-auto mb-3" />
      <p class="text-sm text-slate-600">{{ loadError || (nearby ? ui.t.nearbyEmpty : ui.t.noMatches) }}</p>
      <div class="mt-4 flex items-center justify-center gap-3">
        <button
          v-if="hasPrev"
          type="button"
          @click="goFirstPage"
          class="px-4 py-2 rounded-xl border border-slate-200 text-slate-700 font-semibold text-xs hover:bg-slate-50"
        >
          {{ ui.t.firstPage }}
        </button>
        <button
          type="button"
          @click="loadError ? loadRoute() : resetAll()"
          class="px-4 py-2 rounded-xl bg-jade text-white font-semibold text-xs hover:bg-pine"
        >
          {{ loadError ? ui.t.retry : ui.t.reset }}
        </button>
      </div>
    </div>

    <!-- ThaiFriendly High-Density Member Grid -->
    <div
      v-else
      class="grid gap-3"
      :class="compact
        ? 'grid-cols-2 sm:grid-cols-3 md:grid-cols-4 xl:grid-cols-5 sm:gap-3.5'
        : 'grid-cols-2 sm:grid-cols-3 lg:grid-cols-4 sm:gap-4'"
      :aria-busy="loading || loadingMore"
    >
      <template v-if="loading && !refreshing">
        <div
          v-for="n in filters.size"
          :key="n"
          class="rounded-2xl bg-slate-200/80 animate-pulse"
          :class="compact ? 'aspect-[4/5]' : 'aspect-[3/4]'"
        ></div>
      </template>

      <template v-else>
        <article
          v-for="(m, index) in members"
          :key="m.id"
          class="group relative flex flex-col min-w-0 rounded-2xl bg-cream border border-line/85 overflow-hidden shadow-[0_6px_20px_-14px_rgba(32,24,18,0.22)] hover:shadow-[0_14px_30px_-16px_rgba(19,90,75,0.28)] hover:border-jade/40 active:scale-[0.985] transition"
        >
          <!-- Photo Area (Clickable to open profile modal) -->
          <div
            @click="openMemberFromGrid(m.id)"
            class="relative overflow-hidden bg-slate-200 cursor-pointer"
            :class="compact ? 'aspect-square' : 'aspect-[4/5]'"
          >
            <MemberPhoto
              :src="m.avatarUrl"
              :media-type="m.primaryMediaType"
              :name="m.nickname"
              :eager="index < 6"
              thumbnail
              show-badge
              class="w-full h-full text-3xl group-hover:scale-[1.04] transition-transform duration-500"
            />
            <div class="absolute inset-0 bg-gradient-to-t from-slate-950/85 via-slate-950/10 to-black/15"></div>

            <!-- Top-left: Online Indicator & Activity Recency + VIP/Boost -->
            <div class="absolute top-2 left-2 flex flex-wrap items-center gap-1 max-w-[74%]">
              <span
                v-if="m.online || m.lastOnlineAt"
                class="inline-flex items-center gap-1 rounded-full px-2 py-0.5 text-[10px] font-semibold backdrop-blur-md"
                :class="m.online ? 'bg-pine/80 text-white shadow-sm' : 'bg-black/45 text-white/90'"
              >
                <span
                  class="w-1.5 h-1.5 rounded-full shrink-0"
                  :class="m.online ? 'bg-emerald-300 animate-pulse' : 'bg-slate-300'"
                ></span>
                <span class="truncate">{{ formatRelativeActivity(m.lastOnlineAt, m.online, ui.t) }}</span>
              </span>
              <span
                v-if="m.isBoosted"
                class="inline-flex items-center gap-0.5 rounded-full px-1.5 py-0.5 text-[10px] font-bold bg-purple-600/90 text-white backdrop-blur-md shadow-sm"
              >
                <Zap class="w-2.5 h-2.5 fill-current" />{{ ui.t.boost }}
              </span>
              <span
                v-else-if="m.isVip"
                class="inline-flex items-center gap-0.5 rounded-full px-1.5 py-0.5 text-[10px] font-bold bg-gradient-to-r from-amber-300 to-yellow-200 text-amber-950 shadow-sm"
              >
                <Crown class="w-2.5 h-2.5" />VIP
              </span>
            </div>

            <!-- Top-right: Photo Count & Voice Intro -->
            <div class="absolute top-2 right-2 flex flex-col items-end gap-1">
              <span
                v-if="(m.photos || []).length > 1"
                class="inline-flex items-center gap-1 rounded-full bg-black/45 backdrop-blur-md px-2 py-0.5 text-[10px] font-semibold text-white/95"
              >
                <Camera class="w-2.5 h-2.5" />{{ m.photos.length }}
              </span>
              <button
                v-if="m.voiceIntroUrl || m.voiceIntroText"
                type="button"
                @click.stop="playCardVoice(m)"
                :aria-label="ui.t.voiceCard + ' ' + m.nickname"
                class="inline-flex items-center gap-1 rounded-full bg-black/50 hover:bg-jade backdrop-blur-md px-2 py-0.5 text-[10px] font-semibold text-white transition"
              >
                <Volume2 class="w-3 h-3" />{{ m.voiceDurationSec }}s
              </button>
            </div>

            <!-- Bottom Photo Overlay: Name, Age, Verified Tick, Location -->
            <div class="absolute inset-x-0 bottom-0 p-2.5 sm:p-3 text-white">
              <h2 class="flex items-center gap-1.5 leading-tight" :class="compact ? 'text-base sm:text-lg' : 'text-lg sm:text-2xl'">
                <span class="letter-name truncate">{{ m.nickname }}</span>
                <span class="font-hoian-serif text-white/90 shrink-0" :class="compact ? 'text-sm' : 'text-sm sm:text-lg'">{{ m.age }}</span>
                <BadgeCheck
                  v-if="m.isFaceVerified"
                  :title="ui.t.verifiedBlue"
                  class="w-4 h-4 fill-sky-500 text-white shrink-0"
                />
              </h2>
              <div class="flex items-center gap-1 text-[11px] text-white/85 mt-0.5">
                <MapPin class="w-3 h-3 shrink-0 text-[#e1eedf]" />
                <span class="truncate">{{ [cityLabel(m.city, ui.t), m.district].filter(Boolean).join(' · ') }}</span>
                <span v-if="auth.user?.nearbyUntil && m.distanceKm" class="ml-auto shrink-0 font-bold text-white">
                  {{ distanceLabel(m.distanceKm) }}
                </span>
              </div>
            </div>
          </div>

          <!-- Compact Profile Specs & Bio Snippet -->
          <div
            @click="openMemberFromGrid(m.id)"
            class="px-2.5 pt-2 pb-1 flex-1 cursor-pointer space-y-1"
          >
            <div class="flex items-center justify-between gap-1.5 text-[11px] text-muted font-medium">
              <span class="truncate">
                {{ [m.heightCm ? m.heightCm + 'cm' : '', m.weightKg ? m.weightKg + 'kg' : '', m.occupation].filter(Boolean).join(' · ') || identityLabel(m.identityTag) }}
              </span>
              <span
                v-if="(m.languages || []).length"
                class="uppercase rounded-md bg-linen/90 px-1.5 py-0.5 text-[10px] font-semibold tracking-wide text-muted shrink-0"
              >
                {{ (m.languages || []).slice(0, 2).join('/') }}
              </span>
            </div>
            <p v-if="!compact" class="text-xs text-ink/80 line-clamp-1">
              {{ m.bio || m.occupation || cityLabel(m.city, ui.t) }}
            </p>
          </div>

          <!-- Clean Pill Quick-Action Bar -->
          <div class="flex items-center gap-1.5 px-2 pt-1.5 pb-2 text-xs font-bold">
            <button
              type="button"
              :disabled="busyCardIds.has(m.id)"
              @click="quickReact(m, 'interest')"
              class="h-9 shrink-0 rounded-xl border flex items-center justify-center gap-1 transition active:scale-95"
              :class="[
                compact ? 'w-9' : 'w-9 sm:w-auto sm:px-2.5',
                m.isInterested
                  ? 'border-rose-200 bg-rose-50 text-rose-600'
                  : 'border-line/70 bg-paper/75 text-muted hover:border-rose-200 hover:bg-rose-50/80 hover:text-rose-600'
              ]"
              :title="m.isInterested ? ui.t.hearted : ui.t.sendHeart"
              :aria-label="m.isInterested ? ui.t.hearted : ui.t.sendHeart"
            >
              <Heart class="w-4 h-4 shrink-0" :class="m.isInterested ? 'fill-current' : ''" />
              <span v-if="!compact" class="hidden sm:inline text-[11px]">{{ m.isInterested ? ui.t.hearted : ui.t.sendHeart }}</span>
            </button>

            <button
              type="button"
              :disabled="busyCardIds.has(m.id)"
              @click="quickReact(m, 'favorite')"
              class="h-9 shrink-0 rounded-xl border flex items-center justify-center gap-1 transition active:scale-95"
              :class="[
                compact ? 'w-9' : 'w-9 sm:w-auto sm:px-2.5',
                m.isFavorited
                  ? 'border-amber-200 bg-amber-50 text-amber-600'
                  : 'border-line/70 bg-paper/75 text-muted hover:border-amber-200 hover:bg-amber-50/80 hover:text-amber-600'
              ]"
              :title="m.isFavorited ? ui.t.favorited : ui.t.favorite"
              :aria-label="m.isFavorited ? ui.t.favorited : ui.t.favorite"
            >
              <Star class="w-4 h-4 shrink-0" :class="m.isFavorited ? 'fill-current' : ''" />
              <span v-if="!compact" class="hidden sm:inline text-[11px]">{{ m.isFavorited ? ui.t.favorited : ui.t.favorite }}</span>
            </button>

            <button
              type="button"
              @click="openMemberFromGrid(m.id, true)"
              class="h-9 flex-1 min-w-0 px-2.5 rounded-xl bg-jade/10 text-jade hover:bg-jade hover:text-white active:bg-pine active:text-white flex items-center justify-center gap-1.5 transition active:scale-[0.98]"
              :aria-label="ui.t.messageNow + ' ' + m.nickname"
            >
              <MessageCircle class="w-4 h-4 shrink-0" />
              <span class="truncate text-[11px]">{{ ui.t.messageNow }}</span>
            </button>
          </div>
        </article>
      </template>
    </div>

    <div v-if="mobile && !loadError && !loading && members.length"
      class="browse-more flex min-h-14 items-center justify-center gap-3 pb-1 text-sm text-muted" aria-live="polite">
      <span v-if="loadingMore" role="status" class="inline-flex items-center gap-2 text-jade">
        <LoaderCircle class="h-5 w-5 animate-spin" />{{ ui.t.loadingMoreMembers }}
      </span>
      <button v-else-if="moreFailed" type="button" @click="loadMore" class="letter-secondary gap-2 px-4 text-jade">
        <RefreshCw class="h-4 w-4" />{{ ui.t.loadMoreFailed }}
      </button>
      <button v-else-if="hasNext" ref="moreAnchor" type="button" @click="loadMore" class="letter-action px-4 text-jade">
        {{ ui.t.loadMoreMembers }}
      </button>
      <template v-else>
        <span class="text-xs">{{ ui.t.noMoreMembers }}</span>
        <button type="button" @click="scrollToTop" class="letter-action px-2 text-xs text-jade">
          <ArrowUp class="h-4 w-4" />{{ ui.t.backToTop }}
        </button>
      </template>
    </div>

    <nav
      v-if="!mobile && !loadError && totalPages > 1"
      :aria-label="ui.t.browsePagination"
      class="grid grid-cols-[1fr_auto_1fr] items-center gap-3 rounded-2xl border border-line bg-cream px-3.5 py-3 text-sm"
    >
      <div class="flex items-center gap-1.5 justify-self-start">
        <button
          type="button"
          :disabled="loading || !hasPrev"
          @click="goFirstPage"
          class="pg-btn"
        >
          <ChevronsLeft class="w-4 h-4" />
          {{ ui.t.firstPage }}
        </button>
        <button
          type="button"
          :disabled="loading || !hasPrev"
          @click="goPage(pageNumber - 1)"
          class="pg-btn"
        >
          <ChevronLeft class="w-4 h-4" />
          {{ ui.t.prevPage }}
        </button>
      </div>

      <div class="flex items-center gap-1.5">
        <template v-for="(number, index) in visiblePages" :key="number ?? 'gap-' + index">
          <span v-if="number === null" aria-hidden="true" class="px-1 text-muted">…</span>
          <button
            v-else
            type="button"
            :aria-current="number === pageNumber ? 'page' : undefined"
            :aria-label="[ui.t.pagePrefix, number, ui.t.pageSuffix].join(' ').trim()"
            :disabled="loading || number === pageNumber"
            @click="goPage(number)"
            class="h-8 min-w-8 rounded-lg border px-2 text-xs font-bold tabular-nums transition"
            :class="number === pageNumber
              ? 'border-jade bg-jade text-white'
              : 'border-line bg-paper text-ink hover:border-jade hover:text-jade'"
          >
            {{ number }}
          </button>
        </template>
      </div>

      <button
        type="button"
        :disabled="loading || !hasNext"
        @click="goPage(pageNumber + 1)"
        class="pg-btn pg-btn-primary justify-self-end"
      >
        {{ ui.t.nextPage }}
        <ChevronRight class="w-4 h-4" />
      </button>
    </nav>
    </template>
  </section>
</template>

<style scoped>
:global(html:has(.browse-surface)) { overscroll-behavior-y: contain; }
.tf-select {
  @apply h-9 rounded-xl border border-line bg-paper px-2.5 text-xs sm:text-sm font-semibold text-ink hover:border-jade/50 focus:border-jade focus:outline-none focus:ring-2 focus:ring-jade/15 transition;
}
.tf-range {
  @apply h-9 inline-flex items-center gap-1.5 rounded-xl border border-line bg-paper px-2.5 text-xs sm:text-sm transition focus-within:border-jade focus-within:ring-2 focus-within:ring-jade/15;
}
.tf-pill {
  @apply h-9 px-3 rounded-xl border border-line bg-paper text-xs sm:text-sm font-semibold text-ink inline-flex items-center justify-center gap-1.5 hover:border-jade/50 hover:bg-cream active:scale-[0.98] transition;
}
.pg-btn {
  @apply inline-flex items-center gap-1 min-h-[38px] sm:min-h-0 sm:h-8 px-3 rounded-xl sm:rounded-lg border border-line bg-cream text-xs font-bold text-ink hover:border-jade hover:bg-paper active:scale-95 disabled:opacity-40 transition;
}
.pg-btn-primary {
  @apply border-line bg-mint text-jade hover:bg-jade hover:text-white hover:border-jade;
}
</style>
