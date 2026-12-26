const cityKeys = new Map([
  ['Ho Chi Minh City', 'hcmc'],
  ['Hanoi', 'hanoi'],
  ['Da Nang', 'danang']
]);

export function cityLabel(city, dictionary) {
  return dictionary[cityKeys.get(city)] || city || '';
}

export function languageLabels(codes, lang) {
  if (!codes?.length) return '';
  if (!Intl.DisplayNames) return codes.join(', ');
  const names = new Intl.DisplayNames([lang], { type: 'language' });
  return codes.map(code => /^[a-z]{2,3}$/i.test(code) ? names.of(code) : code)
    .join(lang === 'zh' ? '、' : ', ');
}

export function durationLabel(seconds) {
  const time = Math.max(0, Math.floor(seconds || 0));
  return Math.floor(time / 60) + ':' + String(time % 60).padStart(2, '0');
}
