<script setup>
import { computed, ref } from 'vue';
import { CalendarDays, Crown, EyeOff, Footprints, LoaderCircle, LockKeyhole, RotateCcw, ShieldCheck } from 'lucide-vue-next';
import http from '@/api/http';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';

const auth = useAuthStore();
const ui = useUiStore();
const saving = ref('');
const props = defineProps({ hideDemo: Boolean });
const demoTools = import.meta.env.DEV && !props.hideDemo;
const t = computed(() => ui.t.settings);
const options = computed(() => [
  { key: 'stealthOnline', icon: EyeOff, title: t.value.privateOnline, detail: t.value.privateOnlineHelp },
  { key: 'stealthRegDate', icon: CalendarDays, title: t.value.privateDate, detail: t.value.privateDateHelp },
  { key: 'stealthFootprint', icon: Footprints, title: t.value.privateVisit, detail: t.value.privateVisitHelp }
]);

async function toggle(option) {
  if (saving.value) return;
  if (!auth.isVip) return ui.openPaywall(option.title + ' · ' + t.value.premium);
  const payload = Object.fromEntries(options.value.map(({ key }) => [key, !!auth.user[key]]));
  payload[option.key] = !payload[option.key];
  saving.value = option.key;
  try {
    auth.applyOwnUser(await http.put('/profile/stealth', payload));
    ui.notify(t.value.saved, 'success');
  } catch (err) {
    ui.notify(err.message || t.value.error, 'error');
  } finally {
    saving.value = '';
  }
}

async function downgradeDemo() {
  if (!window.confirm('确定切回免费会员吗？VIP 隐私设置将关闭。')) return;
  try {
    auth.applyOwnUser(await http.post('/billing/demo-downgrade'));
    ui.notify('已切回免费账号', 'info');
  } catch (err) {
    ui.notify(err.message || '切换失败', 'error');
  }
}
</script>

<template>
  <section class="hoian-card privacy-settings p-4 pb-1 sm:rounded-3xl sm:p-5 sm:pb-2" aria-labelledby="privacy-heading">
    <header class="mb-1 flex items-center justify-between gap-3">
      <h2 id="privacy-heading" class="flex items-center gap-2 text-base font-bold text-ink">
        <ShieldCheck class="h-5 w-5 text-jade" />{{ t.privacy }}
      </h2>
      <span class="inline-flex items-center gap-1.5 rounded-full bg-[#fbebc9] px-2.5 py-1 text-xs font-bold text-[#955410]">
        <Crown class="h-3.5 w-3.5" />{{ auth.isVip ? 'VIP' : t.premium }}
      </span>
    </header>
    <div class="divide-y divide-line/70">
      <button v-for="option in options" :key="option.key" type="button"
        :role="auth.isVip ? 'switch' : undefined" :aria-checked="auth.isVip ? !!auth.user[option.key] : undefined"
        :aria-label="option.title" :aria-describedby="option.key" :disabled="!!saving"
        @click="toggle(option)" class="group flex min-h-[72px] w-full items-center gap-3 py-3 text-left">
        <span class="grid h-9 w-9 shrink-0 place-items-center rounded-xl bg-mint/70 text-jade transition group-hover:bg-mint">
          <component :is="option.icon" class="h-[18px] w-[18px]" />
        </span>
        <span class="min-w-0 flex-1">
          <span class="block text-sm font-bold leading-5 text-ink">{{ option.title }}</span>
          <span :id="option.key" class="mt-0.5 block text-xs leading-5 text-muted">{{ option.detail }}</span>
        </span>
        <span v-if="auth.isVip" aria-hidden="true" class="flex h-6 w-11 shrink-0 items-center rounded-full px-[3px] transition-colors"
          :class="auth.user[option.key] ? 'bg-jade' : 'bg-[#c6c9be]'">
          <span class="grid h-[18px] w-[18px] place-items-center rounded-full bg-white shadow-sm transition-transform"
            :class="{ 'translate-x-5': auth.user[option.key] }">
            <LoaderCircle v-if="saving === option.key" class="h-3 w-3 animate-spin text-jade" />
          </span>
        </span>
        <span v-else class="grid h-9 w-9 shrink-0 place-items-center rounded-xl bg-[#fcf2dc] text-[#955410]">
          <LockKeyhole class="h-4 w-4" />
        </span>
      </button>
    </div>
    <details v-if="demoTools && auth.isVip && !auth.isAdmin" class="border-t border-line/70 text-xs text-muted">
      <summary class="cursor-pointer py-3">开发测试</summary>
      <button type="button" :disabled="!!saving" @click="downgradeDemo" class="letter-secondary mb-2 w-full text-xs">
        <RotateCcw class="h-3.5 w-3.5" />切回免费会员
      </button>
    </details>
  </section>
</template>
