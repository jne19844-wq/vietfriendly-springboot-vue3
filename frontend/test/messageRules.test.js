import test from 'node:test';
import assert from 'node:assert/strict';
import { messageRules, ruleError, rulePreview } from '../src/api/messageRules.js';
import { sendStatusFor, secondsLeft } from '../src/api/sendStatus.js';

test('admin reads gender-specific settings without replacing zero or saving unrelated settings', () => {
  assert.deepEqual(messageRules({
    freeMaleMessageLimit: 20, freeFemaleMessageLimit: 0, cooldownSeconds: 600,
    maleCooldownSeconds: 0, freePhotoLimit: 4
  }), {
    freeMaleMessageLimit: 20, freeFemaleMessageLimit: 0,
    maleCooldownSeconds: 0, femaleCooldownSeconds: 600
  });
});

test('admin preview explains caps separately from intervals', () => {
  assert.match(rulePreview(1, 600), /仅 1 条/);
  assert.match(rulePreview(3, 61), /3 条.*1 分钟 1 秒/);
  assert.match(rulePreview(0, 0), /不限条数.*连续发送/);
  assert.equal(ruleError(100, 3600), '');
  for (const [limit, wait] of [[-1, 0], [101, 0], [2, 3601], ['', 2], [1.5, 0], [2, -1]]) {
    assert.ok(ruleError(limit, wait));
  }
});

test('one recipient reaching a limit does not block a different one or imply a reset timer', () => {
  const a = { receiverId: 7, freeMessageLimit: 1, sentToReceiver: 1, cooldownRemainingSec: 60 };
  const exhausted = sendStatusFor(7, a, 0);
  assert.equal(exhausted.limitReached, true);
  assert.equal(secondsLeft(exhausted, 0), 0);
  assert.equal(sendStatusFor(8, a, 0), null);
  const b = sendStatusFor(8, { ...a, receiverId: 8, sentToReceiver: 0, cooldownRemainingSec: 0 }, 0);
  assert.equal(b.remaining, 1);
  assert.equal(b.limitReached, false);
  assert.equal(sendStatusFor(7, { ...a, freeMessageLimit: 20 }, 0).remaining, 19);
});

test('unlimited messages can still have a countdown that survives a suspended tab', () => {
  const status = sendStatusFor(8, { receiverId: 8, freeMessageLimit: 0, sentToReceiver: 90, cooldownRemainingSec: 5 }, 100);
  assert.equal(status.remaining, null);
  assert.equal(status.limitReached, false);
  assert.equal(secondsLeft(status, 101), 5);
  assert.equal(secondsLeft(status, 5000), 1);
  assert.equal(secondsLeft(status, 5100), 0);
  assert.equal(secondsLeft(status, 670000), 0);
});
