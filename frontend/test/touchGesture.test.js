import { test } from 'node:test';
import assert from 'node:assert/strict';
import { pullProgress, detectHorizontalSwipe, computeCardDragState } from '../src/api/touchGesture.js';

test('detectHorizontalSwipe distinguishes horizontal gallery swipes from vertical scrolls and taps', () => {
  assert.equal(detectHorizontalSwipe(200, 100, 120, 105), 'left');
  assert.equal(detectHorizontalSwipe(100, 100, 190, 92), 'right');
  // Below threshold tap
  assert.equal(detectHorizontalSwipe(100, 100, 120, 102), null);
  // Vertical scroll dominates
  assert.equal(detectHorizontalSwipe(100, 100, 160, 220), null);
});

test('computeCardDragState computes smooth rotation, clamping, and like/skip stamps', () => {
  const rightDrag = computeCardDragState(95, 10, 85);
  assert.equal(rightDrag.active, true);
  assert.equal(rightDrag.intent, 'like');
  assert.equal(rightDrag.progress, 1);
  assert.ok(rightDrag.rotate > 0);

  const leftDrag = computeCardDragState(-120, 5, 85);
  assert.equal(leftDrag.intent, 'skip');
  assert.ok(leftDrag.rotate < 0);

  const clamped = computeCardDragState(500, 0, 85);
  assert.equal(clamped.x, 180);

  const verticalScroll = computeCardDragState(8, 60, 85);
  assert.equal(verticalScroll.active, false);
  assert.equal(verticalScroll.intent, null);
});

test('pull-to-refresh ignores taps, diagonal swipes and scrolling up', () => {
  assert.equal(pullProgress(0, 5), 0);
  assert.equal(pullProgress(0, -100), null);
  assert.equal(pullProgress(-90, 100), null);
  assert.equal(pullProgress(6, 44), 0.5);
  assert.equal(pullProgress(0, 88), 1);
  assert.equal(pullProgress(0, 300), 1.25);
});
