import test from 'node:test';
import assert from 'node:assert/strict';
import {
  buildPageNumbers,
  parsePrevtimes,
  serializePrevtimes,
  buildNextCursor,
  appendBrowseMembers,
  hasNextBatch,
  buildPrevCursor,
  jumpToHistoryPage,
  normalizeSavedFilters,
  buildSavedSearchLabel,
  addSavedSearch,
  removeSavedSearch,
  formatRelativeActivity
} from '../src/api/browseCursor.js';

test('shows every page of a short list before the user visits any other page', () => {
  assert.deepEqual(buildPageNumbers(1, Math.ceil(34 / 12)), [1, 2, 3]);
  assert.deepEqual(buildPageNumbers(3, 3), [1, 2, 3]);
  assert.deepEqual(buildPageNumbers(1, 2), [1, 2]);
  assert.deepEqual(buildPageNumbers(1, 1), [1]);
});

test('keeps both ends and nearby page links on long lists', () => {
  assert.deepEqual(buildPageNumbers(1, 50), [1, 2, 3, 4, 5, null, 50]);
  assert.deepEqual(buildPageNumbers(19, 50), [1, null, 18, 19, 20, null, 50]);
  assert.deepEqual(buildPageNumbers(50, 50), [1, null, 46, 47, 48, 49, 50]);
});

test('parses and serializes ThaiFriendly-style prevtimes stack', () => {
  const raw = '1798041068,1798041027,1798040937,bad,0,-5,1798040850';
  const parsed = parsePrevtimes(raw);
  assert.deepEqual(parsed, [1798041068, 1798041027, 1798040937, 1798040850]);
  assert.equal(serializePrevtimes(parsed), '1798041068,1798041027,1798040937,1798040850');
  assert.equal(serializePrevtimes([]), undefined);
});

test('advances next, pops prev, and jumps across prevtimes history cleanly', () => {
  const p2 = buildNextCursor({
    starttime: 1798041068,
    nextStarttime: 1798041027,
    nextStartId: null,
    prevtimes: []
  });
  assert.deepEqual(p2, { starttime: 1798041027, prevtimes: [1798041068], startid: undefined });

  const p3 = buildNextCursor({
    starttime: p2.starttime,
    nextStarttime: 1798040937,
    nextStartId: 42,
    prevtimes: p2.prevtimes
  });
  assert.deepEqual(p3, { starttime: 1798040937, prevtimes: [1798041068, 1798041027], startid: 42 });

  const backToP2 = buildPrevCursor({ prevtimes: p3.prevtimes });
  assert.deepEqual(backToP2, { starttime: 1798041027, prevtimes: [1798041068], startid: undefined });

  const backToP1 = jumpToHistoryPage(p3.prevtimes, 0);
  assert.deepEqual(backToP1, { starttime: 1798041068, prevtimes: [], startid: undefined });
});

test('normalizes, deduplicates, caps, and deletes saved searches', () => {
  const normalized = normalizeSavedFilters({
    tab: 'online',
    city: 'Ho Chi Minh City',
    gender: 'FEMALE',
    minAge: '22',
    maxAge: '30',
    hasChildren: 'ALL',
    onlineOnly: true,
    verifiedOnly: false
  });
  assert.deepEqual(normalized, {
    city: 'Ho Chi Minh City',
    gender: 'FEMALE',
    minAge: '22',
    maxAge: '30',
    onlineOnly: true
  });
  assert.equal(buildSavedSearchLabel(normalized), 'Ho Chi Minh City · 女生 · 22-30岁');

  let saved = addSavedSearch([], '西贡在线女生', normalized, 2);
  saved = addSavedSearch(saved, '河内新加入', { tab: 'new', city: 'Hanoi' }, 2);
  saved = addSavedSearch(saved, '西贡在线女生', { city: 'Ho Chi Minh City', onlineOnly: true }, 2);
  assert.equal(saved.length, 2);
  assert.equal(saved[0].name, '西贡在线女生');

  const afterRemove = removeSavedSearch(saved, saved[0].id);
  assert.equal(afterRemove.length, 1);
  assert.equal(afterRemove[0].name, '河内新加入');
});

test('appending results keeps earlier cards and reactions, ignoring overlapping and duplicate IDs', () => {
  const original = [{ id: 10, isFavorited: true }, { id: 12 }];
  const result = appendBrowseMembers(original, [{ id: 12 }, { id: 10, isFavorited: false }, { id: 15 }, { id: 15 }, { id: 17 }]);
  assert.deepEqual(result.map(m => m.id), [10, 12, 15, 17]);
  assert.equal(result[0], original[0]);
  assert.equal(result[0].isFavorited, true);
  assert.equal(original.length, 2);
});

test('mobile loading advances through tied timestamps and stops on an exhausted or stuck cursor', () => {
  const cursor = { starttime: 101, startid: 6 };
  const page = { hasNext: true, nextStarttime: 101, nextStartId: 9 };
  assert.equal(hasNextBatch(cursor, page), true);
  assert.equal(hasNextBatch(cursor, { ...page, nextStartId: 6 }), false);
  assert.equal(hasNextBatch(cursor, { ...page, nextStarttime: 100, nextStartId: null }), true);
  assert.equal(hasNextBatch(cursor, { ...page, nextStarttime: null }), false);
  assert.equal(hasNextBatch(cursor, { ...page, hasNext: false }), false);
});

test('shows online label when online and relative activity only when offline', () => {
  const zh = { online: '在线', activeAgoSec: '秒前', activeAgoMin: '分钟前', activeAgoHour: '小时前', activeAgoDay: '天前' };
  const en = { online: 'Online', activeAgoSec: 's ago', activeAgoMin: 'm ago', activeAgoHour: 'h ago', activeAgoDay: 'd ago' };
  const now = Date.parse('2026-12-24T23:20:00');
  assert.equal(formatRelativeActivity('2026-12-24T23:19:45', true, zh, now), '在线');
  assert.equal(formatRelativeActivity('2026-12-24T23:17:00', true, zh, now), '在线');
  assert.equal(formatRelativeActivity('2026-12-24T23:19:45', true, en, now), 'Online');
  assert.equal(formatRelativeActivity('2026-12-24T23:19:45', false, zh, now), '15秒前');
  assert.equal(formatRelativeActivity('2026-12-24T21:20:00', false, zh, now), '2小时前');
  assert.equal(formatRelativeActivity(null, true, zh, now), '在线');
});
