// v1.5.1 çevrimdışı Türkçe komut katmanı (intent.js) birim testleri: node tests/intent.test.js
// Saat sabit: 2026-12-01 Salı 10:00 (Europe/Istanbul)
const path = require('path');
const SRC = process.env.WEB_SRC || path.join(__dirname, '..', 'web');
const T = require(path.join(SRC, 'intent.js'));
const C = require(path.join(SRC, 'comm.js'));
const NOW = Date.parse('2026-12-01T10:00:00+03:00');
let fail = 0, n = 0;
function eq(name, got, exp) {
  n++; const g = JSON.stringify(got), e = JSON.stringify(exp);
  if (g !== e) { fail++; console.log('✗', name, '\n   got', g, '\n   exp', e); } else console.log('✓', name);
}
const P = (s) => T.parse(s, { now: NOW });
const I = (s) => P(s).intent;
const ist = (ms) => new Date(ms).toLocaleString('sv-SE', { timeZone: 'Europe/Istanbul' }).slice(0, 16);

// --- İstenen örnekler ---
eq('Turan, şu görevi kaydet → görev sor', [I('Turan, şu görevi kaydet'), P('Turan, şu görevi kaydet').slots], ['ask_task', { kind: 'task' }]);
eq('toner sayımını tamamladık kapat', [I('toner sayımını tamamladık kapat'), P('toner sayımını tamamladık kapat').slots.q], ['task_close', 'toner sayımını']);
eq('gizli hattı aç → yalnızca yerel', [I('gizli hattı aç'), P('gizli hattı aç').localOnly], ['gizli_open', true]);
eq('Turan gizli hattı aç', I('Turan, gizli hattı aç'), 'gizli_open');
eq('cüzdan → yerel cüzdan', [I('cüzdanı aç'), P('cüzdanı aç').localOnly], ['cuzdan_open', true]);
eq('bakiye → yerel cüzdan', [I('bakiyem ne kadar'), P('Turan bakiye').localOnly], ['cuzdan_open', true]);
eq('cuzdan (aksansız)', I('cuzdan'), 'cuzdan_open');
eq('Emir eri Turan uyandırma', I('Emir eri Turan, şu görevi kaydet'), 'ask_task');

// --- Görev kaydet / ekle (tarih + ayrıntı) ---
let p = P('yarın toner sayımı görevi ekle');
eq('yarın … görevi ekle', [p.intent, p.slots.text, p.slots.due], ['task_add', 'Toner sayımı', '2026-12-02']);
p = P('görev ekle: cuma günü rapor teslimi, detay: 3 sayfa');
eq('görev ekle + cuma + detay', [p.intent, p.slots.text, p.slots.due, p.slots.detail], ['task_add', 'Rapor teslimi', '2026-12-04', '3 sayfa']);
p = P('yarın 10da toner sayımı görevi ekle detay: B blok');
eq('sonda detay', [p.intent, p.slots.text, p.slots.detail], ['task_add', 'Toner sayımı', 'B blok']);
p = P('15 aralık envanter kontrolü kaydet');
eq('15 aralık', [p.intent, p.slots.due], ['task_add', '2026-12-15']);
p = P('acil olarak jeneratör bakımı görevini ekle');
eq('acil görev', [p.intent, p.slots.acil], ['task_add', true]);
eq('görevi kaydet (boş) → sor', I('görevi kaydet'), 'ask_task');
eq('ASCII: gorevi kaydet', I('su gorevi kaydet'), 'ask_task');

// --- Görev kapat ---
eq('kapat: fatura', [I('kapat: fatura ödemesi'), P('kapat: fatura ödemesi').slots.q], ['task_close', 'fatura ödemesi']);
eq('… tamamlandı', I('rapor tamamlandı'), 'task_close');
eq('… bitti', I('jeneratör bakımı bitti'), 'task_close');
eq('… işini hallettik', I('toner işini hallettik'), 'task_close');

