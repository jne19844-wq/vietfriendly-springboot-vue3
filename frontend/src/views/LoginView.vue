<script setup>
import { ref, computed, watch, onMounted, onUnmounted } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import http from '@/api/http';
import {
  ArrowLeft,
  ArrowRight,
  ChevronDown,
  Eye,
  EyeOff,
  MapPin,
  ShieldCheck,
  Camera,
  Upload,
  X,
  AlertCircle
} from 'lucide-vue-next';
import SocialLoginButtons from '@/components/SocialLoginButtons.vue';
import BrandMark from '@/components/BrandMark.vue';
import { HOMETOWN_COUNTRIES } from '@/constants/countries';
import riverScene from '@/assets/riverside.svg';

const route = useRoute();
const router = useRouter();
const auth = useAuthStore();
const ui = useUiStore();

const showPassword = ref(false);
const showRegPassword = ref(false);
const mode = ref(route.query.mode === 'register' ? 'register' : 'login');
const loading = ref(false);
const pending = ref(null);
const socialError = ref('');
const authorizing = ref(false);

const LANG_OPTIONS = [
  { code: 'zh', label: '中文' },
  { code: 'en', label: 'EN' },
  { code: 'vi', label: 'VI' },
  { code: 'ko', label: 'KO' }
];

watch(() => route.query.mode, (m) => {
  if (m === 'register' || m === 'login') mode.value = m;
});

function getSafeRedirect(fallback = '/browse') {
  const raw = typeof route.query.redirect === 'string' ? route.query.redirect : '';
  return raw.startsWith('/') && !raw.startsWith('//') && !raw.includes('\\') ? raw : fallback;
}

const loginForm = ref({
  email: '',
  password: ''
});

const regForm = ref({
  email: '',
  password: '',
  username: '',
  nickname: '',
  birthDate: '1996-05-20',
  gender: 'MALE',
  seeking: 'FEMALE',
  seekingCity: 'ALL',
  identityTag: 'TRAVELER',
  city: 'Ho Chi Minh City',
  hometownCity: '中国',
  bio: ''
});
const seekingTouched = ref(false);

// Cross-browser 3-part birthday selector (prevents iOS Safari native date input overflow)
const nowYear = new Date().getFullYear();
const birthYears = Array.from({ length: 63 }, (_, i) => nowYear - 18 - i);
const birthMonths = Array.from({ length: 12 }, (_, i) => i + 1);

const birthYear = ref('1996');
const birthMonth = ref('5');
const birthDay = ref('20');

const birthDays = computed(() => {
  const y = Number(birthYear.value) || 2000;
  const m = Number(birthMonth.value) || 1;
  const count = new Date(y, m, 0).getDate();
  return Array.from({ length: count }, (_, i) => i + 1);
});

watch([birthYear, birthMonth, birthDay], ([y, m, d]) => {
  if (!y || !m || !d) {
    regForm.value.birthDate = '';
    return;
  }
  const maxDay = new Date(Number(y), Number(m), 0).getDate();
  const clamped = Math.min(Number(d), maxDay);
  if (String(clamped) !== String(d)) {
    birthDay.value = String(clamped);
    return;
  }
  regForm.value.birthDate = `${y}-${String(m).padStart(2, '0')}-${String(clamped).padStart(2, '0')}`;
});

function syncBirthPartsFromString(dateStr) {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(dateStr || '');
  if (!match) {
    birthYear.value = '';
    birthMonth.value = '';
    birthDay.value = '';
    return;
  }
  birthYear.value = String(Number(match[1]));
  birthMonth.value = String(Number(match[2]));
  birthDay.value = String(Number(match[3]));
}

