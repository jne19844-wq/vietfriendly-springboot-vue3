<script setup>
import { computed, ref, watch, onMounted, onUnmounted } from 'vue';
import { useRoute, useRouter } from 'vue-router';
import PrivacySettings from '@/components/PrivacySettings.vue';
import ProfileAlbum from '@/components/ProfileAlbum.vue';
import PhoneVerification from '@/components/PhoneVerification.vue';
import SelfieVerification from '@/components/SelfieVerification.vue';
import MemberPhoto from '@/components/MemberPhoto.vue';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import { HOMETOWN_COUNTRIES } from '@/constants/countries';
import http from '@/api/http';
import {
  BadgeCheck,
  Navigation,
  Settings,
  ChevronRight,
  ShieldCheck,
  Volume2,
  UserRoundPen,
  ChevronDown,
  Mic,
  Square
} from 'lucide-vue-next';

const auth = useAuthStore();
const ui = useUiStore();

const form = ref({
  nickname: '',
  city: 'Ho Chi Minh City',
  district: '',
  hometownCity: '',
  seeking: 'FEMALE',
  seekingCity: 'ALL',
  identityTag: 'TRAVELER',
  heightCm: 178,
  weightKg: 68,
  education: 'Bachelor',
  hasChildren: false,
  languages: ['en', 'vi'],
  occupation: '',
  bio: '',
  voiceIntroText: ''
});

const languageChoices = [
  { code: 'vi', label: 'Tiếng Việt (越语)' },
  { code: 'en', label: 'English (英语)' },
  { code: 'zh', label: '中文' },
  { code: 'ko', label: '한국어 (韩语)' }
];

function toggleLanguage(code) {
  const list = new Set(form.value.languages || []);
  if (list.has(code)) {
    if (list.size > 1) list.delete(code);
  } else {
    list.add(code);
  }
  form.value.languages = Array.from(list);
}

const savingProfile = ref(false);
const editorOpen = ref(false);
const route = useRoute();
const router = useRouter();
const selfieVerifyRef = ref(null);
const hasProfilePhoto = computed(() => Boolean(auth.user?.photos?.length));

onMounted(() => {
  if (route.hash === '#my-verification') showProfileSection('my-verification');
  else window.scrollTo(0, 0);
});
const verificationCount = computed(() => [auth.user?.isFaceVerified, auth.user?.phoneVerified].filter(Boolean).length);

function startMandatoryVerification() {
  if (!hasProfilePhoto.value) {
    showProfileSection('profile-album');
    ui.notify('请先上传至少 1 张本人清晰主照片，再开始自拍认证', 'info');
    return;
  }
  selfieVerifyRef.value?.openDialog();
}

function handleFaceVerified() {
  if (route.query.verify === 'required' || route.query.redirect) {
    const dest = typeof route.query.redirect === 'string' && route.query.redirect.startsWith('/')
      ? route.query.redirect
      : '/browse';
    router.replace(dest);
  }
}

function showProfileSection(id) {
  const section = document.getElementById(id);
  section?.focus({ preventScroll: true });
  section?.scrollIntoView({ block: 'center', behavior: 'smooth' });
}

let disposed = false;
const requestingMic = ref(false);
let micStream = null;

// 3. Real Microphone Voice Intro Recorder (MediaRecorder)
const isRecordingVoice = ref(false);
const recordingSec = ref(0);
const uploadingVoice = ref(false);
let mediaRecorder = null;
let audioChunks = [];
let recordTimer = null;

// Album uploads and verification refresh the account without discarding profile edits.
watch(() => auth.user?.id, () => {
  if (auth.user) {
    form.value.nickname = auth.user.nickname || '';
    form.value.city = auth.user.city || 'Ho Chi Minh City';
    form.value.district = auth.user.district || '';
    form.value.hometownCity = auth.user.hometownCity || '中国';
    form.value.seeking = auth.user.seeking || 'FEMALE';
    form.value.seekingCity = auth.user.seekingCity || 'ALL';
    form.value.identityTag = auth.user.identityTag || 'TRAVELER';
    form.value.heightCm = auth.user.heightCm || 175;
    form.value.weightKg = auth.user.weightKg || 65;
    form.value.education = auth.user.education || 'Bachelor';
    form.value.hasChildren = Boolean(auth.user.hasChildren);
    form.value.languages = Array.isArray(auth.user.languages) && auth.user.languages.length
      ? [...auth.user.languages]
      : ['vi'];
    form.value.occupation = auth.user.occupation || '';
    form.value.bio = auth.user.bio || '';
    form.value.voiceIntroText = auth.user.voiceIntroText || '';
  }
}, { immediate: true });

