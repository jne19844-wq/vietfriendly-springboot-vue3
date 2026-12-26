import { test } from 'node:test';
import assert from 'node:assert/strict';
import { openChatSocket } from '../src/api/chatSocket.js';

function setup(t) {
  const sockets = [];
  const events = [];
  const status = [];
  const previous = globalThis.WebSocket;
  t.mock.timers.enable({ apis: ['setTimeout', 'setInterval', 'Date'] });
  t.after(() => { globalThis.WebSocket = previous; });
  globalThis.WebSocket = class {
    static OPEN = 1;
    readyState = 1;
    sent = [];
    constructor(url) { this.url = url; sockets.push(this); }
    send(message) { this.sent.push(JSON.parse(message)); }
    receive(type) { this.onmessage({ data: JSON.stringify({ type }) }); }
    ready() { this.onopen(); this.receive('CONNECTED'); }
    close(code = 1000) { this.readyState = 3; this.onclose({ code }); }
  };
  const connect = name => openChatSocket('ws://localhost/' + name, {
    onStatus: online => status.push(online),
    onEvent: event => events.push(event.type)
  });
  return { sockets, events, status, connect, advance: ms => t.mock.timers.tick(ms) };
}

test('disconnect backs off and reconnect refreshes the active session once', t => {
  const { connect, sockets, advance, events, status } = setup(t);
  const end = connect('a');
  sockets[0].ready();
  sockets[0].close(1006);
  advance(999);
  assert.equal(sockets.length, 1);
  advance(1);
  sockets[1].close(1006);
  advance(1999);
  assert.equal(sockets.length, 2);
  advance(1);
  sockets[2].ready();
  assert.deepEqual(status, [true, false, false, true]);
  assert.deepEqual(events, ['RECONNECTED']);
  end();
});

test('account switch ignores stale close and message events and cancels pending retries', t => {
  const { connect, sockets, advance, events, status } = setup(t);
  const endA = connect('a');
  sockets[0].ready();
  sockets[0].close(1006);
  endA();
  const endB = connect('b');
  sockets[1].ready();
  sockets[0].receive('NEW_MESSAGE');
  sockets[0].close();
  advance(25000);
  assert.equal(sockets.length, 2);
  assert.equal(status.at(-1), true);
  assert.deepEqual(sockets[1].sent, [{type: 'PING'}]);
  assert.deepEqual(events, []);
  endB();
  advance(60000);
  assert.equal(sockets.length, 2);
});

test('a policy close ends the session without starting a reconnect loop', t => {
  const { connect, sockets, advance, events } = setup(t);
  connect('expired');
  sockets[0].close(1008);
  advance(90000);
  assert.equal(sockets.length, 1);
  assert.deepEqual(events, ['SESSION_EXPIRED']);
});

test('send helper forwards typing events while open and stops after close', t => {
  const { connect, sockets } = setup(t);
  const end = connect('typing');
  sockets[0].ready();
  assert.equal(end.send({ type: 'TYPING', toUserId: 9 }), true);
  assert.deepEqual(sockets[0].sent, [{ type: 'TYPING', toUserId: 9 }]);
  end();
  assert.equal(end.send({ type: 'TYPING', toUserId: 9 }), false);
});
