import test from 'node:test';
import assert from 'node:assert/strict';
import { messages } from '../src/i18n/messages.js';
import { chatTime, filterConversations, showTime } from '../src/i18n/chat.js';
import { cityLabel, durationLabel, languageLabels } from '../src/i18n/member.js';

test('inbox filters unread chats and searches Vietnamese names without accents', () => {
  const chats = [
    { partnerNickname: 'Đặng Thu Hà', unreadCount: 0 },
    { partnerNickname: 'Hải Yến', unreadCount: 2, lastMessagePreview: 'Gặp ở Đà Nẵng' }
  ];
  assert.deepEqual(filterConversations(chats, 'all', '  DANG '), [chats[0]]);
  assert.deepEqual(filterConversations(chats, 'unread', 'dang'), []);
  assert.deepEqual(filterConversations(chats, 'unread', 'da nang'), [chats[1]]);
  assert.deepEqual(filterConversations(chats, 'all', ''), chats);
});

test('use the local calendar for message times, including year boundaries', () => {
  const now = new Date(2026, 0, 1, 10);
  assert.equal(chatTime('2026-01-01T08:05:00', messages.zh, 'zh', false, now), '08:05');
  assert.equal(chatTime('2025-12-31T22:05:00', messages.vi, 'vi', false, now), messages.vi.yesterday);
  assert.equal(chatTime(null, messages.zh, 'zh', false, now), '');
  const item = time => ({ createdAt: '2026-01-01T' + time });
  assert.ok(showTime(item('08:00:00')));
  assert.ok(!showTime(item('08:04:59'), item('08:00:00')));
  assert.ok(showTime(item('08:05:00'), item('08:00:00')));
});

test('member cards localize known cities and languages without changing custom labels', () => {
  assert.equal(cityLabel('Da Nang', messages.vi), 'Đà Nẵng');
  assert.equal(cityLabel('Hanoi', messages.zh), '河内');
  assert.equal(cityLabel('Huế', messages.ko), 'Huế');
  assert.equal(languageLabels(['vi', 'en'], 'zh'), '越南语、英语');
  assert.equal(languageLabels(['Tiếng Việt'], 'en'), 'Tiếng Việt');
  assert.equal(durationLabel(18), '0:18');
  assert.equal(durationLabel(123), '2:03');
  for (const lang of ['zh', 'vi', 'ko', 'en']) {
    assert.match(messages[lang].messageTo, /\{name\}/);
    assert.match(messages[lang].unreadCount, /\{n\}/);
  }
});
