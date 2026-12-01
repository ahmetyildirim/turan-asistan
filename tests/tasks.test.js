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
  const pick = m => { const o = { due: m.due, series: m.series, rec: m.rec }; ['prio', 'imp', 'detail', 'remindAt', 'recDay'].forEach(f => { if (m[f] !== undefined) o[f] = m[f]; }); return o; };
  eq('roll: ' + c.name, made.map(pick), c.new);
  if (made.length) eq('roll marks source: ' + c.name, items.filter(i => i.recSpawned && !i.id.startsWith('n')).length >= 1, true);
  // idempotent: ikinci çalıştırma yeni örnek üretmez (aynı gün)
  eq('roll idempotent: ' + c.name, T.roll(items, c.today, () => 'z', 'x').length, 0);
});
// --- v1.5.2 Acil/Önemli matrisi ---
V.matrix.cases.forEach(([name, it, q]) => eq('quadrant: ' + name, T.quadrant(it, V.matrix.today), q));
{
  const today = '2026-12-01';
  const items = [{ id: 'a', status: 'open', prio: 'acil' }, { id: 'b', status: 'open', due: '2026-12-20' }, { id: 'c', status: 'open' },
    { id: 'd', status: 'open', due: '2026-11-20', imp: false }, { id: 'e', status: 'done', prio: 'acil' }];
  const M = T.matrix(items, today);
  eq('matrix buckets', [1, 2, 3, 4].map(q => M[q].map(i => i.id)), [['a'], ['b'], ['d'], ['c']]);
  eq('matrix skips closed', [1, 2, 3, 4].reduce((n, q) => n + M[q].length, 0), 4);
  eq('labels', [1, 2, 3, 4].map(q => T.QUADS[q].label + ' — ' + T.QUADS[q].cmd),
    ['Acil ve Önemli — Derhal', 'Önemli — Planla', 'Acil — Devret / Hızlı bitir', 'Ne acil ne önemli — Sonraya']);
  // taşıma: her yönden her kadrana (son tarih kilidi yoksa) tam olarak hedefe gider
  for (let from = 1; from <= 4; from++) for (let to = 1; to <= 4; to++) {
    const it = { 1: { prio: 'acil', imp: true }, 2: { imp: true }, 3: { prio: 'acil', imp: false }, 4: {} }[from];
    const x = Object.assign({ status: 'open' }, it); const r = T.moveTo(x, to, today);
    eq(`move ${from}→${to}`, [r.ok, r.quad, T.quadrant(x, today)], [true, to, to]);
  }
  // son tarihi yakın görev acil kalır: tarih sessizce değiştirilmez
  const z = { status: 'open', due: '2026-12-02', prio: 'acil' }; const r = T.moveTo(z, 2, today);
  eq('dueLock → stays urgent (Q1), imp set, acil cleared, due kept', [r.ok, r.dueLock, r.quad, z.imp, z.prio, z.due], [false, true, 1, true, '', '2026-12-02']);
  const z4 = { status: 'open', due: '2026-11-30' }; const r4 = T.moveTo(z4, 4, today);
  eq('overdue → Sonraya refused, lands Q3', [r4.ok, r4.dueLock, r4.quad], [false, true, 3]);
  eq('invalid quadrant ignored', T.moveTo({ status: 'open' }, 7, today).ok, false);
  // eski kayıt (imp alanı yok) değişmeden okunur — göç gerekmez
  const legacy = { id: 'l', status: 'open', text: 'Eski', created: '2026-11-14T12:00:00+03:00', closed: null };
  const before = JSON.stringify(legacy); T.quadrant(legacy, today); T.matrix([legacy], today);
  eq('legacy record untouched', JSON.stringify(legacy), before);
  // matris hiçbir ağ/köprü çağrısı yapmaz: tasks.js saf mantıktır
  const src = require('fs').readFileSync(require('path').join(process.env.WEB_SRC || require('path').join(__dirname, '..', 'web'), 'tasks.js'), 'utf8');
  eq('tasks.js no network/bridge', /fetch\(|XMLHttpRequest|TuranNative|cloud|WebSocket/i.test(src), false);
}
console.log(`\n${n - fail}/${n} geçti`); process.exit(fail ? 1 : 0);