// Localized option labels matching ui.lang so UI language is always 100% consistent
const copy = computed(() => {
  const lang = ui.lang;
  if (lang === 'en') {
    return {
      usernamePlaceholder: 'e.g. jason_hcmc',
      nicknamePlaceholder: 'e.g. Jason',
      emailPlaceholder: 'you@example.com',
      passwordPlaceholder: 'At least 6 characters',
      yearPlaceholder: 'Year',
      monthPlaceholder: 'Month',
      dayPlaceholder: 'Day',
      yearUnit: '',
      monthUnit: '',
      dayUnit: '',
      genderMale: 'Male',
      genderFemale: 'Female',
      identityTraveler: 'Traveler',
      identityExpat: 'Expat in VN',
      identityVietKieu: 'Viet Kieu',
      identityLocal: 'Vietnam Local',
      seekingFemale: 'Women',
      seekingMale: 'Men',
      seekingAll: 'Everyone',
      allVietnam: 'All Vietnam',
      hometownHint: 'Used for natural chat translation',
      skipPhotoMsg: 'No photo added yet — adding one greatly boosts replies!',
      skipPhotoBtn: 'Skip for now',
      invalidFormat: 'Please select a JPG / PNG / WebP image or MP4 / WebM / MOV video',
      videoTooLarge: 'Video must be 30 MB or smaller',
      photoTooLarge: 'Photo must be 8 MB or smaller',
      needBirthDate: 'Please select your complete birthday (18+)',
      photoRecommendToast: 'We recommend adding a clear photo or short video as your first display!',
      welcomeBack: 'Welcome back, ',
      loginFail: 'Sign in failed',
      regSuccessMedia: 'Account created and your primary media is live!',
      regSuccessNoMedia: 'Account created! Add a photo in Profile later to boost replies.',
      regFail: 'Registration failed',
      sectionAccount: 'Account',
      sectionProfile: 'Profile & Preferences'
    };
  }
  if (lang === 'vi') {
    return {
      usernamePlaceholder: 'VD: jason_hcmc',
      nicknamePlaceholder: 'VD: Jason',
      emailPlaceholder: 'you@example.com',
      passwordPlaceholder: 'Ít nhất 6 ký tự',
      yearPlaceholder: 'Năm',
      monthPlaceholder: 'Tháng',
      dayPlaceholder: 'Ngày',
      yearUnit: '',
      monthUnit: '',
      dayUnit: '',
      genderMale: 'Nam',
      genderFemale: 'Nữ',
      identityTraveler: 'Du lịch / Công tác',
      identityExpat: 'Sống tại VN',
      identityVietKieu: 'Việt kiều',
      identityLocal: 'Người Việt Nam',
      seekingFemale: 'Tìm nữ',
      seekingMale: 'Tìm nam',
      seekingAll: 'Tất cả',
      allVietnam: 'Toàn Việt Nam',
      hometownHint: 'Dùng để tối ưu dịch khẩu ngữ',
      skipPhotoMsg: 'Bạn chưa thêm ảnh — ảnh rõ mặt giúp tăng tỷ lệ phản hồi!',
      skipPhotoBtn: 'Bỏ qua tạm thời',
      invalidFormat: 'Vui lòng chọn ảnh JPG / PNG / WebP hoặc video MP4 / WebM / MOV',
      videoTooLarge: 'Video không được vượt quá 30 MB',
      photoTooLarge: 'Ảnh không được vượt quá 8 MB',
      needBirthDate: 'Vui lòng chọn đầy đủ ngày sinh (18+)',
      photoRecommendToast: 'Nên tải lên một ảnh hoặc video rõ mặt làm ảnh chính!',
      welcomeBack: 'Chào mừng trở lại, ',
      loginFail: 'Đăng nhập thất bại',
      regSuccessMedia: 'Tạo tài khoản và tải ảnh chính thành công!',
      regSuccessNoMedia: 'Tạo tài khoản thành công! Hãy thêm ảnh trong Hồ sơ sau nhé.',
      regFail: 'Đăng ký thất bại',
      sectionAccount: 'Thông tin tài khoản',
      sectionProfile: 'Hồ sơ & Mong muốn'
    };
  }
  if (lang === 'ko') {
    return {
      usernamePlaceholder: '예: jason_hcmc',
      nicknamePlaceholder: '예: Jason',
      emailPlaceholder: 'you@example.com',
      passwordPlaceholder: '6자 이상 입력',
      yearPlaceholder: '년',
      monthPlaceholder: '월',
      dayPlaceholder: '일',
      yearUnit: '년',
      monthUnit: '월',
      dayUnit: '일',
      genderMale: '남성',
      genderFemale: '여성',
      identityTraveler: '베트남 여행/출장',
      identityExpat: '베트남 거주',
      identityVietKieu: '해외 교포',
      identityLocal: '베트남 현지',
      seekingFemale: '여성',
      seekingMale: '남성',
      seekingAll: '성별 무관',
      allVietnam: '베트남 전체',
      hometownHint: '구어체 번역에 활용돼요',
      skipPhotoMsg: '아직 사진이 없어요. 사진을 올리면 답장률이 높아져요!',
      skipPhotoBtn: '나중에 올리기',
      invalidFormat: 'JPG / PNG / WebP 사진 또는 MP4 / WebM / MOV 영상만 업로드할 수 있어요',
      videoTooLarge: '동영상은 30MB 이하만 가능해요',
      photoTooLarge: '사진은 8MB 이하만 가능해요',
      needBirthDate: '생년월일을 모두 선택해 주세요 (만 18세 이상)',
      photoRecommendToast: '대표 프로필로 선명한 사진이나 영상을 올려보세요!',
      welcomeBack: '다시 오신 걸 환영해요, ',
      loginFail: '로그인에 실패했어요',
      regSuccessMedia: '가입이 완료되고 대표 프로필이 등록됐어요!',
      regSuccessNoMedia: '가입이 완료됐어요! 프로필에서 사진을 추가해 보세요.',
      regFail: '회원가입에 실패했어요',
      sectionAccount: '계정 정보',
      sectionProfile: '프로필 · 희망 조건'
    };
  }
  return {
    usernamePlaceholder: '如 jason_hcmc',
    nicknamePlaceholder: '如 Jason',
    emailPlaceholder: 'name@example.com',
    passwordPlaceholder: '至少 6 位字符',
    yearPlaceholder: '年',
    monthPlaceholder: '月',
    dayPlaceholder: '日',
    yearUnit: '年',
    monthUnit: '月',
    dayUnit: '日',
    genderMale: '男生',
    genderFemale: '女生',
    identityTraveler: '赴越差旅',
    identityExpat: '常驻外派',
    identityVietKieu: '海外越侨',
    identityLocal: '越南本地',
    seekingFemale: '想找女生',
    seekingMale: '想找男生',
    seekingAll: '男女不限',
    allVietnam: '越南全部城市',
    hometownHint: '用于聊天口语翻译适配',
    skipPhotoMsg: '还没有上传本人照片，上传后更容易收到回复',
    skipPhotoBtn: '先跳过继续',
    invalidFormat: '仅支持 JPG / PNG / WebP 照片或 MP4 / WebM / MOV 视频',
    videoTooLarge: '单个视频不能超过 30 MB',
    photoTooLarge: '单张照片不能超过 8 MB',
    needBirthDate: '请完整选择出生年月日（需满 18 岁）',
    photoRecommendToast: '建议先上传一张清晰的本人照片或短视频作为第一展示',
    welcomeBack: '欢迎回来，',
    loginFail: '登录失败',
    regSuccessMedia: '注册成功，你的第一展示已上传上线！',
    regSuccessNoMedia: '注册成功！建议稍后前往「我的」上传本人照片以提升回复率。',
    regFail: '注册失败',
    sectionAccount: '账号信息',
    sectionProfile: '个人资料与交友偏好'
  };
});

