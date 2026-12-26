// The connection and its timers belong to one signed-in session.
export function openChatSocket(url, { onStatus, onEvent }) {
  let current;
  let retry;
  let heartbeat;
  let failures = 0;
  let stopped = false;
  let connectedBefore = false;

  function connect() {
    if (stopped) return;
    const socket = new WebSocket(url);
    current = socket;
    let lastSeen = Date.now();

    socket.onopen = () => {
      if (socket !== current) return;
      heartbeat = setInterval(() => {
        if (Date.now() - lastSeen > 65000) {
          socket.close();
        } else if (socket.readyState === WebSocket.OPEN) {
          socket.send(JSON.stringify({ type: 'PING' }));
        }
      }, 25000);
    };

    socket.onmessage = ({ data }) => {
      if (socket !== current) return;
      let event;
      try { event = JSON.parse(data); } catch { return; }
      if (!event?.type) return;
      lastSeen = Date.now();
      if (event.type === 'CONNECTED') {
        failures = 0;
        onStatus(true);
        if (connectedBefore) onEvent({ type: 'RECONNECTED' });
        connectedBefore = true;
      } else if (event.type !== 'PONG') {
        onEvent(event);
      }
    };

    socket.onclose = ({ code }) => {
      if (socket !== current) return;
      current = null;
      clearInterval(heartbeat);
      onStatus(false);
      if (stopped) return;
      if (code === 1008) {
        onEvent({ type: 'SESSION_EXPIRED' });
        return;
      }
      const delay = Math.min(30000, 1000 * 2 ** failures++);
      retry = setTimeout(connect, delay);
    };
  }

  connect();
  const close = () => {
    stopped = true;
    clearTimeout(retry);
    clearInterval(heartbeat);
    const socket = current;
    current = null;
    socket?.close();
    onStatus(false);
  };
  close.send = (payload) => {
    if (!stopped && current && current.readyState === WebSocket.OPEN) {
      current.send(JSON.stringify(payload));
      return true;
    }
    return false;
  };
  return close;
}
