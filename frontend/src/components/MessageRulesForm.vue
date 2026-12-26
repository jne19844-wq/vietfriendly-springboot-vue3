<script setup>
import { computed, ref, watch } from 'vue';
import { Check, Mail, RotateCcw, UserRound } from 'lucide-vue-next';
import { useUiStore } from '@/stores/uiStore';
import http from '@/api/http';
import { messageRules, ruleError, rulePreview, ruleRows } from '@/api/messageRules';

const props = defineProps({ rules: { type: Object, required: true } });
const emit = defineEmits(['saved']);
const ui = useUiStore();
const saved = computed(() => messageRules(props.rules));
const draft = ref({ ...saved.value });
const saving = ref(false);
const changes = computed(() => Object.entries(draft.value).filter(([key, value]) => value !== saved.value[key]));
const dirty = computed(() => changes.value.length > 0);
const rows = computed(() => ruleRows.map(row => {
  const limit = draft.value[row.limit];
  const interval = draft.value[row.interval];
  return { ...row, error: ruleError(limit, interval), example: rulePreview(limit, interval) };
}));

// A refreshed dashboard must not discard an administrator's unsaved edits.
watch(saved, (current, previous) => {
  for (const key of Object.keys(current)) {
    if (draft.value[key] === previous[key]) draft.value[key] = current[key];
  }
});

async function save() {
  if (saving.value || !dirty.value || rows.value.some(row => row.error)) return;
  saving.value = true;
  try {
    const rules = await http.put('/admin/rules', Object.fromEntries(changes.value));
    draft.value = messageRules(rules);
    emit('saved', rules);
    ui.notify('免费发信规则已生效', 'success');
  } catch (error) {
    ui.notify(error.message || '保存失败，修改已保留', 'error');
  } finally {
    saving.value = false;
  }
}
</script>

<template>
  <form class="message-rules min-w-0 rounded-2xl border border-slate-200 bg-white p-4 sm:p-5" @submit.prevent="save">
    <header class="flex flex-wrap items-center gap-2">
      <span class="grid h-8 w-8 place-items-center rounded-xl bg-indigo-50 text-indigo-600"><Mail class="h-4 w-4" /></span>
      <h2 class="text-base font-extrabold text-slate-900">免费发信规则</h2>
      <span v-if="dirty" class="rounded-full bg-amber-50 px-2 py-1 text-xs font-semibold text-amber-800">尚未保存</span>
    </header>
    <p class="mb-4 mt-2 text-sm leading-6 text-slate-600">
      按发信人性别设置。给每位联系人单独计数，换人发信无需等待。
    </p>
    <div class="space-y-3 md:space-y-0 md:overflow-hidden md:rounded-xl md:border md:border-slate-200">
      <div class="rule-grid hidden bg-slate-50 px-4 py-2.5 text-xs font-bold text-slate-600 md:grid" aria-hidden="true">
        <span>发信人</span><span>每人免费上限</span><span>下条消息间隔</span><span>效果预览</span>
      </div>
      <div v-for="row in rows" :key="row.limit"
        class="rule-grid grid rounded-xl border border-slate-200 p-3.5 md:rounded-none md:border-0 md:border-t md:p-4">
        <div class="col-span-2 flex items-center gap-2 text-sm font-bold text-slate-800 md:col-span-1">
          <UserRound class="h-4 w-4 text-slate-500" />{{ row.sender }}
        </div>
        <label v-for="field in [row.limit, row.interval]" :key="field" class="min-w-0">
          <span class="mb-1.5 block text-xs font-semibold text-slate-600 md:sr-only">
            <span class="sr-only">{{ row.sender }}</span>{{ field === row.limit ? '每人免费上限' : '下条消息间隔' }}
          </span>
          <span class="flex min-w-0 items-center gap-1 rounded-lg border border-slate-300 bg-white px-3 focus-within:border-indigo-500 focus-within:ring-2 focus-within:ring-indigo-100">
            <input :name="field" v-model.number="draft[field]" :disabled="saving" required type="number" inputmode="numeric"
              min="0" :max="field === row.limit ? 100 : 3600" step="1"
              class="h-11 w-full min-w-0 bg-transparent text-base font-semibold tabular-nums text-slate-900 outline-none md:h-10 md:text-sm" />
            <span class="shrink-0 text-xs text-slate-500" aria-hidden="true">{{ field === row.limit ? '条' : '秒' }}</span>
          </span>
        </label>
        <p aria-live="polite" class="col-span-2 rounded-lg bg-slate-50 px-2.5 py-2 text-sm leading-5 md:col-span-1 md:bg-transparent md:p-0"
          :class="row.error ? 'text-rose-700' : 'text-slate-700'">{{ row.error || row.example }}</p>
      </div>
    </div>
    <div class="mt-4 flex flex-wrap items-center justify-between gap-3">
      <div class="text-xs leading-5 text-slate-500">
        <p>上限 0 表示不限条数，间隔 0 表示无需等待。等待结束不会恢复已用条数。</p>
        <p>VIP 和试用会员不受以上限制。</p>
      </div>
      <div class="flex w-full items-center justify-end gap-2 sm:w-auto">
        <button type="button" :disabled="saving || !dirty" @click="draft = { ...saved }"
          class="inline-flex min-h-11 items-center justify-center gap-1.5 rounded-xl px-3 text-sm font-semibold text-slate-600 hover:bg-slate-50 disabled:opacity-50">
          <RotateCcw class="h-4 w-4" />还原
        </button>
        <button type="submit" :disabled="saving || !dirty || rows.some(row => row.error)"
          class="inline-flex min-h-11 flex-1 items-center justify-center gap-1.5 rounded-xl bg-indigo-600 px-4 text-sm font-bold text-white hover:bg-indigo-700 disabled:cursor-default disabled:bg-slate-200 disabled:text-slate-500 sm:flex-none">
          <Check class="h-4 w-4" />{{ saving ? '保存中…' : '保存发信规则' }}
        </button>
      </div>
    </div>
  </form>
</template>

<style scoped>
.rule-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; align-items: center; }
@media (min-width: 768px) {
  .rule-grid { grid-template-columns: minmax(76px, .7fr) minmax(108px, 1fr) minmax(108px, 1fr) minmax(175px, 2.4fr); gap: 20px; }
}
</style>
