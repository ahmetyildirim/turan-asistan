// v1.5.7 planlama katmanı testleri: node tests/planner.test.js
const path = require('path');
const SRC = process.env.WEB_SRC || path.join(__dirname, '..', 'web');
const P = require(path.join(SRC, 'planner.js'));
let fail = 0;
function eq(name, got, exp) { const g = JSON.stringify(got), e = JSON.stringify(exp); if (g !== e) { fail++; console.log('✗', name, '\n   got', g, '\n   exp', e); } else console.log('✓', name); }
const today = '2026-12-02'; // çarşamba
const it = (id, text, o) => Object.assign({ id, text, created: '2026-11-20T08:00:00.000Z', status: 'open', closed: null }, o || {});
const items = [
  it('a', 'Toner sayımı', { due: '2026-12-01' }),                 // geçmiş
  it('b', 'Bütçe raporu', { due: '2026-12-02', prio: 'acil' }),   // bugün
  it('c', 'Nöbet çizelgesi', { due: '2026-12-04' }),              // bu hafta
  it('d', 'Eğitim planı', { imp: true }),                          // önemli, tarihsiz
  it('e', 'Arşiv düzeni'),                                         // ne acil ne önemli
  it('f', 'Yedek kontrolü', { prio: 'acil' }),                     // acil tarihsiz
  it('g', 'Kapalı görev', { status: 'done' }),
  it('h', 'Rutin', { due: '2026-12-01', rec: 'weekly' })           // tekrarlayan: tarihi değiştirilmez
];
const snap = JSON.stringify(items);
// --- niyet ---
const D = (t) => P.detect(t);
eq('detect plan_day', D('bugünkü planımı hazırla'), { mode: 'plan_day' });
eq('detect plan_day 2', D('Günlük plan yap'), { mode: 'plan_day' });
eq('detect plan_week', D('Haftalık plan yap'), { mode: 'plan_week' });
eq('detect first', D('Önce hangisini yapayım?'), { mode: 'first' });
eq('detect first 2', D('hangi görevle başlayayım'), { mode: 'first' });
eq('detect breakdown', D('Yıllık bakım raporunu adımlara böl'), { mode: 'breakdown', goal: 'Yıllık bakım raporunu' });
eq('detect breakdown planla:', D('Planla: lojistik tatbikatı'), { mode: 'breakdown', goal: 'Lojistik tatbikatı' });
eq('detect breakdown icin plan', D('Taşınma için plan çıkar'), { mode: 'breakdown', goal: 'Taşınma' });
eq('detect breakdown empty goal', D('Bu hedefi adımlara böl'), { mode: 'breakdown', goal: '' });
eq('görev ekleme planlama sayılmaz', D('yarın toner sayımı görevi ekle'), null);
eq('hatırlatma planlama sayılmaz', D('yarın 10’da raporu hatırlat'), null);
eq('not planlama sayılmaz', D('not al: plan toplantısı'), null);
eq('chat: soru', P.looksLikeChat('Yarın hava nasıl olur?'), true);
eq('chat: moral', P.looksLikeChat('Bana moral ver'), true);
eq('chat: görev cümlesi değil', P.looksLikeChat('toner sayımı görevini kaydet'), false);
eq('chat: hatırlat değil', P.looksLikeChat('yarın Ahmet’i aramayı hatırlat'), false);
eq('chat: tek kelime değil', P.looksLikeChat('merhaba'), false);
eq('chat: uzun not değil', P.looksLikeChat('rapor yarın sabah toplantıdan önce hazırlanacak ve komutana sunulacak şekilde düzenlenip dosyalanacak bence ayrıca yedek alınacak ve arşive ve bütün birimlere de gönderilecek bu iş çok önemli'), false);
// --- sıralama / matris ---
const rk = P.rank(items, today).map(r => r.it.id);
eq('rank: geçmiş ve bugün önde', rk.slice(0, 3), ['a', 'h', 'b']);
eq('rank: kapalı görev dışarıda', rk.indexOf('g'), -1);
eq('rank: ne acil ne önemli en sonda', rk[rk.length - 1], 'e');
// --- günlük plan ---
const day = P.planDay(items, today);
eq('planDay: ilk seçim geçmiş görev', day.picks[0].id, 'a');
eq('planDay: seçimler ≤5', day.picks.length <= 5, true);
eq('planDay: gerekçe var', /süresi 1 gün geçti/.test(day.picks[0].why), true);
const dp = day.proposals.map(p => p.id + '>' + p.due);
eq('planDay: geçmiş görev bugüne önerilir', dp.indexOf('a>' + today) >= 0, true);
eq('planDay: tekrarlayan görev için öneri yok', day.proposals.filter(p => p.id === 'h').length, 0);
eq('planWeek: tekrarlayan görev için öneri yok', P.planWeek(items, today).proposals.filter(p => p.id === 'h').length, 0);
eq('planDay: yalnız due önerisi (kullanıcı onayı olmadan veri değişmez)', day.proposals.every(p => p.op === 'due'), true);
eq('planDay: giriş verisi değişmedi', JSON.stringify(items), snap);
// --- haftalık plan ---
const wk = P.planWeek(items, today);
eq('planWeek: 7 gün', wk.days.length, 7);
eq('planWeek: günde ≤3 yeni yerleştirme', wk.days.every(d => d.tasks.length <= 3 + 1), true);
const where = {}; wk.days.forEach(d => d.tasks.forEach(t => where[t.id] = d.ymd));
eq('planWeek: geçmiş görev bugüne', where.a, today);
eq('planWeek: tarihi bu hafta olan yerinde', where.c, '2026-12-04');
eq('planWeek: ne acil ne önemli sonraya', wk.later.map(t => t.id).indexOf('e') >= 0, true);
eq('planWeek: önemli tarihsiz yarından sonra', where.d > today, true);
eq('planWeek: giriş verisi değişmedi', JSON.stringify(items), snap);
eq('planWeek: kapalı görev yok', where.g, undefined);
// --- önce hangisi ---
const f = P.first(items, today);
eq('first: pick', f.pick.id, 'a');
eq('first: boş liste', P.first([], today).pick, null);
eq('first: metin', /^Komutanım, önce “Toner sayımı” görevine/.test(P.render(f, today)), true);
eq('render day askerî giriş', P.render(day, today).indexOf('Komutanım, planınızı arz ediyorum.') === 0, true);
eq('render boş plan', P.render(P.planDay([], today), today), 'Komutanım, bugün için bekleyen görev yok; emrinizdeyim. Arz ederim.');
eq('speak kısa', P.speak(day).length < 200, true);
// --- model çıktısı ayrıştırma ---
eq('parseSteps', P.parseSteps('Elbette!\n1. Ön hazırlık yap.\n2. Malzemeleri **topla**\n3) Raporu yaz\n- Raporu yaz\nBitti', 5), ['Ön hazırlık yap', 'Malzemeleri topla', 'Raporu yaz']);
eq('parseSteps liste yoksa boş', P.parseSteps('Komutanım bunu yapamam.'), []);
eq('parseSteps üst sınır', P.parseSteps('1. a bir iki\n2. b bir iki\n3. c bir iki\n4. d bir iki\n5. e bir iki\n6. f bir iki', 5).length, 5);
const bp = P.breakdownProposals('Tatbikat', ['Planı yaz', 'Onay al', 'Uygula'], today);
eq('breakdownProposals tarih+ayrıntı', bp.map(p => [p.op, p.due, p.detail]), [['add', '2026-12-02', 'Hedef: Tatbikat'], ['add', '2026-12-03', 'Hedef: Tatbikat'], ['add', '2026-12-04', 'Hedef: Tatbikat']]);
eq('tidyNarrative 3 cümle', P.tidyNarrative('Bir. İki. Üç. Dört. Beş.'), 'Bir. İki. Üç.');
eq('tidyNarrative markdown temiz', P.tidyNarrative('**Komutanım**, tamam.\n\n- liste'), 'Komutanım, tamam.');
// --- istem: plan metni modele yalnızca görev metni/tarih/gerekçe verir ---
const pr = P.buildPrompt(day, today);
eq('prompt askerî persona + yalnız verilen adlar', /Turan/.test(pr.system) && /AYNEN/.test(pr.system) && pr.temp === 0.1, true);
eq('prompt yalnız görev adları (plan sırasıyla)', pr.user, 'Görevler: ' + day.picks.map(t => t.text).join('; ') + '\nYanıt:');
// --- doğrulama (grounding) ---
const nm = ['Toner sayımı', 'Bütçe raporu'];
eq('grounded: doğru özet', P.grounded('Komutanım, planınızı arz ediyorum: önce toner sayımı, ardından bütçe raporu.', nm).ok, true);
eq('grounded: uydurma ad reddedilir', P.grounded('Komutanım, önce toner sayımı, ardından Kırk Yıl Savaşı planı.', nm).ok, false);
eq('grounded: uydurma sayı reddedilir', P.grounded('Komutanım, 150 toner sayımı yapılacak.', nm).ok, false);
eq('grounded: görev adı hiç yoksa reddedilir', P.grounded('Komutanım, planınızı arz ediyorum.', nm).ok, false);
eq('grounded: ek açıklama reddedilir', P.grounded('Komutanım, planınızı arz ediyorum: Öncelikle yıllık rapor hazırlayacağım, ardından detaylı analiz.', ['Yıllık rapor']).ok, false);
// --- sohbet ön denetimi ---
[['Yarın hava nasıl olur?', 'live'], ['Dolar kaç lira?', 'live'], ['Son dakika haberleri ne?', 'live'], ['Bugün günlerden ne?', 'live'],
 ['Su kaç derecede kaynar?', 'fact'], ['Atatürk kimdir?', 'fact'], ['En yüksek dağ hangisi?', 'fact'],
 ['Bugün moralim bozuk, ne yapmalıyım?', 'chat'], ['Sen kimsin?', 'chat'], ['Nasıl daha verimli çalışırım?', 'chat'], ['Uykum var', 'chat']].forEach(([q, k]) => eq('chatKind ' + q, P.chatKind(q), k));
eq('tidyChat soru yankısı atılır', P.tidyChat('Komutanım, Python nedir? Python bir dildir.', 'x'), 'Python bir dildir.'.replace(/^/, 'Komutanım, p').replace('Komutanım, pPython', 'Komutanım, python'));
eq('tidyChat uydurma sayı → null', P.tidyChat('Komutanım, su 25 derecede kaynar.', 'su ne zaman kaynar'), null);
eq('tidyChat en çok 2 cümle', P.tidyChat('Komutanım, bir. İki. Üç.', 'x'), 'Komutanım, bir. İki.');
eq('prompt görevleri içerir', /Toner sayımı/.test(pr.user), true);
eq('prompt Gizli Hat verisi taşımaz', /gizli|0x|onion/i.test(pr.user), false);
// --- ağ/köprü yok ---
const src = require('fs').readFileSync(path.join(SRC, 'planner.js'), 'utf8');
eq('planner.js no network/bridge', /fetch\(|XMLHttpRequest|TuranNative|WebSocket/i.test(src), false);
console.log(fail ? '\nBAŞARISIZ: ' + fail : '\nTÜM TESTLER GEÇTİ');
process.exit(fail ? 1 : 0);