async function saveProfile() {
  if (savingProfile.value) return;
  savingProfile.value = true;
  try {
    const updated = await http.put('/profile', form.value);
    auth.applyOwnUser(updated);
    editorOpen.value = false;
    ui.notify('个人资料已保存', 'success');
  } catch (err) {
    ui.notify(err.message || '保存失败', 'error');
  } finally {
    savingProfile.value = false;
  }
}

// --- Real Microphone Voice Intro Recording (MediaRecorder) ---
async function toggleVoiceRecording() {
  if (requestingMic.value || uploadingVoice.value) return;
  if (isRecordingVoice.value) {
    if (mediaRecorder && mediaRecorder.state !== 'inactive') {
      mediaRecorder.stop();
    }
    return;
  }

  requestingMic.value = true;
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    if (disposed) {
      stream.getTracks().forEach(t => t.stop());
      return;
    }
    micStream = stream;
    audioChunks = [];
    const mimeType = MediaRecorder.isTypeSupported('audio/webm') ? 'audio/webm' : '';
    mediaRecorder = mimeType ? new MediaRecorder(stream, { mimeType }) : new MediaRecorder(stream);

    mediaRecorder.ondataavailable = (e) => {
      if (e.data && e.data.size > 0) audioChunks.push(e.data);
    };

    mediaRecorder.onstop = async () => {
      stream.getTracks().forEach((t) => t.stop());
      micStream = null;
      if (disposed) return;
      clearInterval(recordTimer);
      isRecordingVoice.value = false;

      const finalDuration = Math.max(2, Math.min(60, recordingSec.value));
      const blob = new Blob(audioChunks, { type: mediaRecorder.mimeType || 'audio/webm' });
      if (blob.size < 500) {
        ui.notify('录音时间过短，请录制至少 2 秒语音自我介绍', 'error');
        return;
      }

      uploadingVoice.value = true;
      try {
        const fd = new FormData();
        fd.append('file', blob, 'voice-intro.webm');
        fd.append('durationSec', String(finalDuration));
        fd.append('transcript', form.value.voiceIntroText || '');
        const updated = await http.post('/media/upload-voice', fd, {
          headers: { 'Content-Type': 'multipart/form-data' }
        });
        auth.applyOwnUser(updated);
        ui.notify(`真人麦克风语音名片 (${finalDuration}s) 已上传发布！`, 'success');
      } catch (err) {
        ui.notify(err.message || '语音上传失败', 'error');
      } finally {
        uploadingVoice.value = false;
      }
    };

    recordingSec.value = 0;
    isRecordingVoice.value = true;
    mediaRecorder.start();
    recordTimer = setInterval(() => {
      recordingSec.value += 1;
      if (recordingSec.value >= 60 && mediaRecorder.state !== 'inactive') {
        mediaRecorder.stop();
      }
    }, 1000);
  } catch {
    micStream?.getTracks().forEach(t => t.stop());
    micStream = null;
    isRecordingVoice.value = false;
    if (!disposed) ui.notify('无法访问麦克风，请检查设备权限。', 'error');
  } finally {
    requestingMic.value = false;
  }
}

onUnmounted(() => {
  disposed = true;
  if (mediaRecorder) {
    mediaRecorder.onstop = null;
    if (mediaRecorder.state !== 'inactive') mediaRecorder.stop();
  }
  micStream?.getTracks().forEach(t => t.stop());
  if (recordTimer) clearInterval(recordTimer);
});
</script>

