import { defineStore } from 'pinia';
import { ref, computed } from 'vue';
import { messages } from '@/i18n/messages';
import http from '@/api/http';

const SUPPORTED_LANGS = ['zh', 'en', 'vi', 'ko'];
const COUNTRY_CODE_TO_HOMETOWN = {
  CN: '中国',
  TW: '中国',
  HK: '中国',
  MO: '中国',
  VN: '越南',
  KR: '韩国',
  JP: '日本',
  SG: '新加坡',
  MY: '马来西亚',
  US: '美国',
  GB: '英国',
  AU: '澳大利亚',
  CA: '加拿大',
  TH: '泰国',
  FR: '法国',
  DE: '德国'
};

export const useUiStore = defineStore('ui', () => {
  const savedTheme = localStorage.getItem('vf_theme');
  const theme = ref(['dark', 'system'].includes(savedTheme) ? savedTheme : 'light');
  function setTheme(value) {
    if (!['light', 'dark', 'system'].includes(value)) return;
    theme.value = value;
    localStorage.setItem('vf_theme', value);
  }

  const savedLang = localStorage.getItem('vf_lang');
  const lang = ref(SUPPORTED_LANGS.includes(savedLang) ? savedLang : 'zh');
  const detectedCountryCode = ref(localStorage.getItem('vf_detected_country') || '');
  const langSource = ref(localStorage.getItem('vf_lang_manual') === '1' ? 'manual' : 'default');
  const paywallOpen = ref(false);
  const paywallReason = ref('');
  const authPromptOpen = ref(false);
  const authPromptReason = ref('');
  const authPromptRedirect = ref('');
  const activeMemberModalId = ref(null);
  const memberModalList = ref([]);
  const browseStripMembers = ref([]);
  const memberReactionSync = ref(null);
  const toast = ref(null);
  let toastTimer = null;
  let currentAudio = null;
  const playingVoice = ref(null);

  const t = computed(() => messages[lang.value] || messages.zh);
  const suggestedHometownCountry = computed(() => COUNTRY_CODE_TO_HOMETOWN[detectedCountryCode.value] || '中国');

  function applyDocumentLocale(nextLang) {
    const htmlLang = nextLang === 'zh' ? 'zh-CN' : nextLang;
    document.documentElement.lang = htmlLang;
    const dict = messages[nextLang] || messages.zh;
    if (dict.brandTitle) document.title = dict.brandTitle;
  }

  applyDocumentLocale(lang.value);

  const activeMemberIndex = computed(() => {
    if (!activeMemberModalId.value || !memberModalList.value.length) return -1;
    return memberModalList.value.indexOf(activeMemberModalId.value);
  });

  const hasPrevMember = computed(() => activeMemberIndex.value > 0);
  const hasNextMember = computed(
    () => activeMemberIndex.value >= 0 && activeMemberIndex.value < memberModalList.value.length - 1
  );

  function setLang(newLang, manual = true) {
    if (!SUPPORTED_LANGS.includes(newLang)) return;
    lang.value = newLang;
    localStorage.setItem('vf_lang', newLang);
    if (manual) {
      localStorage.setItem('vf_lang_manual', '1');
      langSource.value = 'manual';
    }
    applyDocumentLocale(newLang);
  }

  async function initLocaleByIp() {
    if (localStorage.getItem('vf_lang_manual') === '1') {
      applyDocumentLocale(lang.value);
      return;
    }
    try {
      const res = await http.get('/locale/detect');
      if (res?.countryCode) {
        detectedCountryCode.value = res.countryCode;
        localStorage.setItem('vf_detected_country', res.countryCode);
      }
      if (res?.lang && SUPPORTED_LANGS.includes(res.lang) && localStorage.getItem('vf_lang_manual') !== '1') {
        langSource.value = res.source || 'ip_geolocation';
        setLang(res.lang, false);
      }
    } catch {
      const browserLang = (navigator.language || '').toLowerCase();
      const guessed = browserLang.startsWith('vi') ? 'vi'
        : browserLang.startsWith('ko') ? 'ko'
          : browserLang.startsWith('zh') ? 'zh' : 'en';
      if (localStorage.getItem('vf_lang_manual') !== '1') {
        setLang(guessed, false);
      }
    }
  }

  function openPaywall(reason = '') {
    paywallReason.value = reason;
    paywallOpen.value = true;
  }

  function closePaywall() {
    paywallOpen.value = false;
    paywallReason.value = '';
  }

  function openAuthPrompt(reason = '', redirect = '') {
    authPromptReason.value = reason;
    authPromptRedirect.value = redirect;
    authPromptOpen.value = true;
  }

  function closeAuthPrompt() {
    authPromptOpen.value = false;
    authPromptReason.value = '';
    authPromptRedirect.value = '';
  }

  function openMemberDetail(memberId, orderedIds = null) {
    if (!memberId) return;
    if (Array.isArray(orderedIds) && orderedIds.length) {
      memberModalList.value = orderedIds;
    } else if (!memberModalList.value.includes(memberId)) {
      memberModalList.value = [];
    }
    activeMemberModalId.value = memberId;
  }

  function stepMemberDetail(delta) {
    const idx = activeMemberIndex.value;
    if (idx < 0) return;
    const nextIdx = idx + delta;
    if (nextIdx >= 0 && nextIdx < memberModalList.value.length) {
      activeMemberModalId.value = memberModalList.value[nextIdx];
    }
  }

  function closeMemberDetail() {
    activeMemberModalId.value = null;
    memberModalList.value = [];
  }

  function setBrowseStrip(list) {
    if (!Array.isArray(list)) return;
    browseStripMembers.value = list
      .filter((m) => m && m.id && !m.isLockedBlur)
      .map((m) => ({
        id: m.id,
        username: m.username,
        nickname: m.nickname,
        age: m.age,
        city: m.city,
        online: Boolean(m.online),
        avatarUrl: m.avatarUrl || m.photos?.[0]?.url || '',
        primaryMediaType: m.primaryMediaType || m.photos?.[0]?.mediaType || 'IMAGE',
        posterUrl: m.photos?.[0]?.posterUrl || null,
        isFaceVerified: Boolean(m.isFaceVerified)
      }));
  }

  function syncMemberReaction(memberId, patch) {
    memberReactionSync.value = { memberId, ...patch, ts: Date.now() };
  }

  function notify(text, type = 'info') {
    toast.value = { text, type };
    if (toastTimer) clearTimeout(toastTimer);
    toastTimer = setTimeout(() => {
      toast.value = null;
    }, 4000);
  }

  function stopVoice() {
    playingVoice.value = null;
    if (currentAudio) {
      currentAudio.pause();
      currentAudio = null;
    }
    if ('speechSynthesis' in window) {
      window.speechSynthesis.cancel();
    }
  }

  function playVoice(voiceIntroUrl, voiceIntroText, langHint = 'vi-VN') {
    stopVoice();
    const playback = Symbol('voice');
    playingVoice.value = playback;
    function finish() {
      if (playingVoice.value !== playback) return;
      playingVoice.value = null;
      currentAudio = null;
    }

    // 1. Prioritize real binary recorded audio uploaded via MediaRecorder
    if (voiceIntroUrl) {
      currentAudio = new Audio(voiceIntroUrl);
      currentAudio.onended = finish;
      currentAudio.play().catch(() => {
        if (playingVoice.value !== playback) return;
        finish();
        notify('音频播放被浏览器拦截，请点击页面后重试', 'error');
      });
      return playback;
    }

    // 2. Fallback to speech synthesis for seeded demo profiles
    if (voiceIntroText && 'speechSynthesis' in window) {
      const utter = new SpeechSynthesisUtterance(voiceIntroText);
      utter.lang = /[가-힣]/.test(voiceIntroText)
        ? 'ko-KR'
        : /[a-zA-Z]{4,}/.test(voiceIntroText) && !/[ăâđêôơư]/i.test(voiceIntroText)
          ? 'en-US'
          : langHint;
      utter.rate = 0.98;
      utter.onend = utter.onerror = finish;
      window.speechSynthesis.speak(utter);
      return playback;
    }
    finish();
  }

  // Backward alias
  function playVoiceSpeech(text, langHint = 'vi-VN') {
    playVoice(null, text, langHint);
  }

  return {
    theme, setTheme,
    lang,
    detectedCountryCode,
    suggestedHometownCountry,
    langSource,
    t,
    paywallOpen,
    paywallReason,
    authPromptOpen,
    authPromptReason,
    authPromptRedirect,
    activeMemberModalId,
    memberModalList,
    browseStripMembers,
    activeMemberIndex,
    hasPrevMember,
    hasNextMember,
    memberReactionSync,
    toast,
    setLang,
    initLocaleByIp,
    openPaywall,
    closePaywall,
    openAuthPrompt,
    closeAuthPrompt,
    openMemberDetail,
    stepMemberDetail,
    closeMemberDetail,
    setBrowseStrip,
    syncMemberReaction,
    notify,
    playVoice,
    playingVoice,
    stopVoice,
    playVoiceSpeech
  };
});