// --- Not / listele / hatırlatıcı ---
eq('not al:', [I('not al: kartuş siparişi verilecek'), P('not al: kartuş siparişi verilecek').slots.text], ['note', 'Kartuş siparişi verilecek']);
eq('not al (boş) → sor', [I('not al'), P('not al').slots.kind], ['ask_task', 'note']);
eq('bugün ne var', [I('bugün ne var'), P('bugün ne var').slots.which], ['list', 'today']);
eq('acil işleri oku', P('acil işleri oku').slots.which, 'urgent');
eq('arz et', [I('arz et'), P('arz et').slots.which], ['list', 'open']);
eq('görevleri listele', I('görevleri listele'), 'list');
p = P('yarın saat 10da raporu hatırlat');
eq('hatırlatıcı yarın 10', [p.intent, ist(p.slots.at), p.slots.text], ['remind', '2026-12-02 10:00', 'Raporu']);
p = P('bu akşam dokuzda ilacı hatırlat');
eq('bu akşam dokuzda', [p.intent, ist(p.slots.at)], ['remind', '2026-12-01 21:00']);
p = P('20 dakika sonra çayı hatırlat');
eq('20 dakika sonra', [p.intent, ist(p.slots.at)], ['remind', '2026-12-01 10:20']);
eq('hatırlatıcı kur (zamansız)', I('toplantıyı hatırlat'), 'remind_notime');

// --- Ayarlar (mevcut ayarlara eşlenir) ---
eq('sesli okumayı aç', P('sesli okumayı aç').slots, { key: 'autoSpeak', value: true });
eq('sesli okumayı kapat', P('sesli okumayı kapat').slots, { key: 'autoSpeak', value: false });
eq('koyu temaya geç', P('koyu temaya geç').slots, { key: 'theme', value: 'dark' });
eq('açık tema', P('açık tema yap').slots, { key: 'theme', value: 'light' });
eq('eller serbest aç', P('eller serbest modu aç').slots, { key: 'contListen', value: true });
eq('bulutu kapat', P('bulut modunu kapat').slots, { key: 'cloud', value: false });
eq('hafta içi arz saati', P('hafta içi arz saatini 08:30 yap').slots, { key: 'schedule', day: 'wd', slot: 'arz', value: '08:30' });

// --- Gizli Hat verisi asla çözümlenmez / buluta adaylanmaz ---
eq('0x kimliği → gizli_open', I('0x' + 'ab'.repeat(32) + ' kişisine yaz'), 'gizli_open');
eq('onion → gizli_open', I('abcdefghijklmnopqrstuvwxyz234567abcdefghijklmnopqrstuvwx.onion ekle'), 'gizli_open');
eq('gizli hatta mesaj → gizli_open', I('gizli hatta Mehmete mesaj at'), 'gizli_open');

// --- Bulanık eşleştirme + belirsizlikte onay ---
const items = [
  { id: 'a', text: 'Toner sayımı yapılacak', status: 'open' },
  { id: 'b', text: 'Toner siparişi verilecek', status: 'open' },
  { id: 'c', text: 'Jeneratör bakımı', status: 'open' },
  { id: 'd', text: 'Fatura ödemesi', status: 'done' }];
let d = T.decideMatch(T.matchTasks('toner sayımını', items));
eq('tek eşleşme (toner sayımı)', d.item && d.item.id, 'a');
d = T.decideMatch(T.matchTasks('jenaratör bakımı', items));
eq('yazım hatasına dayanıklı', d.item && d.item.id, 'c');
d = T.decideMatch(T.matchTasks('toner', items));
eq('belirsiz → seçenek sor', [!!d.options, (d.options || []).map(x => x.id).sort()], [true, ['a', 'b']]);
d = T.decideMatch(T.matchTasks('fatura', items));
eq('kapalı görev eşleşmez', !!d.none, true);
eq('cevap: evet', T.parseAnswer('evet', 1), { yes: true });
eq('cevap: ikincisi', T.parseAnswer('ikincisi', 2), { index: 1 });
eq('cevap: 1', T.parseAnswer('1', 2), { index: 0 });
eq('cevap: vazgeç', T.parseAnswer('vazgeç', 2), { no: true });

// --- Askerî üslup ---
eq('kaydedildi, arz ederim', /kaydedildi.*Arz ederim\.$/.test(T.SAY.added({ text: 'X' })), true);
eq('Emredersiniz komutanım', /^Emredersiniz komutanım/.test(T.SAY.closed({ text: 'X' })), true);