<template>
  <div v-if="auth.user" class="space-y-4 sm:space-y-5">
    <!-- Mandatory Face Verification Banner (Grace Countdown or Expired Lock) -->
    <section
      v-if="auth.faceVerificationPending"
      role="alert"
      class="rounded-2xl border p-4 sm:p-5 shadow-[0_8px_24px_-18px_rgba(72,42,24,0.22)]"
      :class="auth.needsFaceVerification
        ? 'border-rose-200 bg-rose-50/75 text-rose-950'
        : 'border-amber-200/90 bg-amber-50/60 text-amber-950'"
    >
      <div class="flex flex-col gap-3.5 sm:flex-row sm:items-center sm:justify-between">
        <div class="flex items-start gap-3">
          <span class="grid h-10 w-10 shrink-0 place-items-center rounded-xl"
            :class="auth.needsFaceVerification ? 'bg-rose-100 text-rose-700' : 'bg-amber-100 text-amber-800'">
            <ShieldCheck class="h-5 w-5" />
          </span>
          <div class="min-w-0 space-y-1.5">
            <div class="flex flex-wrap items-center gap-2">
              <h2 class="text-sm sm:text-base font-extrabold leading-snug">
                {{ auth.needsFaceVerification ? '真人认证已超期，完成认证解锁功能' : '请在规定时间内完成真人自拍认证' }}
              </h2>
              <span
                v-if="!auth.needsFaceVerification"
                class="inline-flex items-center rounded-full bg-amber-200/70 px-2.5 py-0.5 text-[11px] font-extrabold tabular-nums text-amber-950"
              >
                剩余 {{ auth.faceVerificationCountdown }}
              </span>
            </div>
            <p class="text-xs leading-relaxed opacity-85">
              <template v-if="auth.needsFaceVerification">
                {{ auth.user.faceVerificationGraceHours > 0
                  ? `已超过注册后 ${auth.user.faceVerificationGraceHours} 小时认证期限，完成下方两步即刻恢复全部功能。`
                  : '平台已开启强制真人认证，完成下方两步即刻解锁全部功能。' }}
              </template>
              <template v-else>
                注册后 {{ auth.user.faceVerificationGraceHours }} 小时内可正常浏览互动，逾期未认证将限制使用。
              </template>
            </p>
            <div class="flex flex-wrap items-center gap-1.5 pt-0.5 text-[11px] font-bold">
              <span class="inline-flex items-center gap-1 rounded-lg px-2.5 py-1"
                :class="hasProfilePhoto ? 'bg-mint text-jade' : 'bg-cream border border-amber-200 text-amber-900'">
                {{ hasProfilePhoto ? '✓ 1. 已上传主展示' : '1. 上传本人主展示' }}
              </span>
              <span class="inline-flex items-center gap-1 rounded-lg bg-cream border border-amber-200/90 px-2.5 py-1 text-amber-900">
                2. 实时自拍核验
              </span>
            </div>
          </div>
        </div>
        <button
          type="button"
          @click="startMandatoryVerification"
          class="letter-primary shrink-0 px-5"
        >
          {{ hasProfilePhoto ? '立即真人认证' : '先去上传主展示' }}
        </button>
      </div>
    </section>

  <div class="profile-layout grid grid-cols-1 items-start gap-4 sm:gap-5 lg:grid-cols-12 lg:grid-rows-[auto_1fr] lg:gap-x-6">
    <div class="min-w-0 space-y-4 sm:space-y-5 lg:col-span-5">
      <section class="hoian-card p-4 sm:rounded-3xl sm:p-5">
        <div class="flex items-center gap-3.5">
          <div class="h-[72px] w-[72px] shrink-0 overflow-hidden rounded-2xl border border-line">
            <MemberPhoto :src="auth.user.avatarUrl" :media-type="auth.user.primaryMediaType"
              :name="auth.user.nickname" class="h-full w-full" />
          </div>
          <div class="min-w-0 flex-1">
            <h1 class="flex items-center gap-1.5 text-xl font-extrabold text-ink">
              <span class="truncate">{{ auth.user.nickname }}</span>
              <BadgeCheck v-if="auth.user.isFaceVerified" class="letter-verified h-5 w-5" />
            </h1>
            <p class="mt-0.5 text-xs text-muted [overflow-wrap:anywhere]">@{{ auth.user.username }} · {{ auth.user.email }}</p>
            <button type="button" class="mt-1.5 inline-flex min-h-8 items-center gap-1.5 rounded-full bg-mint px-2.5 text-xs font-bold text-jade hover:bg-jade hover:text-white"
              aria-controls="my-verification" @click="showProfileSection('my-verification')">
              <ShieldCheck class="h-4 w-4" />{{ ui.t.myVerification }} {{ verificationCount }}/2<ChevronRight class="h-3.5 w-3.5" />
            </button>
          </div>
          <router-link to="/settings" class="letter-action shrink-0 self-start rounded-xl px-1.5 text-jade"
            :aria-label="ui.t.settings.title" :title="ui.t.settings.title">
            <Settings class="h-5 w-5" /><span class="hidden sm:inline">{{ ui.t.settings.title }}</span>
          </router-link>
        </div>
        <router-link v-if="auth.user.nearbyUntil" to="/browse?tab=nearby"
          class="mt-3 flex items-center gap-2 border-t border-line pt-3 text-sm font-semibold text-jade">
          <Navigation class="h-4 w-4" />{{ ui.t.nearbyManage }}<ChevronRight class="ml-auto h-4 w-4" />
        </router-link>
      </section>
      <ProfileAlbum id="profile-album" tabindex="-1" :key="auth.user.id" />
    </div>

    <div class="min-w-0 space-y-4 sm:space-y-5 lg:col-span-7 lg:col-start-6 lg:row-span-2 lg:row-start-1">
      <form id="profile-editor" @submit.prevent="saveProfile" class="hoian-card p-4 sm:rounded-3xl sm:p-5 lg:p-6">
        <button type="button" class="flex w-full items-center gap-3 text-left lg:hidden"
          :aria-expanded="editorOpen" aria-controls="profile-fields" @click="editorOpen = !editorOpen">
          <span class="grid h-11 w-11 shrink-0 place-items-center rounded-xl bg-mint text-jade"><UserRoundPen class="h-5 w-5" /></span>
          <span class="flex-1">
            <span class="block text-base font-bold text-ink">编辑个人资料</span>
            <span class="mt-0.5 block text-xs text-muted">昵称、语言、简介与语音名片</span>
          </span>
          <ChevronDown class="h-5 w-5 shrink-0 text-jade transition-transform" :class="{ 'rotate-180': editorOpen }" />
        </button>
        <div class="hidden items-center justify-between gap-2 lg:flex">
          <h2 class="flex items-center gap-2 text-base font-bold text-ink">
            <UserRoundPen class="h-5 w-5 text-jade" />编辑个人资料
          </h2>
          <button type="submit" :disabled="savingProfile" class="min-h-10 rounded-lg bg-mint px-4 text-sm font-bold text-jade hover:bg-jade hover:text-white">
            {{ savingProfile ? '保存中…' : '保存' }}
          </button>
        </div>
        <div id="profile-fields" class="mt-4 space-y-4 border-t border-line pt-4 lg:space-y-5" :class="{ 'hidden lg:block': !editorOpen }">
          <div class="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <div>
              <label class="block text-xs font-bold text-muted mb-1">展示昵称</label>
              <input v-model="form.nickname" class="w-full px-3.5 py-2 rounded-xl border border-line text-sm" />
            </div>
            <div>
              <label class="block text-xs font-bold text-muted mb-1">身份标签</label>
              <select v-model="form.identityTag" class="w-full px-3.5 py-2 rounded-xl border border-line text-sm">
                <option value="TRAVELER">赴越差旅 (Traveler)</option>
                <option value="EXPAT">常驻外派 (Expat)</option>
                <option value="VIET_KIEU">海外越侨 (Việt Kiều)</option>
                <option value="LOCAL">越南本地 (Local)</option>
              </select>
            </div>
            <div>
              <label class="block text-xs font-bold text-muted mb-1">所在/目的地城市</label>
              <select v-model="form.city" class="w-full px-3.5 py-2 rounded-xl border border-line text-sm">
                <option value="Ho Chi Minh City">胡志明市 (Ho Chi Minh City)</option>
                <option value="Hanoi">河内 (Hanoi)</option>
                <option value="Da Nang">岘港 (Da Nang)</option>
              </select>
            </div>
            <div>
              <label class="block text-xs font-bold text-muted mb-1">常活动的郡区</label>
              <input v-model="form.district" class="w-full px-3.5 py-2 rounded-xl border border-line text-sm" />
            </div>
            <div>
              <label class="block text-xs font-bold text-muted mb-1">家乡国家 / 地区（用于聊天翻译）</label>
              <select
                v-model="form.hometownCity"
                class="w-full px-3.5 py-2 rounded-xl border border-line bg-white text-sm"
              >
                <option
                  v-if="form.hometownCity && !HOMETOWN_COUNTRIES.some(c => c.value === form.hometownCity)"
                  :value="form.hometownCity"
                >
                  {{ form.hometownCity }}
                </option>
                <option v-for="c in HOMETOWN_COUNTRIES" :key="c.value" :value="c.value">
                  {{ c.label }}
                </option>
              </select>
            </div>
            <div>
              <label class="block text-xs font-bold text-muted mb-1">想聊的对方性别</label>
              <select v-model="form.seeking" class="w-full px-3.5 py-2 rounded-xl border border-line text-sm">
                <option value="FEMALE">想找女生</option>
                <option value="MALE">想找男生</option>
                <option value="ALL">男女不限</option>
              </select>
            </div>
            <div>
              <label class="block text-xs font-bold text-muted mb-1">想认识的地区</label>
              <select v-model="form.seekingCity" class="w-full px-3.5 py-2 rounded-xl border border-line text-sm">
                <option value="ALL">越南全部城市</option>
                <option value="Ho Chi Minh City">胡志明市 (Ho Chi Minh City)</option>
                <option value="Hanoi">河内 (Hanoi)</option>
                <option value="Da Nang">岘港 (Da Nang)</option>
              </select>
            </div>
            <div>
              <label class="block text-xs font-bold text-muted mb-1">职业</label>
              <input v-model="form.occupation" class="w-full px-3.5 py-2 rounded-xl border border-line text-sm" />
            </div>
            <div>
              <label class="block text-xs font-bold text-muted mb-1">身高 (cm)</label>
              <input v-model.number="form.heightCm" type="number" min="130" max="220" class="w-full px-3.5 py-2 rounded-xl border border-line text-sm" />
            </div>
            <div>
              <label class="block text-xs font-bold text-muted mb-1">体重 (kg)</label>
              <input v-model.number="form.weightKg" type="number" min="35" max="150" class="w-full px-3.5 py-2 rounded-xl border border-line text-sm" />
            </div>
            <div>
              <label class="block text-xs font-bold text-muted mb-1">学历</label>
              <select v-model="form.education" class="w-full px-3.5 py-2 rounded-xl border border-line text-sm">
                <option value="High School">高中</option>
                <option value="Bachelor">本科</option>
                <option value="Master">硕士</option>
              </select>
            </div>
            <div>
              <label class="block text-xs font-bold text-muted mb-1">子女情况</label>
              <select v-model="form.hasChildren" class="w-full px-3.5 py-2 rounded-xl border border-line text-sm">
                <option :value="false">无子女</option>
                <option :value="true">有子女</option>
              </select>
            </div>
            <div class="sm:col-span-2">
              <label class="block text-xs font-bold text-muted mb-1.5">掌握语言（至少选择一项）</label>
              <div class="flex flex-wrap gap-2">
                <button
                  v-for="item in languageChoices"
                  :key="item.code"
                  type="button"
                  @click="toggleLanguage(item.code)"
                  class="px-3 py-1.5 rounded-xl border text-xs font-semibold transition"
                  :class="(form.languages || []).includes(item.code)
                    ? 'border-jade bg-mint text-jade'
                    : 'border-slate-200 bg-white text-muted hover:border-line'"
                >
                  {{ item.label }}
                </button>
              </div>
            </div>
          </div>

          <div>
            <label class="block text-xs font-bold text-muted mb-1">
              个人简介
            </label>
            <textarea
              v-model="form.bio"
              placeholder="分享兴趣和日常，请勿填写联系方式"
              rows="4"
              class="w-full px-3.5 py-2.5 rounded-xl border border-line text-sm"
            ></textarea>
          </div>

          <!-- Real Microphone Voice Intro Studio -->
          <div class="bg-amber-50/70 border border-amber-200 rounded-2xl p-4 space-y-3">
            <div class="flex flex-wrap items-center justify-between gap-2">
              <div class="text-xs font-extrabold text-amber-950 flex items-center gap-1.5">
                <Volume2 class="w-4 h-4 text-amber-600" /> 语音名片 · 5–60 秒
              </div>

              <div class="flex flex-wrap items-center gap-2">
                <button
                  v-if="auth.user.voiceIntroUrl || form.voiceIntroText"
                  type="button"
                  @click="ui.playVoice(auth.user.voiceIntroUrl, form.voiceIntroText)"
                  class="px-3 py-1 rounded-xl bg-white border border-amber-300 text-amber-900 text-xs font-bold hover:bg-amber-100"
                >
                  ▶ 播放当前语音 ({{ auth.user.voiceDurationSec || 10 }}s)
                </button>

                <button
                  type="button"
                  @click="toggleVoiceRecording"
                  :disabled="uploadingVoice || requestingMic"
                  class="px-3.5 py-1.5 rounded-xl text-white text-xs font-bold flex items-center gap-1.5 shadow-sm"
                  :class="isRecordingVoice ? 'bg-rose-600 animate-pulse' : 'bg-amber-600 hover:bg-amber-700'"
                >
                  <Square v-if="isRecordingVoice" class="w-3.5 h-3.5" />
                  <Mic v-else class="w-3.5 h-3.5" />
                  {{
                    uploadingVoice
                      ? '正在上传音频...'
                      : isRecordingVoice
                        ? `停止并保存 (${recordingSec}s)`
                        : '录制语音'
                  }}
                </button>
              </div>
            </div>

            <audio
              v-if="auth.user.voiceIntroUrl"
              :src="auth.user.voiceIntroUrl"
              controls
              class="w-full h-9"
            ></audio>

            <input
              v-model="form.voiceIntroText"
              placeholder="添加语音字幕（选填）"
              class="w-full px-3.5 py-2 rounded-xl border border-amber-200 bg-white text-xs"
            />
          </div>


          <button
            type="submit"
            :disabled="savingProfile"
            class="w-full sm:w-auto min-h-[46px] px-6 py-3 rounded-xl bg-jade hover:bg-pine text-white font-bold text-sm shadow active:scale-[0.99] transition"
          >
            {{ savingProfile ? '保存中…' : '保存个人资料' }}
          </button>
        </div>
      </form>
      <section id="my-verification" :key="auth.user.id" aria-labelledby="verification-title" tabindex="-1"
        class="hoian-card scroll-mt-24 p-4 sm:rounded-3xl sm:p-5 lg:p-6">
        <header class="flex flex-wrap items-center justify-between gap-2">
          <h2 id="verification-title" class="flex items-center gap-2 text-base font-extrabold text-ink">
            <ShieldCheck class="h-5 w-5 text-jade" />{{ ui.t.myVerification }}
          </h2>
          <span role="status" class="inline-flex items-center gap-1.5 text-xs font-semibold text-muted">
            {{ ui.t.verificationDone }}
            <strong class="rounded-full bg-mint px-2.5 py-1 tabular-nums text-jade">{{ verificationCount }} / 2</strong>
          </span>
        </header>
        <div class="mt-3 flex gap-1.5" aria-hidden="true">
          <span v-for="step in 2" :key="step" class="h-1 flex-1 rounded-full transition-colors"
            :class="step <= verificationCount ? 'bg-jade' : 'bg-linen'"></span>
        </div>

        <SelfieVerification ref="selfieVerifyRef" @add-photo="showProfileSection('profile-album')" @verified="handleFaceVerified" />
        <PhoneVerification />
      </section>
    </div>

    <PrivacySettings :key="auth.user.id" class="min-w-0 lg:col-span-5 lg:col-start-1 lg:row-start-2" />
  </div>
  </div>
</template>

<style scoped>
.profile-layout :deep(.hoian-card) { box-shadow: 0 10px 24px -21px rgba(72,42,24,.24); }
#profile-editor :is(input, select, textarea) { min-width: 0; min-height: 44px; background-color: rgb(var(--vf-cream)); }
#profile-editor :is(input, select, textarea):focus { border-color: #135a4b; outline: 2px solid rgba(19,90,75,.14); outline-offset: 1px; }
</style>
