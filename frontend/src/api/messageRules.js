export const ruleRows = [
  { sender: '男性', limit: 'freeMaleMessageLimit', interval: 'maleCooldownSeconds' },
  { sender: '女性', limit: 'freeFemaleMessageLimit', interval: 'femaleCooldownSeconds' }
];

export function messageRules(rules) {
  const fields = {};
  for (const row of ruleRows) {
    fields[row.limit] = rules[row.limit];
    fields[row.interval] = rules[row.interval] ?? rules.cooldownSeconds;
  }
  return fields;
}

export function ruleError(limit, interval) {
  if (!Number.isInteger(limit) || limit < 0 || limit > 100) return '请填写 0 到 100 之间的整数条数';
  if (!Number.isInteger(interval) || interval < 0 || interval > 3600) return '请填写 0 到 3600 之间的整数秒数';
  return '';
}

export function rulePreview(limit, interval) {
  if (ruleError(limit, interval)) return '';
  if (limit === 1) return '每人仅 1 条，等待后也不能再发。';
  const count = limit ? `每人最多 ${limit} 条` : '不限条数';
  if (!interval) return count + '，可连续发送。';
  const minutes = Math.floor(interval / 60);
  const seconds = interval % 60;
  const duration = [minutes && minutes + ' 分钟', seconds && seconds + ' 秒'].filter(Boolean).join(' ');
  return count + '，间隔 ' + duration + '。';
}
