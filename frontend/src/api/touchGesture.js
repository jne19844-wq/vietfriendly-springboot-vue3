/**
 * Pure touch gesture classifier for mobile photo galleries and Play swipe cards.
 * Returns 'left', 'right', or null when vertical scrolling dominates or distance is below threshold.
 */
export function detectHorizontalSwipe(startX, startY, endX, endY, threshold = 48) {
  const dx = endX - startX;
  const dy = endY - startY;
  if (Math.abs(dx) < threshold) return null;
  if (Math.abs(dx) <= Math.abs(dy) * 1.2) return null;
  return dx > 0 ? 'right' : 'left';
}

/**
 * Computes damped visual transform state for an active Play card drag gesture.
 */
export function computeCardDragState(dx, dy, threshold = 85) {
  if (Math.abs(dy) > Math.abs(dx) * 1.25 && Math.abs(dx) < 24) {
    return { active: false, x: 0, rotate: 0, intent: null, progress: 0 };
  }
  const clampedX = Math.max(-180, Math.min(180, dx));
  const rotate = Number((clampedX * 0.055).toFixed(2));
  const progress = Math.min(1, Math.abs(clampedX) / threshold);
  let intent = null;
  if (clampedX >= threshold * 0.45) intent = 'like';
  else if (clampedX <= -threshold * 0.45) intent = 'skip';
  return { active: true, x: clampedX, rotate, intent, progress };
}

// Lock direction early so horizontal gestures and normal upward scrolling stay native.
export function pullProgress(dx, dy) {
  if (Math.max(Math.abs(dx), Math.abs(dy)) < 6) return 0;
  if (dy <= Math.abs(dx) * 1.3) return null;
  return Math.min(1.25, dy / 88);
}
