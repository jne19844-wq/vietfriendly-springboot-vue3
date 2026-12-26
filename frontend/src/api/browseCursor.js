// Keep a short list fully visible. Larger lists retain both ends and the current page.
export function buildPageNumbers(current, total) {
  const range = (first, count) => Array.from({ length: count }, (_, i) => first + i);
  if (total <= 7) return range(1, total);
  if (current <= 4) return [...range(1, 5), null, total];
  if (current >= total - 3) return [1, null, ...range(total - 4, 5)];
  return [1, null, current - 1, current, current + 1, null, total];
}

export function parsePrevtimes(raw) {
  if (!raw) return [];
  const text = Array.isArray(raw) ? raw.join(',') : String(raw);
  return text
    .split(',')
    .map((part) => Number.parseInt(part.trim(), 10))
    .filter((num) => Number.isFinite(num) && num > 0);
}

export function serializePrevtimes(list) {
  if (!Array.isArray(list) || !list.length) return undefined;
  return list.join(',');
}

export function buildNextCursor({ starttime, nextStarttime, nextStartId, prevtimes }) {
  if (!nextStarttime) return null;
  const stack = [...(prevtimes || [])];
  if (starttime && Number.isFinite(Number(starttime))) {
    stack.push(Number(starttime));
  }
  return {
    starttime: Number(nextStarttime),
    prevtimes: stack,
    startid: nextStartId ? Number(nextStartId) : undefined
  };
}

// The timestamp and member ID together identify the next batch. Many members
// can share a timestamp, so equality of the timestamp alone is not a stop signal.
export function hasNextBatch(cursor, page) {
  if (!page.hasNext || !page.nextStarttime) return false;
  return Number(page.nextStarttime) !== Number(cursor.starttime) ||
    Number(page.nextStartId || 0) !== Number(cursor.startid || 0);
}

export function appendBrowseMembers(existing, incoming) {
  const ids = new Set(existing.map(member => member.id));
  const unique = [];
  for (const member of incoming) {
    if (member.id == null || ids.has(member.id)) continue;
    ids.add(member.id);
    unique.push(member);
  }
  return existing.concat(unique);
}

export function buildPrevCursor({ prevtimes }) {
  const stack = [...(prevtimes || [])];
  if (!stack.length) return null;
  const targetStart = stack.pop();
  return {
    starttime: stack.length ? targetStart : targetStart,
    prevtimes: stack,
    startid: undefined
  };
}

export function jumpToHistoryPage(prevtimes, targetPageIndex) {
  const stack = [...(prevtimes || [])];
  if (targetPageIndex <= 0) {
    return {
      starttime: stack[0] || undefined,
      prevtimes: [],
      startid: undefined
    };
  }
  if (targetPageIndex >= stack.length) return null;
  return {
    starttime: stack[targetPageIndex],
    prevtimes: stack.slice(0, targetPageIndex),
    startid: undefined
  };
}

export function formatRelativeAgo(isoTime, t, now = Date.now()) {
  if (!isoTime) return '';
  const ts = Date.parse(isoTime);
  if (!Number.isFinite(ts)) return '';
  const diffSec = Math.max(1, Math.floor((now - ts) / 1000));
  if (diffSec < 60) return `${diffSec}${t.activeAgoSec || 's ago'}`;
  const diffMin = Math.floor(diffSec / 60);
  if (diffMin < 60) return `${diffMin}${t.activeAgoMin}`;
  const diffHr = Math.floor(diffMin / 60);
  if (diffHr < 24) return `${diffHr}${t.activeAgoHour}`;
  const diffDay = Math.floor(diffHr / 24);
  return `${diffDay}${t.activeAgoDay}`;
}

export function formatRelativeActivity(isoTime, isOnline, t, now = Date.now()) {
  if (isOnline) return t.online;
  return formatRelativeAgo(isoTime, t, now);
}

export function formatEpochTime(epochSec) {
  if (!epochSec || !Number.isFinite(Number(epochSec))) return '';
  const d = new Date(Number(epochSec) * 1000);
  return d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' });
}

const SAVED_FILTER_KEYS = [
  'tab', 'maxDistanceKm', 'city', 'gender', 'identityTag', 'minAge', 'maxAge', 'hasChildren',
  'minHeight', 'maxHeight', 'minWeight', 'maxWeight', 'education',
  'onlineOnly', 'verifiedOnly', 'voiceOnly', 'language', 'keyword'
];

export function normalizeSavedFilters(filters = {}) {
  const clean = {};
  for (const key of SAVED_FILTER_KEYS) {
    const val = filters[key];
    if (val === undefined || val === null || val === '' || val === 'ALL' || val === false) continue;
    if (key === 'tab' && val === 'online') continue;
    clean[key] = val;
  }
  return clean;
}

export function buildSavedSearchLabel(filters = {}) {
  const parts = [];
  if (filters.tab === 'nearby') parts.push(filters.maxDistanceKm ? '≤ ' + filters.maxDistanceKm + ' km' : '附近');
  if (filters.city && filters.city !== 'ALL') parts.push(filters.city);
  if (filters.gender === 'FEMALE') parts.push('女生');
  else if (filters.gender === 'MALE') parts.push('男生');
  if (filters.minAge || filters.maxAge) parts.push(`${filters.minAge || 18}-${filters.maxAge || '60+'}岁`);
  if (filters.hasChildren === 'false') parts.push('无子女');
  else if (filters.hasChildren === 'true') parts.push('有子女');
  if (filters.onlineOnly) parts.push('在线');
  if (filters.verifiedOnly) parts.push('蓝标');
  if (filters.language && filters.language !== 'ALL') parts.push(String(filters.language).toUpperCase());
  if (filters.keyword) parts.push(`"${filters.keyword}"`);
  return parts.slice(0, 3).join(' · ') || '自定义筛选';
}

export function addSavedSearch(list, rawName, filters, maxItems = 8) {
  const normalized = normalizeSavedFilters(filters);
  const name = (rawName || '').trim() || buildSavedSearchLabel(normalized);
  const id = `ss_${Date.now()}_${Math.random().toString(36).slice(2, 6)}`;
  const existing = Array.isArray(list) ? list : [];
  const deduped = existing.filter((item) => item.name.toLowerCase() !== name.toLowerCase());
  return [{ id, name, filters: normalized }, ...deduped].slice(0, maxItems);
}

export function removeSavedSearch(list, id) {
  if (!Array.isArray(list)) return [];
  return list.filter((item) => item.id !== id);
}
