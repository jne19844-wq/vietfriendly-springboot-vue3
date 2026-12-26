// A deadline stays accurate while a mobile browser suspends background timers.
export function sendStatusFor(receiverId, data, now = Date.now()) {
  if (!receiverId || Number(data?.receiverId) !== Number(receiverId)) return null;
  const limit = data.freeMessageLimit;
  const remaining = limit > 0 ? Math.max(0, limit - data.sentToReceiver) : null;
  return {
    receiverId,
    remaining,
    limitReached: remaining === 0,
    waitUntil: now + Math.max(0, data.cooldownRemainingSec) * 1000
  };
}

export function secondsLeft(status, now = Date.now()) {
  if (!status || status.limitReached) return 0;
  return Math.max(0, Math.ceil((status.waitUntil - now) / 1000));
}
