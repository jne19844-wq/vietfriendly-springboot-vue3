<script setup>
import { computed, onUnmounted, ref } from 'vue';
import { useRoute } from 'vue-router';
import { LocateFixed, LoaderCircle, Navigation, MapPinOff } from 'lucide-vue-next';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import { distanceOptions, requestLocationCell } from '@/api/nearby';
import http from '@/api/http';

defineProps({ radius: Number });
defineEmits(['radius']);
const auth = useAuthStore();
const ui = useUiStore();
const route = useRoute();
const busy = ref('');
const error = ref('');
const active = computed(() => Boolean(auth.user?.nearbyUntil));
const expires = computed(() => active.value ? new Date(auth.user.nearbyUntil).toLocaleString(ui.lang, {
  month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit'
}) : '');
let disposed = false;
onUnmounted(() => { disposed = true; });

async function updateLocation(remove = false) {
  if (busy.value) return;
  if (!auth.isLoggedIn) {
    ui.openAuthPrompt(ui.t.nearbyLogin, route.fullPath);
    return;
  }
  const session = auth.token;
  busy.value = remove ? 'remove' : 'locate';
  error.value = '';
  try {
    const cell = remove ? null : await requestLocationCell();
    if (disposed || session !== auth.token) return;
    const user = remove ? await http.delete('/profile/nearby') : await http.put('/profile/nearby', cell);
    auth.applyOwnUser(user);
    ui.notify(remove ? ui.t.nearbyRemoved : ui.t.nearbyUpdated, 'success');
  } catch (e) {
    if (disposed || session !== auth.token) return;
    if (e.code === 1) error.value = ui.t.nearbyDenied;
    else if (e.message === 'unsupported') error.value = ui.t.nearbyUnavailable;
    else if (e.httpStatus) error.value = e.message;
    else error.value = ui.t.nearbyFailed;
  } finally {
    busy.value = '';
  }
}
</script>

<template>
  <section class="hoian-card space-y-3 p-3.5 sm:p-4" :aria-label="ui.t.tabNearby">
    <div class="flex flex-col gap-3 sm:flex-row sm:items-center">
      <div class="flex min-w-0 flex-1 items-start gap-3">
        <span class="grid h-10 w-10 shrink-0 place-items-center rounded-xl bg-mint text-jade">
          <Navigation class="h-5 w-5" />
        </span>
        <div>
          <h2 class="text-sm font-bold text-ink">{{ active ? ui.t.nearestFirst : ui.t.nearbyTitle }}</h2>
          <p class="mt-1 text-xs leading-relaxed text-muted">
            {{ active ? ui.t.nearbyExpires + ' ' + expires : ui.t.nearbyConsent }}
          </p>
        </div>
      </div>
      <div class="flex flex-wrap gap-2">
        <button type="button" :disabled="!!busy" @click="updateLocation()"
          :class="active ? 'letter-secondary px-3 text-jade' : 'letter-primary w-full sm:w-auto'">
          <LoaderCircle v-if="busy === 'locate'" class="h-4 w-4 animate-spin" />
          <LocateFixed v-else class="h-4 w-4" />
          {{ busy === 'locate' ? ui.t.nearbyLocating : !auth.isLoggedIn ? ui.t.loginBtnShort : active ? ui.t.nearbyRefresh : ui.t.nearbyEnable }}
        </button>
        <button v-if="active" type="button" :disabled="!!busy" @click="updateLocation(true)"
          class="letter-action px-2 text-xs text-muted">
          <MapPinOff class="h-4 w-4" />{{ ui.t.nearbyOff }}
        </button>
      </div>
    </div>
    <p v-if="error" role="alert" class="text-sm text-rose-700">{{ error }}</p>
    <div v-if="active" role="group" :aria-label="ui.t.distance" class="flex flex-wrap items-center gap-1.5 border-t border-line pt-3">
      <button v-for="km in [null, ...distanceOptions]" :key="km || 'all'" type="button"
        :aria-pressed="radius === km" @click="$emit('radius', km)"
        class="min-h-9 rounded-xl border px-3 text-xs font-bold transition-colors"
        :class="radius === km ? 'border-jade bg-jade text-white' : 'border-line text-muted hover:border-jade hover:text-jade'">
        {{ km ? '≤ ' + km + ' km' : ui.t.anyDistance }}
      </button>
    </div>
  </section>
</template>
