import { version } from '../../package.json';
import http from './http';

export const appVersion = version;

function entryPoint(doc) {
  const entry = [...doc.querySelectorAll('script[type="module"][src]')]
    .find(el => !el.getAttribute('src').includes('@vite/client'));
  return entry?.getAttribute('src');
}

export async function hasNewBuild() {
  const response = await fetch('/index.html', { cache: 'no-store' });
  if (!response.ok) throw new Error('No release information');
  const published = new DOMParser().parseFromString(await response.text(), 'text/html');
  const latest = entryPoint(published);
  const current = entryPoint(document);
  if (!latest || !current) throw new Error('Missing app entry');
  return latest !== current;
}

export async function clearSiteCache() {
  await http.post('/profile/cache/clear');
  localStorage.removeItem('vf_detected_country');
  if (window.caches) {
    const names = await caches.keys();
    await Promise.all(names.filter(name => /^(vf[-_]|vietfriendly[-_])/i.test(name)).map(name => caches.delete(name)));
  }
}

export function saveText(filename, content, type = 'text/plain') {
  const blob = new Blob([content], { type: type + ';charset=utf-8' });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = filename;
  document.body.appendChild(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(url), 30000);
}

export function profileFile(user) {
  // Only export fields shown on the public profile.
  const fields = ['username', 'nickname', 'age', 'gender', 'city', 'district', 'occupation', 'languages', 'bio'];
  return JSON.stringify(Object.fromEntries(fields.map(field => [field, user[field]])), null, 2);
}

export function mediaFiles(user) {
  const items = (user.photos || []).map(p => ({ url: p.url, mediaType: p.mediaType || 'IMAGE' }));
  if (user.voiceIntroUrl) items.push({ url: user.voiceIntroUrl, mediaType: 'VOICE' });
  return items.flatMap(({ url, mediaType }, i) => {
    if (!url) return [];
    try {
      const target = new URL(url, location.origin);
      if (!['http:', 'https:'].includes(target.protocol)) return [];
      const local = target.origin === location.origin;
      if (local && !target.pathname.startsWith('/uploads/')) return [];
      const ext = target.pathname.match(/\.[a-zA-Z0-9]{2,5}$/)?.[0] || '';
      return [{ href: target.href, mediaType, index: i + 1, local, name: 'VietFriendly-' + (i + 1) + ext }];
    } catch {
      return [];
    }
  });
}
