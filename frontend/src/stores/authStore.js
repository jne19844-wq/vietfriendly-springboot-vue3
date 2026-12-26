import { defineStore } from 'pinia';
import { ref, computed, watch } from 'vue';
import http from '@/api/http';
import { useUiStore } from './uiStore';
import { openChatSocket } from '@/api/chatSocket';

export const useAuthStore = defineStore('auth', () => {
  const token = ref(localStorage.getItem('vf_jwt_token') || '');
  const user = ref(null);
  const wsConnected = ref(false);
  const incomingListeners = new Set();

  let closeSocket = null;
  let sessionVersion = 0;

  const isLoggedIn = computed(() => Boolean(token.value && user.value));
  const isVip = computed(() => Boolean(user.value?.isVip));
  const isAdmin = computed(() => user.value?.role === 'ADMIN');
  const faceNow = ref(Date.now());
  const faceVerificationPending = computed(() =>
    isLoggedIn.value && !isAdmin.value && Boolean(user.value?.requireFaceVerification) && !user.value?.isFaceVerified
  );
  const faceVerificationDeadlineMs = computed(() => {
    const epochMs = user.value?.faceVerificationDeadlineMs;
    if (typeof epochMs === 'number' && Number.isFinite(epochMs)) return epochMs;
    const raw = user.value?.faceVerificationDeadline;
    if (!raw) return null;
    const parsed = Date.parse(raw);
    return Number.isFinite(parsed) ? parsed : null;
  });
  const faceVerificationRemainingMs = computed(() => {
    if (!faceVerificationPending.value) return 0;
    if (user.value?.faceVerificationExpired) return 0;
    const deadline = faceVerificationDeadlineMs.value;
    if (deadline == null) return 0;
    return Math.max(0, deadline - faceNow.value);
  });
  const faceVerificationCountdown = computed(() => {
    const totalSec = Math.ceil(faceVerificationRemainingMs.value / 1000);
    if (totalSec <= 0) return '00:00:00';
    const days = Math.floor(totalSec / 86400);
    const hours = Math.floor((totalSec % 86400) / 3600);
    const mins = Math.floor((totalSec % 3600) / 60);
    const secs = totalSec % 60;
    const pad = (n) => String(n).padStart(2, '0');
    return days > 0 ? `${days}天 ${pad(hours)}:${pad(mins)}:${pad(secs)}` : `${pad(hours)}:${pad(mins)}:${pad(secs)}`;
  });
  const needsFaceVerification = computed(() =>
    faceVerificationPending.value && (Boolean(user.value?.faceVerificationExpired) || faceVerificationRemainingMs.value <= 0)
  );
  const inFaceVerificationGrace = computed(() =>
    faceVerificationPending.value && !needsFaceVerification.value
  );

  watch(inFaceVerificationGrace, (active, _, onCleanup) => {
    if (!active) return;
    faceNow.value = Date.now();
    const timer = setInterval(() => {
      faceNow.value = Date.now();
    }, 1000);
    onCleanup(() => clearInterval(timer));
  }, { immediate: true });

  // Expire the UI even when the user leaves the page open overnight.
  watch(() => user.value?.nearbyUntil, (until, _, onCleanup) => {
    if (!until) return;
    const timer = setTimeout(() => {
      if (user.value?.nearbyUntil === until) user.value.nearbyUntil = null;
    }, Math.max(0, until - Date.now()));
    onCleanup(() => clearTimeout(timer));
  });

  function applyOwnUser(userData) {
    user.value = userData;
  }

  async function signIn(path, payload) {
    const version = ++sessionVersion;
    const res = await http.post(path, payload);
    if (version !== sessionVersion) return null;
    if (path === '/auth/social/exchange' && res.pendingToken) return res;
    if (!res.token || !res.user) throw new Error('登录信息不完整');
    token.value = res.token;
    localStorage.setItem('vf_jwt_token', res.token);
    applyOwnUser(res.user);
    connectWebSocket();
    return res.user;
  }

  const login = (email, password) => signIn('/auth/login', { email, password });
  const register = payload => signIn('/auth/register', payload);

  async function fetchMe() {
    if (!token.value) return null;
    const version = sessionVersion;
    try {
      const me = await http.get('/auth/me');
      if (version !== sessionVersion) return null;
      applyOwnUser(me);
      if (!closeSocket) connectWebSocket();
      return me;
    } catch (err) {
      if (version === sessionVersion && [401, 403].includes(err.httpStatus)) logout();
      return null;
    }
  }

  function logout() {
    const previousToken = token.value;
    sessionVersion++;
    closeSocket?.();
    closeSocket = null;
    token.value = '';
    user.value = null;
    localStorage.removeItem('vf_jwt_token');
    if (previousToken) {
      fetch('/api/auth/logout', {
        method: 'POST',
        headers: { Authorization: `Bearer ${previousToken}` },
        keepalive: true
      }).catch(() => {});
    }
  }

  function connectWebSocket() {
    closeSocket?.();
    if (!token.value) return;
    const proto = window.location.protocol === 'https:' ? 'wss' : 'ws';
    const wsBase = import.meta.env.VITE_WS_URL || `${proto}://${window.location.host}/ws/chat`;
    closeSocket = openChatSocket(`${wsBase}?token=${encodeURIComponent(token.value)}`, {
      onStatus(online) { wsConnected.value = online; },
      onEvent(event) {
        if (event.type === 'SESSION_EXPIRED') {
          logout();
          window.location.replace('/login');
          return;
        }
        if (event.type === 'NEW_MESSAGE' && user.value) {
          user.value.unreadCount = (user.value.unreadCount || 0) + 1;
          if (user.value.messageAlerts && window.location.pathname !== '/chat/' + event.message?.senderId) {
            const ui = useUiStore();
            ui.notify(ui.t.settings.received, 'info');
          }
        }
        if (event.type === 'RECONNECTED' && !incomingListeners.size) {
          const version = sessionVersion;
          http.get('/auth/me').then(me => {
            if (version === sessionVersion && user.value) user.value.unreadCount = me.unreadCount;
          }).catch(() => {});
        }
        incomingListeners.forEach(fn => fn(event));
      }
    });
  }

  function onWsEvent(callback) {
    incomingListeners.add(callback);
    return () => incomingListeners.delete(callback);
  }

  function sendWsEvent(payload) {
    return Boolean(closeSocket?.send?.(payload));
  }

  return {
    token,
    user,
    wsConnected,
    isLoggedIn,
    isVip,
    isAdmin,
    faceVerificationPending,
    faceVerificationRemainingMs,
    faceVerificationCountdown,
    inFaceVerificationGrace,
    needsFaceVerification,
    login,
    register,
    exchangeSocial: payload => signIn('/auth/social/exchange', payload),
    registerSocial: payload => signIn('/auth/social/register', payload),
    linkSocial: payload => signIn('/auth/social/link', payload),
    fetchMe,
    logout,
    applyOwnUser,
    onWsEvent,
    sendWsEvent
  };
});