// --- İletişim komutları (comm.js) çözümleyiciyle çakışmamalı: app.js bunları yalnız unknown/research'te dener ---
["Ahmet'i ara", "Mehmet'e evde olduğumu mesaj at", "Ayşe'ye yolda olduğumu yaz", "Ali'ye toplantıya geç kalacağımı SMS at" ].forEach(s => {
  const c = C.parse(s); eq('comm geçişi: ' + s, [!!c, ['unknown', 'research'].includes(I(s))], [true, true]);
});
// --- v1.5.1: X özeti kaldırıldı → artık özel komut değil (not/buluta düşer)
eq('Twitter\'ı özetle → unknown', I("Twitter'ı özetle"), 'unknown');
// --- v1.5.1 tekrarlayan görev, hassas bölge, tekmil raporu
p = P('her pazartesi nöbet çizelgesi görevi ekle'); eq('her pazartesi → haftalık', [p.intent, p.slots.text, p.slots.rec, p.slots.due], ['task_add', 'Nöbet çizelgesi', 'weekly', '2026-12-07']);
p = P('her ayın 15i kira ödemesi görevi kaydet'); eq('her ayın 15i → aylık', [p.slots.text, p.slots.rec, p.slots.due], ['Kira ödemesi', 'monthly', '2026-12-15']);
p = P('her gün jeneratör kontrolü görevi ekle'); eq('her gün → günlük (bugün)', [p.slots.rec, p.slots.due], ['daily', '2026-12-01']);
p = P('haftalık rapor görevi ekle'); eq('"haftalık rapor" tekrar değil', [p.slots.text, p.slots.rec], ['Haftalık rapor', undefined]);
eq('hassas bölge modunu aç', P('Turan, hassas bölge modunu aç').slots, { key: 'secureZone', value: true });
eq('hassas bölge modunu kapat (ASCII)', P('hassas bolge modunu kapat').slots, { key: 'secureZone', value: false });
eq('tekmil raporu → günlük', [I('tekmil raporu çıkar'), P('tekmil raporu çıkar').slots.range], ['report', 'today']);
eq('haftalık tekmil raporu', P('haftalık tekmil raporu hazırla').slots.range, 'week');
eq('tekmil ver hâlâ arz', I('tekmil ver'), 'list');
// --- Tanınmayan istek → unknown (bulut açıksa buluta, değilse not) ---
eq('serbest istek → unknown', I('bu hafta neye öncelik vermeliyim sence'), 'unknown');

// --- v1.5.2 Acil/Önemli matrisi (yalnız cihazda: localOnly)
[['matrisi göster', true], ['Turan, matrisi göster', true], ['eisenhower matrisi', true], ['acil önemli tablosu', true], ['Turan matrisi aç', true],
 ['matrisi kapat', false], ['listeye dön', false], ['liste görünümüne dön', false]].forEach(([s, show]) => {
  const q = P(s); eq('matrix: ' + s, [q.intent, q.slots.show, q.localOnly], ['matrix', show, true]);
});
p = P('önemli olarak bütçe planı görevini ekle'); eq('önemli olarak → imp', [p.intent, p.slots.text, p.slots.imp, p.slots.acil], ['task_add', 'Bütçe planı', true, false]);
p = P('acil ve önemli jeneratör bakımı görevini ekle'); eq('acil ve önemli → both', [p.slots.text, p.slots.imp, p.slots.acil], ['Jeneratör bakımı', true, true]);
p = P('önemli olarak yarın rapor görevi ekle'); eq('önemli + tarih', [p.slots.text, p.slots.imp, p.slots.due], ['Rapor', true, '2026-12-02']);
p = P('toplantının önemli noktalarını not al'); eq('ortadaki önemli sözcüğü metinde kalır', [p.intent, p.slots.text, p.slots.imp], ['note', 'Toplantının önemli noktalarını', undefined]);
p = P('acil olarak jeneratör bakımı görevini ekle'); eq('acil tek başına imp vermez', [p.slots.acil, p.slots.imp], [true, undefined]);
eq('matris ekleme komutunu yutmaz', I('matris konusu görevini ekle'), 'task_add');