function formatCountryLabel(country) {
  const raw = country.label || country.value;
  if (ui.lang === 'zh') {
    return raw.replace(/\s*\([^)]*\)\s*$/, '');
  }
  const flag = raw.split(' ')[0] || '';
  const enMatch = /\(([^)]+)\)/.exec(raw);
  return enMatch ? `${flag} ${enMatch[1]}` : raw;
}

function onOwnGenderChange(nextGender) {
  regForm.value.gender = nextGender;
  if (!seekingTouched.value) {
    regForm.value.seeking = nextGender === 'FEMALE' ? 'MALE' : 'FEMALE';
  }
}

const regMediaInput = ref(null);
const regMediaFile = ref(null);
const regMediaPreviewUrl = ref('');
const regMediaIsVideo = ref(false);
const photoPromptVisible = ref(false);

const ALLOWED_IMAGE_MIME = new Set(['image/jpeg', 'image/png', 'image/webp']);
const ALLOWED_VIDEO_MIME = new Set(['video/mp4', 'video/webm', 'video/quicktime']);

function clearRegMedia() {
  if (regMediaPreviewUrl.value) {
    URL.revokeObjectURL(regMediaPreviewUrl.value);
  }
  regMediaPreviewUrl.value = '';
  regMediaFile.value = null;
  regMediaIsVideo.value = false;
  if (regMediaInput.value) regMediaInput.value.value = '';
}

function onRegMediaSelected(event) {
  const file = event.target.files?.[0];
  if (!file) return;
  const mime = (file.type || '').toLowerCase();
  const name = file.name || '';
  const isImage = ALLOWED_IMAGE_MIME.has(mime) || /\.(jpe?g|png|webp)$/i.test(name);
  const isVideo = ALLOWED_VIDEO_MIME.has(mime) || /\.(mp4|webm|mov|m4v)$/i.test(name);

  if (!isImage && !isVideo) {
    ui.notify(copy.value.invalidFormat, 'error');
    if (regMediaInput.value) regMediaInput.value.value = '';
    return;
  }

  const maxBytes = isVideo ? 30 * 1024 * 1024 : 8 * 1024 * 1024;
  if (file.size > maxBytes) {
    ui.notify(isVideo ? copy.value.videoTooLarge : copy.value.photoTooLarge, 'error');
    if (regMediaInput.value) regMediaInput.value.value = '';
    return;
  }

  clearRegMedia();
  regMediaFile.value = file;
  regMediaIsVideo.value = isVideo;
  regMediaPreviewUrl.value = URL.createObjectURL(file);
  photoPromptVisible.value = false;
}

onUnmounted(clearRegMedia);

function leaveSocial() {
  pending.value = null;
  mode.value = 'login';
  loginForm.value = { email: '', password: '' };
  socialError.value = '';
}

