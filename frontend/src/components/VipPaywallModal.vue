<script setup>
import { ref } from 'vue';
import { useUiStore } from '@/stores/uiStore';
import { useAuthStore } from '@/stores/authStore';
import http from '@/api/http';
import { Crown, CheckCircle2, X, Sparkles, ShieldCheck } from 'lucide-vue-next';

const ui = useUiStore();
const auth = useAuthStore();
const selectedPlan = ref('quarterly_4499');
const loading = ref(false);

const plans = [
  {
    id: 'trial_7d',
    badge: '新客体验',
    title: '7 天免费试用',
    price: '$0.00',
    sub: '首周免费体验全部 VIP 权益，到期前随时可取消',
    highlight: false
  },
  {
    id: 'quarterly_4499',
    badge: '最受欢迎 · 差旅首选',
    title: '3 个月畅聊季卡',
    price: '$44.99',
    sub: '平均每月约 $15.00',
    highlight: true
  },
  {
    id: 'monthly_2495',
    badge: '短期灵活',
    title: '1 个月标准卡',
    price: '$24.95',
    sub: '适合短期赴胡志明 / 岘港度假破冰',
    highlight: false
  },
  {
    id: 'annual_9995',
    badge: '常驻/越侨超值',
    title: '12 个月尊享年卡',
    price: '$99.95',
    sub: '折合仅 $8.33/月 · 长期驻越外派首选',
    highlight: false
  }
];

const perks = [
  '无需等待发信倒计时，随时开始聊天',
  '发出的私信在对方收件箱优先置顶高亮（Top of Inbox）',
  '实时查看对方消息已读回执（Read Receipts）与解锁互换联系方式',
  '清晰解锁「谁看过我」「谁对我心动」全部高意向访客线索',
  '解锁真人蓝标、语音名片、外语能力等全部高级搜索筛选器',
  '专属隐身中心：隐藏在线状态、注册时间及无痕访问他人主页'
];

async function handleCheckout() {
  loading.value = true;
  try {
    const res = await http.post('/billing/create-checkout-session', {
      planId: selectedPlan.value
    });

    if (res.mode === 'STRIPE_HOSTED_REDIRECT' && res.checkoutUrl) {
      window.location.href = res.checkoutUrl;
      return;
    }

    if (res.user) {
      auth.applyOwnUser(res.user);
    } else {
      await auth.fetchMe();
    }
    ui.closePaywall();
    ui.notify('恭喜升级 VIP 会员！已解除发信冷却并解锁全部高级权益。', 'success');
  } catch (err) {
    ui.notify(err.message || '创建支付订单失败', 'error');
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <div
    v-if="ui.paywallOpen"
    @click.self="ui.closePaywall"
    class="fixed inset-0 z-50 bg-slate-950/70 backdrop-blur-sm flex items-end sm:items-center justify-center p-0 sm:p-4 overflow-y-auto"
  >
    <div role="dialog" aria-modal="true" aria-label="VIP 会员方案" @keydown.esc="ui.closePaywall"
      class="bg-cream rounded-t-3xl sm:rounded-3xl max-w-2xl w-full max-h-[93dvh] shadow-2xl border border-line flex flex-col overflow-hidden">
      <div class="bg-gradient-to-r from-pine via-jade to-[#35735b] p-5 sm:p-6 text-white relative shrink-0">
        <div class="sm:hidden flex justify-center -mt-2 mb-3">
          <span class="w-10 h-1 rounded-full bg-white/40"></span>
        </div>
        <button
          @click="ui.closePaywall" aria-label="关闭会员方案"
          class="absolute top-4 right-4 p-2 rounded-full bg-white/20 hover:bg-white/30 text-white"
        >
          <X class="w-5 h-5" />
        </button>

        <div class="flex items-center gap-2 text-[#ffefc8] text-xs font-bold uppercase tracking-wider mb-1">
          <Crown class="w-4 h-4" /> {{ ui.t.vipHeaderTag }}
        </div>
        <h2 class="text-2xl font-hoian-serif font-extrabold">{{ ui.t.vipHeaderTitle }}</h2>
        <p v-if="ui.paywallReason" class="mt-2 text-sm bg-black/20 rounded-xl px-3 py-2 border border-white/20">
          {{ ui.t.vipReasonPrefix }}{{ ui.paywallReason }}
        </p>
      </div>

      <div class="p-4 sm:p-6 space-y-4 sm:space-y-5 overflow-y-auto overscroll-contain flex-1 min-h-0">
        <div class="grid grid-cols-1 sm:grid-cols-2 gap-3">
          <button type="button" :aria-pressed="selectedPlan === plan.id"
            v-for="plan in plans"
            :key="plan.id"
            @click="selectedPlan = plan.id"
            class="text-left cursor-pointer rounded-2xl p-4 border-2 transition relative active:scale-[0.99]"
            :class="selectedPlan === plan.id
              ? 'border-jade bg-mint/75 shadow-sm'
              : 'border-line/85 bg-paper hover:border-jade/40 hover:bg-cream'"
          >
            <span
              class="inline-block text-[11px] font-bold px-2.5 py-0.5 rounded-full mb-1.5"
              :class="plan.highlight ? 'bg-jade text-white' : 'bg-linen text-muted'"
            >
              {{ plan.badge }}
            </span>
            <div class="flex flex-wrap items-baseline justify-between gap-2">
              <h3 class="font-bold text-ink">{{ plan.title }}</h3>
              <span class="text-xl font-extrabold text-jade tabular-nums">{{ plan.price }}</span>
            </div>
            <p class="text-xs text-muted mt-1">{{ plan.sub }}</p>
          </button>
        </div>

        <div class="bg-paper rounded-2xl p-4 border border-line space-y-2">
          <div v-for="(perk, idx) in perks" :key="idx" class="flex items-start gap-2 text-xs sm:text-sm text-ink">
            <CheckCircle2 class="w-4 h-4 text-jade shrink-0 mt-0.5" />
            <span>{{ perk }}</span>
          </div>
        </div>
      </div>

      <div class="px-4 pt-3 pb-[max(0.875rem,env(safe-area-inset-bottom))] sm:px-6 sm:py-4 bg-cream/95 backdrop-blur border-t border-line flex flex-col sm:flex-row items-center justify-between gap-2.5 shrink-0">
        <div class="flex items-center gap-1.5 text-[11px] sm:text-xs text-muted">
          <ShieldCheck class="w-4 h-4 text-jade shrink-0" />
          未配置支付密钥时仅模拟开通。使用 Stripe 时请在收银台核对金额和续费周期。
        </div>
        <button
          @click="handleCheckout"
          :disabled="loading"
          class="w-full sm:w-auto shrink-0 min-h-[46px] px-7 py-3 rounded-2xl bg-jade hover:bg-pine text-white font-bold shadow-md hover:opacity-95 flex items-center justify-center gap-2"
        >
          <Sparkles class="w-4 h-4" />
          {{ loading ? ui.t.vipCheckoutLoading : ui.t.vipCheckoutBtn }}
        </button>
      </div>
    </div>
  </div>
</template>
