// v1.5.1 son tarih sıralaması + tekrarlayan görev birim testleri: node tests/tasks.test.js (Java tarafı: TasksTest, aynı vektörler)
const path = require('path');
const SRC = process.env.WEB_SRC || path.join(__dirname, '..', 'web');
const T = require(path.join(SRC, 'tasks.js'));
const V = require('./vectors/tasks.json');
let fail = 0, n = 0;
function eq(name, got, exp) { n++; const g = JSON.stringify(got), e = JSON.stringify(exp); if (g !== e) { fail++; console.log('✗', name, '\n   got', g, '\n   exp', e); } else console.log('✓', name); }
V.nextDue.forEach(([d, r, rd, e]) => eq(`nextDue ${d} ${r} ${rd}`, T.nextDue(d, r, rd || undefined), e));
eq('sortOpen', T.sortOpen(V.sort.items, V.sort.today).map(i => i.id), V.sort.expected);
eq('dueSoon', T.dueSoon(V.sort.items, V.sort.today).map(i => i.id), V.sort.dueSoon);
V.roll.forEach(c => {
  const items = JSON.parse(JSON.stringify(c.items)); let k = 0;
  const made = T.roll(items, c.today, () => 'n' + (++k), '2026-12-01T07:00:00.000Z');
  const pick = m => { const o = { due: m.due, series: m.series, rec: m.rec }; ['prio', 'detail', 'remindAt', 'recDay'].forEach(f => { if (m[f] !== undefined) o[f] = m[f]; }); return o; };
  eq('roll: ' + c.name, made.map(pick), c.new);
  if (made.length) eq('roll marks source: ' + c.name, items.filter(i => i.recSpawned && !i.id.startsWith('n')).length >= 1, true);
  // idempotent: ikinci çalıştırma yeni örnek üretmez (aynı gün)
  eq('roll idempotent: ' + c.name, T.roll(items, c.today, () => 'z', 'x').length, 0);
});
console.log(`\n${n - fail}/${n} geçti`); process.exit(fail ? 1 : 0);
