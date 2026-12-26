<script setup>
import { ref } from 'vue';
import { useRouter } from 'vue-router';
import { useAuthStore } from '@/stores/authStore';
import { useUiStore } from '@/stores/uiStore';
import { ShieldCheck, Lock, Mail, Eye, EyeOff, ArrowRight, ExternalLink } from 'lucide-vue-next';

const router = useRouter();
const auth = useAuthStore();
const ui = useUiStore();

const email = ref('');
const password = ref('');
const showPassword = ref(false);
const loading = ref(false);
const errorText = ref('');

async function submitAdminLogin() {
  if (loading.value) return;
  errorText.value = '';
  loading.value = true;
  try {
    const user = await auth.login(email.value.trim(), password.value);
    if (!user) return;
    if (user.role !== 'ADMIN') {
      auth.logout();
      errorText.value = '该账号没有管理后台权限，请使用管理员账号登录。';
      return;
    }
    ui.notify(`管理员 ${user.nickname} 已安全登录控制台`, 'success');
    router.replace('/admin');
  } catch (err) {
    errorText.value = err.message || '账号或密码不正确';
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <div class="min-h-screen bg-slate-950 text-slate-100 flex flex-col justify-between p-4 sm:p-8">
    <header class="max-w-6xl w-full mx-auto flex items-center justify-between">
      <div class="flex items-center gap-2.5">
        <div class="w-9 h-9 rounded-xl bg-indigo-600 text-white grid place-items-center shadow-lg shadow-indigo-600/30">
          <ShieldCheck class="w-5 h-5" />
        </div>
        <div>
          <div class="font-extrabold tracking-tight text-sm text-white">VietFriendly Admin</div>
          <div class="text-[11px] text-slate-400">运营与风控管理控制台</div>
        </div>
      </div>
      <a
        href="/browse"
        target="_blank"
        rel="noopener"
        class="inline-flex items-center gap-1.5 text-xs font-semibold text-slate-400 hover:text-white transition"
      >
        前往前台首页 <ExternalLink class="w-3.5 h-3.5" />
      </a>
    </header>

    <main class="w-full max-w-md mx-auto my-8">
      <div class="bg-slate-900 border border-slate-800 rounded-3xl p-6 sm:p-8 shadow-2xl space-y-6">
        <div class="space-y-1.5">
          <div class="inline-flex items-center gap-1.5 px-2.5 py-1 rounded-full bg-indigo-500/15 border border-indigo-500/30 text-indigo-300 text-[11px] font-bold">
            <Lock class="w-3 h-3" /> 内部管理通道 · ROLE_ADMIN
          </div>
          <h1 class="text-2xl font-extrabold text-white pt-1">管理员登录</h1>
          <p class="text-xs text-slate-400">
            请使用拥有管理员权限的邮箱账号登录平台运营、会员治理与反诈风控系统。
          </p>
        </div>

        <div
          v-if="errorText"
          class="rounded-xl bg-rose-500/15 border border-rose-500/30 text-rose-200 px-3.5 py-2.5 text-xs font-medium"
        >
          {{ errorText }}
        </div>

        <form @submit.prevent="submitAdminLogin" class="space-y-4">
          <div>
            <label for="admin-email" class="block text-xs font-bold text-slate-300 mb-1.5">管理员邮箱</label>
            <div class="relative">
              <Mail class="w-4 h-4 text-slate-500 absolute left-3.5 top-3.5" />
              <input
                id="admin-email"
                v-model.trim="email"
                type="email"
                required
                autocomplete="username"
                placeholder="admin@demo.com"
                class="w-full h-11 rounded-xl bg-slate-950 border border-slate-700 focus:border-indigo-500 focus:outline-none pl-10 pr-4 text-sm text-white placeholder:text-slate-600"
              />
            </div>
          </div>

          <div>
            <label for="admin-password" class="block text-xs font-bold text-slate-300 mb-1.5">登录密码</label>
            <div class="relative">
              <Lock class="w-4 h-4 text-slate-500 absolute left-3.5 top-3.5" />
              <input
                id="admin-password"
                v-model="password"
                :type="showPassword ? 'text' : 'password'"
                required
                autocomplete="current-password"
                placeholder="请输入管理员密码"
                class="w-full h-11 rounded-xl bg-slate-950 border border-slate-700 focus:border-indigo-500 focus:outline-none pl-10 pr-11 text-sm text-white placeholder:text-slate-600"
              />
              <button
                type="button"
                @click="showPassword = !showPassword"
                :aria-label="showPassword ? '隐藏密码' : '显示密码'"
                class="absolute inset-y-0 right-1 px-3 text-slate-400 hover:text-slate-200"
              >
                <component :is="showPassword ? EyeOff : Eye" class="w-4 h-4" />
              </button>
            </div>
          </div>

          <button
            type="submit"
            :disabled="loading"
            class="w-full h-11 rounded-xl bg-indigo-600 hover:bg-indigo-500 disabled:opacity-60 text-white font-bold text-sm flex items-center justify-center gap-2 shadow-lg shadow-indigo-600/25 transition"
          >
            {{ loading ? '正在验证权限…' : '登录管理控制台' }}
            <ArrowRight class="w-4 h-4" />
          </button>
        </form>
      </div>
    </main>

    <footer class="max-w-6xl w-full mx-auto text-center text-[11px] text-slate-500">
      VietFriendly Trust &amp; Operations Console · 仅限授权运营与风控人员访问
    </footer>
  </div>
</template>