onMounted(async () => {
  const hash = new URLSearchParams(route.hash.slice(1));
  if (!hash.has('social') && !hash.has('social-error')) return;
  authorizing.value = true;
  loading.value = true;
  try {
    const info = JSON.parse(sessionStorage.getItem('vf_social_login') || 'null');
    sessionStorage.removeItem('vf_social_login');
    await router.replace({ path: '/login', query: info?.redirect ? { redirect: info.redirect } : {} });
    const error = hash.get('social-error');
    if (error || !info?.proof) {
      socialError.value = error === 'cancelled' ? ui.t.socialCancelled : error === 'failed' ? ui.t.socialFailed : ui.t.socialExpired;
      return;
    }
    const result = await auth.exchangeSocial({ ticket: hash.get('social'), proof: info.proof });
    if (!result) return;
    if (!result.pendingToken) {
      await router.replace(getSafeRedirect());
      return;
    }
    pending.value = result;
    if (result.action === 'link') {
      mode.value = 'login';
      loginForm.value.email = result.email;
    } else {
      mode.value = 'register';
      regForm.value.nickname = (result.name || '').slice(0, 32);
      regForm.value.birthDate = '';
      syncBirthPartsFromString('');
    }
  } catch (err) {
    socialError.value = err.code === 'SOCIAL_EXPIRED' ? ui.t.socialExpired : err.message || ui.t.socialFailed;
  } finally {
    authorizing.value = false;
    loading.value = false;
  }
});

function submitError(err, fallback) {
  if (err.code === 'SOCIAL_EXPIRED') {
    leaveSocial();
    socialError.value = ui.t.socialExpired;
  } else {
    ui.notify(err.message || fallback, 'error');
  }
}

async function submitLogin() {
  if (loading.value) return;
  loading.value = true;
  try {
    const signedIn = pending.value
      ? await auth.linkSocial({ pendingToken: pending.value.pendingToken, password: loginForm.value.password })
      : await auth.login(loginForm.value.email, loginForm.value.password);
    if (!signedIn) return;
    ui.notify(`${copy.value.welcomeBack}${auth.user.nickname}！`, 'success');
    router.push(auth.isAdmin ? '/admin' : getSafeRedirect('/browse'));
  } catch (err) {
    submitError(err, copy.value.loginFail);
  } finally {
    loading.value = false;
  }
}

async function submitRegister(allowSkipPhoto = false) {
  if (loading.value) return;
  if (!regForm.value.birthDate) {
    ui.notify(copy.value.needBirthDate, 'error');
    return;
  }
  if (!regMediaFile.value && !allowSkipPhoto) {
    photoPromptVisible.value = true;
    ui.notify(copy.value.photoRecommendToast, 'info');
    return;
  }
  loading.value = true;
  try {
    if (pending.value) {
      const { email, password, ...profile } = regForm.value;
      if (!await auth.registerSocial({ ...profile, pendingToken: pending.value.pendingToken })) return;
    } else if (!await auth.register(regForm.value)) return;
    if (regMediaFile.value) {
      const fd = new FormData();
      fd.append('file', regMediaFile.value);
      fd.append('makePrimary', 'true');
      const endpoint = regMediaIsVideo.value ? '/media/upload-video' : '/media/upload-photo';
      try {
        const updated = await http.post(endpoint, fd);
        auth.applyOwnUser(updated);
        clearRegMedia();
        ui.notify(copy.value.regSuccessMedia, 'success');
      } catch (uploadErr) {
        ui.notify(`${uploadErr.message || '媒体上传失败，请前往个人中心重新上传'}`, 'error');
        router.push('/profile');
        return;
      }
    } else {
      ui.notify(copy.value.regSuccessNoMedia, 'success');
    }
    const redirectTarget = getSafeRedirect('');
    if (redirectTarget) {
      router.push(redirectTarget);
    } else {
      const browseQuery = {};
      if (regForm.value.seeking && regForm.value.seeking !== 'ALL') {
        browseQuery.gender = regForm.value.seeking;
      }
      if (regForm.value.seekingCity && regForm.value.seekingCity !== 'ALL') {
        browseQuery.city = regForm.value.seekingCity;
      }
      router.push({ path: '/browse', query: browseQuery });
    }
  } catch (err) {
    submitError(err, copy.value.regFail);
  } finally {
    loading.value = false;
  }
}

const fieldClass =
  'w-full min-w-0 h-11 px-3.5 rounded-xl border border-line bg-paper text-sm text-ink placeholder:text-muted/60 focus:outline-none focus:border-jade focus:bg-cream focus:ring-2 focus:ring-jade/15 transition';
const selectClass =
  'w-full min-w-0 h-11 pl-3 pr-8 rounded-xl border border-line bg-paper text-sm text-ink appearance-none focus:outline-none focus:border-jade focus:bg-cream focus:ring-2 focus:ring-jade/15 transition cursor-pointer';
