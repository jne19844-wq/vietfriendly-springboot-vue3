import { computed, ref, watch, onMounted, onUnmounted, onActivated, onDeactivated } from 'vue';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import http from '@/api/http';
import { secondsLeft, sendStatusFor } from '@/api/sendStatus';

export function useLetter(getReceiverId) {
  const auth = useAuthStore();
  const ui = useUiStore();
  const receiverId = computed(() => Number(getReceiverId()) || null);
  const sending = ref(false);
  const status = ref(null);
  const cooldown = ref(0);
  const previewUrl = ref('');
  let attachment = null;
  let timer;
  let request = 0;
  let active = true;

  function applyStatus(data) {
    const next = sendStatusFor(receiverId.value, data);
    if (data && !next) return;
    ++request;
    clearInterval(timer);
    status.value = next;
    function tick() {
      cooldown.value = secondsLeft(next);
      if (!cooldown.value) clearInterval(timer);
    }
    tick();
    if (cooldown.value) timer = setInterval(tick, 1000);
  }

  async function refreshStatus() {
    if (!active || !auth.isLoggedIn || !receiverId.value) return;
    const current = ++request;
    try {
      const data = await http.get('/chat/send-status/' + receiverId.value);
      if (current === request) applyStatus(data);
      return data;
    } catch {
      // The send endpoint still enforces and returns the latest rules.
      return null;
    }
  }

  function removePhoto() {
    if (previewUrl.value) URL.revokeObjectURL(previewUrl.value);
    previewUrl.value = '';
    attachment = null;
  }

  function selectPhoto(event) {
    const file = event.target.files?.[0];
    event.target.value = '';
    if (!file || sending.value || !receiverId.value) return;
    removePhoto();
    previewUrl.value = URL.createObjectURL(file);
    attachment = { file, mediaUrl: null };
  }

  watch([receiverId, () => auth.token], () => {
    removePhoto();
    applyStatus(null);
    refreshStatus();
  }, { immediate: true, flush: 'sync' });
  watch(() => auth.user?.isVip, () => { applyStatus(null); refreshStatus(); });
  onMounted(() => window.addEventListener('focus', refreshStatus));
  onDeactivated(() => { active = false; applyStatus(null); });
  onActivated(() => {
    if (!active) {
      active = true;
      refreshStatus();
    }
  });
  onUnmounted(() => {
    active = false;
    ++request;
    clearInterval(timer);
    removePhoto();
    window.removeEventListener('focus', refreshStatus);
  });

  async function sendLetter(content) {
    const id = receiverId.value;
    const token = auth.token;
    const photo = attachment;
    const text = content.trim();
    if (sending.value || !id || !auth.isLoggedIn || (!text && !photo)) return;
    const isCurrent = () => active && token === auth.token && id === receiverId.value;
    sending.value = true;
    try {
      if (photo && !photo.mediaUrl) {
        // Recheck before uploading a private attachment. Never upload on file selection.
        const latest = await refreshStatus();
        if (!isCurrent() || photo !== attachment) return;
        const check = sendStatusFor(id, latest);
        if (!check) return void ui.notify(ui.t.sendFailed, 'error');
        if (check.limitReached) return void ui.openPaywall(ui.t.trialEnd);
        if (secondsLeft(check)) return;
        const form = new FormData();
        form.append('file', photo.file);
        const upload = await http.post('/media/upload-chat-image', form);
        if (!isCurrent() || photo !== attachment) return;
        photo.mediaUrl = upload.mediaUrl;
      }
      const result = await http.post('/chat/messages', {
        receiverId: id,
        content: text || ui.t.sharedPhoto,
        mediaUrl: photo?.mediaUrl || null
      });
      if (isCurrent()) {
        if (photo && attachment === photo) removePhoto();
        applyStatus(result.sendStatus);
        if (result.riskWarningTriggered) ui.notify('消息涉及转账或指定场所，请留意防诈提醒。', 'error');
      }
      if (active && token === auth.token) return result;
    } catch (error) {
      if (!isCurrent()) return;
      if (error.sendStatus) applyStatus(error.sendStatus);
      if (error.code === 'VIP_MESSAGE_REQUIRED') ui.openPaywall(ui.t.trialEnd);
      else if (error.code === 'CONTACT_INTERCEPTED') ui.openPaywall(error.message);
      else if (error.code !== 'COOLDOWN_ACTIVE' || !cooldown.value) ui.notify(error.message || ui.t.sendFailed, 'error');
    } finally {
      sending.value = false;
    }
  }

  return { status, cooldown, refreshStatus, sendLetter, sending, previewUrl, selectPhoto, removePhoto };
}
