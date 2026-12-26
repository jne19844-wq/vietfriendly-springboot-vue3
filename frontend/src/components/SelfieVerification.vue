<script setup>
import { computed, onUnmounted, ref } from 'vue';
import { BadgeCheck, Camera, CameraOff, ChevronRight, LoaderCircle, X } from 'lucide-vue-next';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import http from '@/api/http';

const emit = defineEmits(['add-photo', 'verified']);
const auth = useAuthStore();
const ui = useUiStore();
const hasPhoto = computed(() => Boolean(auth.user?.photos?.length));
const dialog = ref(null);
const video = ref(null);
const picker = ref(null);
const status = ref('pending');
const verifying = ref(false);
const error = ref('');
let stream;
let requestId = 0;

function stopCamera() {
  requestId++;
  stream?.getTracks().forEach(track => track.stop());
  stream = null;
  if (video.value) video.value.srcObject = null;
}
onUnmounted(stopCamera);

async function openDialog() {
  if (verifying.value) return;
  status.value = 'pending';
  error.value = '';
  dialog.value.showModal();
  const id = ++requestId;
  try {
    const camera = await navigator.mediaDevices.getUserMedia({
      video: { facingMode: 'user', width: { ideal: 640 }, height: { ideal: 640 } },
      audio: false
    });
    if (id !== requestId || !dialog.value?.open) {
      camera.getTracks().forEach(track => track.stop());
      return;
    }
    stream = camera;
    video.value.srcObject = camera;
    await video.value.play();
    if (id === requestId) status.value = 'ready';
  } catch {
    if (id === requestId) {
      stopCamera();
      status.value = 'unavailable';
    }
  }
}

function captureFrame() {
  const frame = video.value;
  if (!frame?.videoWidth || !stream) return;
  const canvas = document.createElement('canvas');
  canvas.width = frame.videoWidth;
  canvas.height = frame.videoHeight;
  canvas.getContext('2d').drawImage(frame, 0, 0);
  const id = requestId;
  canvas.toBlob(blob => {
    if (id !== requestId || !dialog.value?.open) return;
    if (blob) submitSelfie(blob);
    else error.value = ui.t.verificationFailed;
  }, 'image/jpeg', 0.9);
}

function selectFile(event) {
  const file = event.target.files?.[0];
  event.target.value = '';
  if (file) submitSelfie(file);
}

async function submitSelfie(file) {
  if (verifying.value) return;
  verifying.value = true;
  error.value = '';
  const session = auth.token;
  try {
    const data = new FormData();
    data.append('selfie', file, file.name || 'selfie.jpg');
    const result = await http.post('/media/verify-face-selfie', data);
    if (!result.passed) {
      error.value = ui.t.selfieNotPassed;
      return;
    }
    await auth.fetchMe();
    if (session !== auth.token) return;
    dialog.value?.close();
    ui.notify(ui.t.selfieVerified, 'success');
    emit('verified');
  } catch (err) {
    error.value = err.message || ui.t.verificationFailed;
  } finally {
    verifying.value = false;
  }
}

defineExpose({ openDialog });
</script>

<template>
  <button type="button" class="flex w-full items-center gap-3 py-3.5 text-left"
    :aria-haspopup="hasPhoto ? 'dialog' : undefined"
    @click="hasPhoto ? openDialog() : $emit('add-photo')">
    <span class="grid h-11 w-11 shrink-0 place-items-center rounded-xl bg-mint text-jade">
      <Camera class="h-5 w-5" />
    </span>
    <span class="min-w-0 flex-1">
      <span class="block text-sm font-bold text-ink">{{ ui.t.verifySelfie }}</span>
      <span v-if="auth.user.isFaceVerified" class="mt-0.5 flex items-center gap-1 text-xs text-jade">
        <BadgeCheck class="letter-verified h-4 w-4" />{{ ui.t.selfieVerified }}
      </span>
      <span v-else class="mt-0.5 block text-xs text-muted">{{ hasPhoto ? ui.t.selfieHint : ui.t.selfieBeforePhoto }}</span>
    </span>
    <span class="flex shrink-0 items-center gap-1 text-xs font-bold text-jade">
      {{ !hasPhoto ? ui.t.addProfilePhoto : auth.user.isFaceVerified ? ui.t.verifyAgain : ui.t.verifyAction }}
      <ChevronRight class="h-4 w-4" />
    </span>
  </button>

  <dialog ref="dialog" aria-labelledby="selfie-title" @close="stopCamera" @click.self="dialog.close()"
    class="fixed inset-x-0 bottom-0 top-auto mx-auto mb-0 max-h-[94dvh] w-full max-w-md overflow-auto rounded-t-3xl bg-cream p-0 text-ink shadow-xl backdrop:bg-black/50 sm:inset-0 sm:m-auto sm:rounded-3xl">
    <div class="space-y-4 p-5 pb-[max(1.25rem,env(safe-area-inset-bottom))]">
      <header class="flex items-center justify-between">
        <h3 id="selfie-title" class="text-lg font-bold">{{ ui.t.verifySelfie }}</h3>
        <button type="button" class="letter-action" :aria-label="ui.t.close" @click="dialog.close()">
          <X class="h-5 w-5" />
        </button>
      </header>
      <div v-show="status === 'ready'" class="relative aspect-square overflow-hidden rounded-2xl bg-ink">
        <video ref="video" autoplay playsinline muted class="h-full w-full object-cover"></video>
        <div class="pointer-events-none absolute inset-6 rounded-full border-2 border-dashed border-white/80"></div>
      </div>
      <div v-if="status !== 'ready'" role="status" class="flex items-center gap-3 rounded-2xl bg-linen p-4 text-sm text-muted">
        <CameraOff v-if="status === 'unavailable'" class="h-5 w-5 shrink-0" />
        <LoaderCircle v-else class="h-5 w-5 shrink-0 animate-spin" />
        {{ status === 'unavailable' ? ui.t.cameraUnavailable : ui.t.cameraStarting }}
      </div>
      <p class="text-sm leading-relaxed text-muted">{{ ui.t.selfieGuide }}</p>
      <p v-if="error" role="alert" class="text-sm text-rose-700">{{ error }}</p>
      <input ref="picker" type="file" accept="image/jpeg,image/png,image/webp" class="hidden" @change="selectFile" />
      <div class="flex gap-2">
        <button type="button" class="flex-1" :class="status === 'ready' ? 'letter-secondary' : 'letter-primary'"
          :disabled="verifying" @click="picker.click()">
          {{ verifying && status !== 'ready' ? ui.t.verificationBusy : ui.t.selfieChoose }}
        </button>
        <button v-if="status === 'ready'" type="button" class="letter-primary flex-1" @click="captureFrame" :disabled="verifying">
          {{ verifying ? ui.t.verificationBusy : ui.t.selfieCapture }}
        </button>
      </div>
    </div>
  </dialog>
</template>
