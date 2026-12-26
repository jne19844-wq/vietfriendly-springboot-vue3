export function showTime(message, previous) {
  if (!message.createdAt) return false;
  return !previous?.createdAt || Date.parse(message.createdAt) - Date.parse(previous.createdAt) >= 300_000;
}

export function chatTime(value, t, lang, detailed = false, now = new Date()) {
  const date = new Date(value);
  if (!value || Number.isNaN(date.getTime())) return '';
  const previous = new Date(now);
  previous.setDate(now.getDate() - 1);
  const clock = date.toLocaleTimeString(lang, { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' });
  if (date.toDateString() === now.toDateString()) return detailed ? t.today + '　' + clock : clock;
  const day = date.toDateString() === previous.toDateString() ? t.yesterday
    : date.toLocaleDateString(lang, { month: 'numeric', day: 'numeric', year: now.getFullYear() === date.getFullYear() ? undefined : 'numeric' });
  return detailed ? day + '　' + clock : day;
}

export function filterConversations(list, tab, search) {
  const normalize = text => text.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '').replace(/đ/g, 'd');
  const query = normalize(search.trim());
  return list.filter(item => (tab !== 'unread' || item.unreadCount > 0)
    && (!query || [item.partnerNickname, item.partnerUsername, item.lastMessagePreview]
      .some(value => value && normalize(value).includes(query))));
}
