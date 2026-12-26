import assert from 'node:assert/strict';
const origin = 'http://127.0.0.1:5173';
const getText = async path => {
  const r = await fetch(origin + path, {signal: AbortSignal.timeout(45000)});
  assert.equal(r.status, 200, path);
  return r.text();
};
assert.match(await getText('/'), /id="app"/);
await getText('/src/main.js');
const axiosPath = (await getText('/src/api/http.js')).match(/\/node_modules\/\.vite\/deps\/axios\.js\?v=\w+/)?.[0];
assert.ok(axiosPath, 'Axios must be bundled for the browser');
assert.doesNotMatch(await getText(axiosPath), /browser-external:events/);
console.log('Vite and browser dependencies OK');
const api = async (path, session, data) => {
  const r = await fetch(new URL(path,origin), {
    method: data ? 'POST':'GET', signal: AbortSignal.timeout(12000),
    headers: { 'Content-Type':'application/json', ...(session ? {Authorization:'Bearer '+session.token}: {}) },
    body: data ? JSON.stringify(data) : undefined
  });
  if (!r.ok) throw new Error(path+' HTTP '+r.status+' '+(await r.text()).slice(0,200));
  return await r.json();
};
for(const path of ['http://127.0.0.1:8080/api/health','/api/health']){
  const health=await api(path);
  assert.equal(health.status, 'UP');
  console.log(path,health.status);
}
const login=(account)=>api('/api/auth/login',null,{email:account+'@demo.com',password:account==='admin'?'Admin1234!':'Demo1234!'});
for (const path of ['/api/auth/me', '/api/members/play-deck']) {
  assert.equal((await fetch(origin + path)).status, 401);
}
const unverified = await login('expat');
const unverifiedMe = await api('/api/auth/me', unverified);
assert.equal(unverifiedMe.email, 'expat@demo.com');
assert.ok(Number.isInteger(unverifiedMe.faceVerificationGraceHours) && unverifiedMe.faceVerificationGraceHours >= 0);
if (unverifiedMe.requireFaceVerification && !unverifiedMe.isFaceVerified) {
  assert.ok(unverifiedMe.faceVerificationDeadline, 'Unverified user must receive faceVerificationDeadline');
  const gateResp = await fetch(origin + '/api/members/play-deck', {
    headers: { Authorization: 'Bearer ' + unverified.token }
  });
  if (unverifiedMe.faceVerificationExpired) {
    assert.equal(gateResp.status, 403, 'Expired unverified user must be blocked');
    const blockedBody = await gateResp.json();
    assert.equal(blockedBody.code, 'FACE_VERIFICATION_REQUIRED');
    console.log('Mandatory face verification gate (expired -> 403) OK');
  } else {
    assert.equal(gateResp.status, 200, 'Unverified user within grace period should be allowed');
    console.log('Mandatory face verification grace period (active -> 200, deadline:', unverifiedMe.faceVerificationDeadline + ') OK');
  }
}
const user = await login('vip');
const me = await api('/api/auth/me', user);
assert.equal(me.email, 'vip@demo.com');
assert.equal(me.isFaceVerified, true);
const members=await api('/api/members/paged?page=0&size=12',user);
const inbox=await api('/api/chat/conversations',user);
assert.ok(members.content.length>0 && Array.isArray(inbox));
console.log('Logged in as',me.nickname,'members:',members.totalElements,'inbox:',inbox.length);
const ordered = members.content.map(m=>m.id);
const subset = await api('/api/members/paged?page=0&size=2',user);
assert.deepEqual(subset.content.map(m=>m.id),ordered.slice(0,2));
const browse1 = await api('/api/members/browse?tab=online&size=4', user);
assert.ok(browse1.content.length > 0 && browse1.starttime > 0 && browse1.pageNumber === 1);
if (browse1.hasNext) {
  const q = new URLSearchParams({
    tab: 'online',
    size: '4',
    starttime: String(browse1.nextStarttime),
    prevtimes: String(browse1.starttime),
    ...(browse1.nextStartId ? { startid: String(browse1.nextStartId) } : {})
  });
  const browse2 = await api('/api/members/browse?' + q.toString(), user);
  assert.equal(browse2.pageNumber, 2);
  assert.equal(browse2.hasPrev, true);
  const p1Ids = new Set(browse1.content.map(m => m.id));
  assert.ok(browse2.content.every(m => !p1Ids.has(m.id)), 'Browse cursor pages must not overlap');
}
assert.ok((await api('/api/members/play-deck',user)).every(c => c.id !== me.id));
const lists = await api('/api/lists',user);
assert.equal(lists.isVipUnlocked, me.isVip);
if (me.isVip) {
  assert.ok(lists.visitors.every(c => !c.isLockedBlur && c.id));
} else {
  assert.ok(lists.visitors.every(c => c.isLockedBlur && !c.privateNote && !c.avatarUrl && !c.id));
}
assert.equal((await fetch(origin+'/api/admin/dashboard',{headers:{Authorization:'Bearer '+user.token}})).status,403);
console.log('Pagination, lists and route access OK');
const admin=await login('admin');
assert.equal(admin.user.role,'ADMIN');
const {metrics, rules} = await api('/api/admin/dashboard',admin);
console.log('Admin dashboard members:',metrics.totalMembers);
for (const key of ['freeMaleMessageLimit','freeFemaleMessageLimit','maleCooldownSeconds','femaleCooldownSeconds','faceVerificationGraceHours']) {
  assert.ok(Number.isInteger(rules[key]) && rules[key] >= 0, key);
}
assert.equal(typeof rules.requireFaceVerification, 'boolean');
const limit = me.gender === 'MALE' ? rules.freeMaleMessageLimit : rules.freeFemaleMessageLimit;
const interval = me.gender === 'MALE' ? rules.maleCooldownSeconds : rules.femaleCooldownSeconds;
for (const {id} of members.content.slice(0,2)) {
  const status = await api('/api/chat/send-status/'+id,user);
  assert.equal(status.receiverId, id);
  assert.equal(status.freeMessageLimit, me.isVip ? 0 : limit);
  assert.equal(status.cooldownSeconds, me.isVip ? 0 : interval);
  assert.equal(status.limitReached, status.freeMessageLimit > 0 && status.sentToReceiver >= status.freeMessageLimit);
}
assert.equal((await login('vip')).user.isVip,true);
assert.equal((await login('linh')).user.email,'linh@demo.com');
console.log('VIP and local demo login passed');
await new Promise((ok,fail)=>{
  const socket=new WebSocket('ws://127.0.0.1:5173/ws/chat?token='+encodeURIComponent(user.token));
  const timer=setTimeout(()=>{socket.close();fail(Error('WebSocket timeout'))},10000);
  socket.onmessage=e=>{
    const {type}=JSON.parse(e.data);
    console.log('WebSocket',type);
    if (type==='CONNECTED')socket.send(JSON.stringify({type:'PING'}));
    if (type==='PONG') {clearTimeout(timer);socket.close();ok()}
  };
  socket.onerror=()=>{clearTimeout(timer);fail(Error('WebSocket error'))};
});