// --- v1.5.3 konuşma hızı (yalnız cihazda: localOnly; Google TTS yok)
[['daha yavaş konuş', { key: 'speechRate', adj: 'slower', session: false }],
 ['daha hızlı konuş', { key: 'speechRate', adj: 'faster', session: false }],
 ['normal hızda konuş', { key: 'speechRate', value: 1, session: false }],
 ['yavaş konuş', { key: 'speechRate', value: 0.75, session: false }],
 ['hızlı konuş', { key: 'speechRate', value: 1.4, session: false }],
 ['konuşma hızını 0,8 yap', { key: 'speechRate', value: 0.8, session: false }],
 ['konuşma hızını yüzde 80 yap', { key: 'speechRate', value: 0.8, session: false }],
 ['şimdilik daha yavaş konuş', { key: 'speechRate', adj: 'slower', session: true }],
 ['yalnız bu oturum hızlı konuş', { key: 'speechRate', value: 1.4, session: true }]].forEach(([s, slots]) => {
  const q = P(s);
  eq('hız: ' + s, [q.intent, q.localOnly, q.slots.key, q.slots.adj, q.slots.value, q.slots.session],
     ['setting', true, slots.key, slots.adj, slots.value, slots.session]);
});
eq('Speech.clamp 0.4→0.5', T.Speech.clamp(0.4), 0.5);
eq('Speech.clamp 2.5→2', T.Speech.clamp(2.5), 2);
eq('Speech.label 0.75', T.Speech.label(0.75), 'Yavaş');
eq('Speech.label 1', T.Speech.label(1), 'Normal');
eq('Speech.label 1.4', T.Speech.label(1.4), 'Hızlı');
eq('Speech.parseNumber bir buçuk', T.Speech.parseNumber('bir buçuk'), 1.5);
eq('kalıcı daha yavaş 1→0.85', T.Speech.apply(1, null, { adj: 'slower' }), { permanent: 0.85, session: null, rate: 0.85 });
eq('oturum daha hızlı, kalıcı durur', T.Speech.apply(1, null, { adj: 'faster', session: true }), { permanent: 1, session: 1.15, rate: 1.15 });
eq('oturum iptali: value kalıcı yazar', T.Speech.apply(1, 1.4, { value: 0.75 }), { permanent: 0.75, session: null, rate: 0.75 });

eq('uyanma sözcüğünü aç', [I('uyanma sözcüğünü aç'), P('uyanma sözcüğünü aç').slots.key, P('uyanma sözcüğünü aç').slots.value, P('uyanma sözcüğünü aç').localOnly], ['setting', 'wakeWord', true, true]);
eq('uyanma sözcüğünü kapat', P('Turan, uyanma sözcüğünü kapat').slots, { key: 'wakeWord', value: false, localOnly: true });

// --- v1.5.6 küçük sohbet (kural tabanlı) ---
{
  const ST = (s, c) => T.SmallTalk.reply(s, Object.assign({ now: NOW, openCount: 3, seed: 0 }, c || {}));
  eq('sohbet: günaydın', ST('Günaydın Turan'), 'Günaydın komutanım. Emrinizdeyim.');
  eq('sohbet: nasılsın', /komutanım/.test(ST('Turan nasılsın')), true);
  eq('sohbet: teşekkürler', /komutanım/.test(ST('teşekkürler')), true);
  eq('sohbet: saat kaç', ST('saat kaç'), 'Saat 10:00 komutanım.');
  eq('sohbet: günlerden ne', ST('bugün günlerden ne'), 'Bugün 1 Aralık 2026, Salı komutanım.');
  eq('sohbet: kaç görevim var', ST('kaç görevim var'), 'Açık 3 göreviniz var komutanım.');
  eq('sohbet: görev cümlesi kapılmaz', ST('yarın toner sayımı görevi ekle'), null);
  eq('sohbet: not cümlesi kapılmaz', ST('nasılsın diye Ahmet’e mesaj yaz'), null);
  eq('sohbet: uzun cümle null', ST('günaydın bugün toplantıya geç kalacağım bunu not al'), null);
  eq('sohbet: parse hâlâ görev', I('yarın toner sayımı görevi ekle'), 'task_add');
}

eq('v1.9.3 soru cümlesi bitti task_close olmaz', I('Osmanlı Devleti ne zaman bitti'), 'unknown');
eq('v1.9.3 maç sorusu bitti task_close olmaz', I('Fenerbahçe maçı kaç kaç bitti'), 'unknown');
eq('v1.9.3 Eisenhower açıklaması matrix olmaz', I('Eisenhower matrisini kısaca anlatır mısın'), 'unknown');
console.log(`\n${n - fail}/${n} geçti`);

process.exit(fail ? 1 : 0);