const labelClass = 'block text-xs font-semibold text-ink/80 mb-1.5';
</script>

<template>
  <div class="flex items-start sm:items-center justify-center min-h-[calc(100dvh-2.5rem)] pt-[env(safe-area-inset-top)] pb-[max(5.5rem,calc(env(safe-area-inset-bottom)+4.5rem))] sm:py-4">
    <section class="grid lg:grid-cols-[1.06fr_1fr] w-full max-w-6xl rounded-2xl sm:rounded-[28px] overflow-hidden bg-cream border border-line shadow-[0_22px_70px_-30px_rgba(72,42,24,.24)]">
      <!-- Left Editorial Hero -->
      <div class="relative flex flex-col justify-between bg-linen overflow-hidden">
        <div class="px-4 pt-3.5 pb-2 sm:p-6 sm:pb-0 sm:px-10 lg:pt-10 lg:px-12">
          <div class="flex items-center justify-between gap-2">
            <BrandMark />
            <div class="inline-flex items-center rounded-full border border-line bg-cream/90 p-0.5 shadow-sm">
              <button
                v-for="item in LANG_OPTIONS"
                :key="item.code"
                type="button"
                @click="ui.setLang(item.code)"
                class="px-2 py-0.5 rounded-full text-[11px] font-bold transition"
                :class="ui.lang === item.code ? 'bg-jade text-white' : 'text-muted hover:text-ink'"
              >
                {{ item.label }}
              </button>
            </div>
          </div>

          <h1 class="mt-2.5 sm:mt-5 lg:mt-16 font-hoian-serif text-xl sm:text-4xl xl:text-[2.75rem] font-extrabold tracking-tight text-ink leading-tight">
            <em class="text-jade font-hoian-serif">Xin chào!</em>
          </h1>
          <p class="mt-1 sm:mt-3 text-xs sm:text-sm lg:text-base leading-6 sm:leading-7 text-muted">
            {{ ui.t.loginHeroSub }}
          </p>
          <div class="mt-5 hidden lg:flex gap-2 items-center text-xs font-semibold text-[#955336]">
            <MapPin class="w-4 h-4" /> {{ ui.t.hcmc }} · {{ ui.t.hanoi }} · {{ ui.t.danang }}
          </div>
        </div>
        <img
          :src="riverScene"
          alt=""
          fetchpriority="high"
          width="760"
          height="406"
          class="w-full h-[clamp(72px,14svh,132px)] object-cover object-[center_57%] sm:h-36 lg:h-auto sm:mt-2 lg:mt-9"
        />
      </div>

      <!-- Right Auth Form Panel -->
      <div class="px-4 py-5 sm:p-9 lg:p-11 flex flex-col justify-center min-w-0">
        <p v-if="authorizing" class="py-8 text-center font-bold text-jade" role="status">{{ ui.t.socialWait }}</p>

        <div v-else-if="pending" class="mb-5 space-y-2 rounded-2xl border border-jade/25 bg-mint/55 p-4">
          <button type="button" :disabled="loading" class="inline-flex items-center gap-1 text-xs font-bold text-jade hover:underline" @click="leaveSocial">
            <ArrowLeft class="h-4 w-4" /> {{ ui.t.socialBack }}
          </button>
          <p class="break-all text-sm font-bold text-ink">{{ pending.provider === 'apple' ? 'Apple' : 'Google' }} · {{ pending.email }}</p>
          <p class="text-sm text-muted">{{ pending.action === 'link' ? ui.t.socialLink : ui.t.socialJoin }}</p>
        </div>

        <!-- Tabs + Back to Home -->
        <div v-else class="flex items-center justify-between gap-2 border-b border-line mb-5">
          <div class="flex gap-5 text-sm sm:text-base font-bold">
            <button
              v-for="option in ['login', 'register']"
              :key="option"
              type="button"
              :disabled="loading"
              @click="mode = option"
              :aria-pressed="mode === option"
              class="pb-3 border-b-2 -mb-px transition-colors whitespace-nowrap"
              :class="mode === option ? 'border-jade text-jade' : 'border-transparent text-muted hover:text-ink'"
            >
              {{ option === 'login' ? ui.t.tabLogin : ui.t.tabRegister }}
            </button>
          </div>
          <router-link
            to="/browse"
            class="pb-3 inline-flex items-center gap-1 text-xs font-semibold text-muted hover:text-jade transition-colors whitespace-nowrap"
          >
            <ArrowLeft class="w-3.5 h-3.5" /> {{ ui.t.backHome }}
          </router-link>
        </div>

        <p v-if="socialError" role="alert" class="mb-4 rounded-xl border border-amber-200 bg-amber-50 px-3.5 py-2.5 text-xs font-medium text-amber-900">
          {{ socialError }}
        </p>

        <!-- Login Form -->
        <form v-if="mode === 'login' && !authorizing" @submit.prevent="submitLogin" class="space-y-4">
          <div v-if="!pending">
            <label for="login-email" :class="labelClass">{{ ui.t.emailLabel }}</label>
            <input
              id="login-email"
              v-model.trim="loginForm.email"
              type="email"
              required
              autocomplete="username"
              :placeholder="ui.t.emailPlaceholder"
              :class="fieldClass"
            />
          </div>
          <div>
            <label for="login-password" :class="labelClass">{{ ui.t.passwordLabel }}</label>
            <div class="relative">
              <input
                id="login-password"
                v-model="loginForm.password"
                :type="showPassword ? 'text' : 'password'"
                autocomplete="current-password"
                required
                :placeholder="ui.t.passwordPlaceholder"
                :class="[fieldClass, 'pr-11']"
              />
              <button
                type="button"
                :aria-label="showPassword ? 'Hide password' : 'Show password'"
                @click="showPassword = !showPassword"
                class="absolute inset-y-0 right-1 px-2.5 text-muted hover:text-ink transition-colors"
              >
                <component :is="showPassword ? EyeOff : Eye" class="w-[18px] h-[18px]" />
              </button>
            </div>
          </div>
          <button
            type="submit"
            :disabled="loading"
            class="w-full h-12 bg-jade hover:bg-pine rounded-xl text-white font-bold text-sm flex items-center justify-center gap-2 disabled:opacity-60 shadow-md shadow-jade/15 active:scale-[0.99] transition"
          >
            {{ loading ? ui.t.loggingIn : pending ? ui.t.socialConfirm : ui.t.loginSubmit }}
            <ArrowRight class="w-4 h-4" />
          </button>
        </form>

        <!-- Register Form -->
        <form v-else-if="mode === 'register' && !authorizing" @submit.prevent="submitRegister(false)" class="space-y-4 min-w-0">
          <!-- Upload Own Photo / Video Card -->
          <div
            class="rounded-2xl border p-3.5 transition"
            :class="photoPromptVisible && !regMediaFile
              ? 'border-jade bg-mint/65 ring-2 ring-jade/20'
              : 'border-dashed border-jade/35 bg-paper/80 hover:border-jade/55'"
          >
            <div class="flex items-center gap-3.5">
              <button
                type="button"
                @click="regMediaInput?.click()"
                class="relative w-16 h-16 rounded-2xl overflow-hidden border border-line bg-cream grid place-items-center shrink-0 hover:border-jade/50 transition group"
                :aria-label="ui.t.chooseMedia"
              >
                <video
                  v-if="regMediaPreviewUrl && regMediaIsVideo"
                  :src="regMediaPreviewUrl"
                  autoplay
                  muted
                  loop
                  playsinline
                  class="w-full h-full object-cover"
                />
                <img
                  v-else-if="regMediaPreviewUrl"
                  :src="regMediaPreviewUrl"
                  alt="Preview"
                  class="w-full h-full object-cover"
                />
                <div v-else class="w-10 h-10 rounded-xl bg-mint/70 text-jade grid place-items-center group-hover:scale-105 transition">
                  <Camera class="w-5 h-5" />
                </div>
              </button>

              <div class="min-w-0 flex-1 space-y-1">
                <div class="text-xs sm:text-[13px] font-bold text-ink leading-snug">
                  {{ ui.t.uploadFirstTitle }}
                </div>
                <p class="text-[11px] text-muted leading-snug">
                  {{ ui.t.uploadFirstDesc }}
                </p>
                <div class="flex flex-wrap items-center gap-2 pt-1">
                  <input
                    ref="regMediaInput"
                    type="file"
                    accept="image/jpeg,image/png,image/webp,video/mp4,video/webm,video/quicktime"
                    class="hidden"
                    @change="onRegMediaSelected"
                  />
                  <button
                    type="button"
                    @click="regMediaInput?.click()"
                    class="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-jade hover:bg-pine text-white text-xs font-semibold shadow-sm transition"
                  >
                    <Upload class="w-3.5 h-3.5" />
                    {{ regMediaFile ? ui.t.rechooseMedia : ui.t.chooseMedia }}
                  </button>
                  <button
                    v-if="regMediaFile"
                    type="button"
                    @click="clearRegMedia"
                    class="inline-flex items-center gap-1 px-2.5 py-1.5 rounded-lg border border-line bg-cream text-xs font-medium text-muted hover:text-ink transition"
                  >
                    <X class="w-3.5 h-3.5" /> {{ ui.t.removeMedia }}
                  </button>
                </div>
              </div>
            </div>

            <div
              v-if="photoPromptVisible && !regMediaFile"
              class="mt-3 pt-2.5 border-t border-jade/20 flex flex-wrap items-center justify-between gap-2 text-xs text-pine"
            >
              <span class="inline-flex items-center gap-1.5 font-medium">
                <AlertCircle class="w-3.5 h-3.5 shrink-0 text-jade" /> {{ copy.skipPhotoMsg }}
              </span>
              <button
                type="button"
                @click="submitRegister(true)"
                class="font-bold text-jade underline underline-offset-2 hover:text-pine"
              >
                {{ copy.skipPhotoBtn }}
              </button>
            </div>
          </div>

          <!-- Group 1: Account -->
          <div class="space-y-3">
            <div class="grid grid-cols-2 gap-2.5">
              <div class="min-w-0">
                <label :class="labelClass">{{ ui.t.usernameLabel }}</label>
                <input
                  v-model.trim="regForm.username"
                  required
                  autocomplete="username"
                  :placeholder="copy.usernamePlaceholder"
                  :class="fieldClass"
                />
              </div>
              <div class="min-w-0">
                <label :class="labelClass">{{ ui.t.nicknameLabel }}</label>
                <input
                  v-model.trim="regForm.nickname"
                  required
                  :placeholder="copy.nicknamePlaceholder"
                  :class="fieldClass"
                />
              </div>
            </div>

            <div v-if="!pending" class="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
              <div class="min-w-0">
                <label :class="labelClass">{{ ui.t.emailLabel }}</label>
                <input
                  v-model.trim="regForm.email"
                  type="email"
                  required
                  autocomplete="email"
                  :placeholder="copy.emailPlaceholder"
                  :class="fieldClass"
                />
              </div>
              <div class="min-w-0">
                <label :class="labelClass">{{ ui.t.passwordMinLabel }}</label>
                <div class="relative">
                  <input
                    v-model="regForm.password"
                    :type="showRegPassword ? 'text' : 'password'"
                    required
                    minlength="6"
                    autocomplete="new-password"
                    :placeholder="copy.passwordPlaceholder"
                    :class="[fieldClass, 'pr-10']"
                  />
                  <button
                    type="button"
                    :aria-label="showRegPassword ? 'Hide password' : 'Show password'"
                    @click="showRegPassword = !showRegPassword"
                    class="absolute inset-y-0 right-1 px-2 text-muted hover:text-ink transition-colors"
                  >
                    <component :is="showRegPassword ? EyeOff : Eye" class="w-4 h-4" />
                  </button>
                </div>
              </div>
            </div>
          </div>

          <div class="border-t border-line/70" />

          <!-- Group 2: Profile & Preferences -->
          <div class="space-y-3">
            <!-- Birthday (3-part cross-browser selects — zero iOS Safari overflow) -->
            <div>
              <label :class="labelClass">{{ ui.t.birthDateLabel }}</label>
              <div class="grid grid-cols-[1.25fr_1fr_1fr] gap-2">
                <div class="relative min-w-0">
                  <select v-model="birthYear" required :aria-label="copy.yearPlaceholder" :class="selectClass">
                    <option value="" disabled>{{ copy.yearPlaceholder }}</option>
                    <option v-for="y in birthYears" :key="y" :value="String(y)">{{ y }}{{ copy.yearUnit }}</option>
                  </select>
                  <ChevronDown class="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 w-4 h-4 text-muted" />
                </div>
                <div class="relative min-w-0">
                  <select v-model="birthMonth" required :aria-label="copy.monthPlaceholder" :class="selectClass">
                    <option value="" disabled>{{ copy.monthPlaceholder }}</option>
                    <option v-for="m in birthMonths" :key="m" :value="String(m)">{{ m }}{{ copy.monthUnit }}</option>
                  </select>
                  <ChevronDown class="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 w-4 h-4 text-muted" />
                </div>
                <div class="relative min-w-0">
                  <select v-model="birthDay" required :aria-label="copy.dayPlaceholder" :class="selectClass">
                    <option value="" disabled>{{ copy.dayPlaceholder }}</option>
                    <option v-for="d in birthDays" :key="d" :value="String(d)">{{ d }}{{ copy.dayUnit }}</option>
                  </select>
                  <ChevronDown class="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 w-4 h-4 text-muted" />
                </div>
              </div>
            </div>

            <!-- Gender + Identity -->
            <div class="grid grid-cols-2 gap-2.5">
              <div class="min-w-0">
                <label :class="labelClass">{{ ui.t.myGenderLabel }}</label>
                <div class="relative">
                  <select
                    :value="regForm.gender"
                    @change="onOwnGenderChange($event.target.value)"
                    :class="selectClass"
                  >
                    <option value="MALE">{{ copy.genderMale }}</option>
                    <option value="FEMALE">{{ copy.genderFemale }}</option>
                  </select>
                  <ChevronDown class="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 w-4 h-4 text-muted" />
                </div>
              </div>
              <div class="min-w-0">
                <label :class="labelClass">{{ ui.t.identityLabel }}</label>
                <div class="relative">
                  <select v-model="regForm.identityTag" :class="selectClass">
                    <option value="TRAVELER">{{ copy.identityTraveler }}</option>
                    <option value="EXPAT">{{ copy.identityExpat }}</option>
                    <option value="VIET_KIEU">{{ copy.identityVietKieu }}</option>
                    <option value="LOCAL">{{ copy.identityLocal }}</option>
                  </select>
                  <ChevronDown class="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 w-4 h-4 text-muted" />
                </div>
              </div>
            </div>

            <!-- City + Hometown Country -->
            <div class="grid grid-cols-2 gap-2.5">
              <div class="min-w-0">
                <label :class="labelClass">{{ ui.t.myCityLabel }}</label>
                <div class="relative">
                  <select v-model="regForm.city" :class="selectClass">
                    <option value="Ho Chi Minh City">{{ ui.t.hcmc }}</option>
                    <option value="Hanoi">{{ ui.t.hanoi }}</option>
                    <option value="Da Nang">{{ ui.t.danang }}</option>
                  </select>
                  <ChevronDown class="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 w-4 h-4 text-muted" />
                </div>
              </div>
              <div class="min-w-0">
                <label :class="labelClass" :title="copy.hometownHint">{{ ui.t.hometownLabel }}</label>
                <div class="relative">
                  <select v-model="regForm.hometownCity" :class="selectClass">
                    <option v-for="c in HOMETOWN_COUNTRIES" :key="c.value" :value="c.value">
                      {{ formatCountryLabel(c) }}
                    </option>
                  </select>
                  <ChevronDown class="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 w-4 h-4 text-muted" />
                </div>
              </div>
            </div>

            <!-- Seeking Gender + Seeking Region -->
            <div class="grid grid-cols-2 gap-2.5">
              <div class="min-w-0">
                <label :class="labelClass">{{ ui.t.seekingGenderLabel }}</label>
                <div class="relative">
                  <select
                    v-model="regForm.seeking"
                    @change="seekingTouched = true"
                    :class="selectClass"
                  >
                    <option value="FEMALE">{{ copy.seekingFemale }}</option>
                    <option value="MALE">{{ copy.seekingMale }}</option>
                    <option value="ALL">{{ copy.seekingAll }}</option>
                  </select>
                  <ChevronDown class="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 w-4 h-4 text-muted" />
                </div>
              </div>
              <div class="min-w-0">
                <label :class="labelClass">{{ ui.t.seekingRegionLabel }}</label>
                <div class="relative">
                  <select v-model="regForm.seekingCity" :class="selectClass">
                    <option value="ALL">{{ copy.allVietnam }}</option>
                    <option value="Ho Chi Minh City">{{ ui.t.hcmc }}</option>
                    <option value="Hanoi">{{ ui.t.hanoi }}</option>
                    <option value="Da Nang">{{ ui.t.danang }}</option>
                  </select>
                  <ChevronDown class="pointer-events-none absolute right-2.5 top-1/2 -translate-y-1/2 w-4 h-4 text-muted" />
                </div>
              </div>
            </div>

            <!-- Bio -->
            <div>
              <div class="flex items-center justify-between mb-1.5">
                <label class="block text-xs font-semibold text-ink/80">{{ ui.t.myBioLabel }}</label>
                <span class="text-[11px] tabular-nums text-muted">{{ regForm.bio.length }} / 300</span>
              </div>
              <textarea
                v-model="regForm.bio"
                rows="3"
                maxlength="300"
                :placeholder="ui.t.bioPlaceholder"
                class="w-full min-w-0 px-3.5 py-2.5 rounded-xl border border-line bg-paper text-sm text-ink placeholder:text-muted/60 focus:outline-none focus:border-jade focus:bg-cream focus:ring-2 focus:ring-jade/15 resize-none transition"
              ></textarea>
            </div>
          </div>

          <button
            type="submit"
            :disabled="loading"
            class="w-full h-12 rounded-xl bg-jade hover:bg-pine text-white font-bold text-sm flex items-center justify-center gap-2 shadow-md shadow-jade/15 disabled:opacity-60 active:scale-[0.99] transition"
          >
            {{ loading ? ui.t.creatingAccount : ui.t.createSubmit }}
            <ArrowRight class="w-4 h-4" />
          </button>
        </form>

        <SocialLoginButtons
          v-if="!pending && !authorizing && mode === 'login'"
          :redirect="getSafeRedirect('')"
          :loading="loading"
          @starting="loading = $event"
        />

        <p class="flex gap-1.5 items-center justify-center mt-5 text-xs text-muted">
          <ShieldCheck class="w-4 h-4 text-jade/80 shrink-0" /> {{ ui.t.ageNotice }}
        </p>
      </div>
    </section>
  </div>
</template>
