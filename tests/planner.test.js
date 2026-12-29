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
// --- v1.9.0 sohbet ön denetimi: genel bilgi kilidi (FACT_REPLY) kaldırıldı ---
[['Yarın hava nasıl olur?', 'live'], ['Dolar kaç lira?', 'live'], ['Son dakika haberleri ne?', 'live'],
 ['Bugün günlerden ne?', 'chat'], ['Su kaç derecede kaynar?', 'chat'], ['Atatürk kimdir?', 'chat'],
 ['En yüksek dağ hangisi?', 'chat'], ['Siber güvenlikte sıfır güven nedir?', 'chat'],
 ['Bugün moralim bozuk, ne yapmalıyım?', 'chat'], ['Sen kimsin?', 'chat'], ['Nasıl daha verimli çalışırım?', 'chat'], ['Uykum var', 'chat']].forEach(([q, k]) => eq('chatKind ' + q, P.chatKind(q), k));
eq('FACT_REPLY kaldırıldı', P.FACT_REPLY, '');
eq('tidyChat soru yankısı atılır', P.tidyChat('Komutanım, Python nedir? Python bir dildir.', 'x'), 'Komutanım, python bir dildir.');
eq('tidyChat sayıları korur (genel bilgi)', P.tidyChat('Komutanım, su deniz seviyesinde 100 derecede kaynar.', 'su kaç derecede kaynar'), 'Komutanım, su deniz seviyesinde 100 derecede kaynar.');
eq('tidyChat çok cümleli doğal yanıtı korur', P.tidyChat('Komutanım, birinci cümle. İkinci cümle. Üçüncü cümle.', 'x'), 'Komutanım, birinci cümle. İkinci cümle. Üçüncü cümle.');
eq('prompt görevleri içerir', /Toner sayımı/.test(pr.user), true);
eq('prompt Gizli Hat verisi taşımaz', /gizli|0x|onion/i.test(pr.user), false);

// --- v1.9.0 doğal planlama ifadeleri ---
eq('detect doğal günlük plan', P.detect('bugünü benim için planla').mode, 'plan_day');
eq('detect doğal haftalık plan', P.detect('haftalık çalışma planı yap').mode, 'plan_week');
eq('detect doğal hedef bölme', P.detect('siber güvenlik çalışmasını adımlara böl').mode, 'breakdown');
eq('detect hedef adı temiz', P.detect('siber güvenlik çalışmasını adımlara böl').goal, 'Siber güvenlik');

// --- v1.9.0 doğal sistem düzenleme eylemleri ---
eq('sysAction karanlık tema', P.detectSystemAction('karanlık temaya geç').value, 'dark');
eq('sysAction açık tema', P.detectSystemAction('açık temayı aç').value, 'light');
eq('sysAction otomatik tema', P.detectSystemAction('otomatik temaya geç').value, 'auto');
eq('sysAction sesli yanıt aç', P.detectSystemAction('sesli yanıtı aç').value, true);
eq('sysAction sesli yanıt kapat', P.detectSystemAction('sesli yanıtı kapat').value, false);
eq('sysAction sürekli dinleme aç', P.detectSystemAction('sürekli dinlemeyi aç').key, 'contListen');
eq('sysAction arşiv sekmesi', P.detectSystemAction('arşiv sekmesine geç').view, 'arsiv');
eq('sysAction hatırlatma ayarı', P.detectSystemAction('hatırlatma ayarını aç').section, 'schedule');
eq('sysAction tekmil ayarı', P.detectSystemAction('tekmil ayarını aç').section, 'schedule');
eq('sysAction görev acil yap', P.detectSystemAction('sunum işini acil yap').acil, true);
eq('sysAction görev acil hedef', P.detectSystemAction('sunum işini acil yap').target, 'sunum');
eq('sysAction görev önemli yap', P.detectSystemAction('rapor görevini önemli yap').imp, true);
eq('sysAction görev aciliyet kaldır', P.detectSystemAction('fatura işinin aciliyetini kaldır').acil, false);
eq('sysAction tekil görev sil', P.detectSystemAction('deneme görevini sil').target, 'deneme');
eq('sysAction toplu silme engelli', P.detectSystemAction('tüm görevleri sil'), null);
eq('sysAction hepsini silme engelli', P.detectSystemAction('hepsini görevini sil'), null);

// --- v1.9.0 çok turlu bağlam istemi & kırpma (2048 token güvenli) ---
const ctx = {
  today: '2026-12-27', weekday: 'pazar', time: '18:00',
  settings: { theme: 'dark', autoSpeak: true, contListen: false },
  items: [
    { id: '1', text: 'Toner sayımı', status: 'open', prio: 'acil', due: '2026-12-27' },
    { id: '2', text: 'Sunum hazırla', status: 'open', imp: true },
    { id: '3', text: 'Bitmiş iş', status: 'done' },
  ]
};
const sum = P.buildContextSummary(ctx);
eq('context tarih içerir', /2026-12-27/.test(sum) && /18:00/.test(sum), true);
eq('context açık görevi içerir', /Toner sayımı/.test(sum) && /Sunum hazırla/.test(sum), true);
eq('context kapanan görevi içermez', /Bitmiş iş/.test(sum), false);
eq('context Gizli Hat verisi içermez', /0x|onion|gizli hat/i.test(sum), false);

const longHist = [];
for (let i = 0; i < 16; i++) {
  longHist.push({ role: 'user', text: 'Soru ' + i + ' ' + 'a'.repeat(180) });
  longHist.push({ role: 'assistant', text: 'Yanıt ' + i + ' ' + 'b'.repeat(180) });
}
const trimmed = P.trimHistory(longHist, 5, 1100);
eq('trimHistory en çok 10 mesaj', trimmed.length <= 10, true);
eq('trimHistory son turu korur', /Soru 15/.test(trimmed[trimmed.length - 2].text), true);

const convPr = P.buildConversationalPrompt('Peki hangisinden başlayayım?', ctx, longHist);
eq('convPrompt bütçe <= 3200 char', (convPr.system.length + convPr.user.length) <= 3250, true);
eq('convPrompt maxTokens >= 240', convPr.maxTokens >= 240 && convPr.maxTokens <= 320, true);
eq('convPrompt doğal temp', convPr.temp >= 0.3 && convPr.temp <= 0.6, true);
eq('convPrompt geçmiş içerir', /Önceki konuşma:/.test(convPr.user), true);

// --- v1.9.0 [[EYLEM:{...}]] ayrıştırıcı & güvenlik temizliği ---
const p1 = P.tidyConversational('Emredersiniz komutanım, raporu acil olarak ekledim. [[EYLEM:{"tur":"gorev_ekle","metin":"Rapor toplantısı","acil":true,"tarih":"2026-12-28"}]]');
eq('eylem etiketi metinden temizlenir', /EYLEM|\[\[/.test(p1.text), false);
eq('eylem gorev_ekle ayrıştırılır', p1.actions.length === 1 && p1.actions[0].tur === 'gorev_ekle' && p1.actions[0].acil === true && p1.actions[0].tarih === '2026-12-28', true);

const p2 = P.tidyConversational('Tema koyu yapıldı komutanım. [[EYLEM:{"tur":"tema","deger":"koyu"}]] [[EYLEM:{"tur":"ayar","anahtar":"autoSpeak","deger":true}]]');
eq('çoklu eylem ayrıştırılır', p2.actions.length === 2 && p2.actions[0].deger === 'dark' && p2.actions[1].anahtar === 'autoSpeak', true);

const pBad = P.tidyConversational('Merhaba komutanım. [[EYLEM:{bozuk json]] [[EYLEM:{"tur":"yasak_komut"}]] [[EYLEM:{"tur":"gorev_sil","hedef":"tüm görevler"}]] [[EYLEM:{"tur":"tema"');
eq('bozuk/yasak eylem güvenle reddedilir', pBad.actions.length, 0);
eq('bozuk/kapanmamış etiket metinden silinir', pBad.text, 'Merhaba komutanım.');

// --- v1.9.1 ASR normalizasyonu & yalın 1B/4B istem ---
eq('norm çoran → Turan', P.normalizeTranscript('çoran asistanı aç'), 'Turan asistanı aç');
eq('norm komutanim + eyzenhaver', P.normalizeTranscript('komutanim eyzenhaver matrisini aç'), 'komutanım Eisenhower matrisini aç');
eq('norm cemma 3 → Gemma 3', P.normalizeTranscript('cemma 3 modeli indir'), 'Gemma 3 modeli indir');
eq('norm normal cümleye dokunmaz', P.normalizeTranscript('Bugün hava çok güzel, yürüyüş yapalım.'), 'Bugün hava çok güzel, yürüyüş yapalım.');
eq('needsActionHint bilgi sorusunda false', P.needsActionHint('Siber güvenlikte sıfır güven nedir?'), false);
eq('needsActionHint görev eklemede true', P.needsActionHint('Yarın sabah raporu acil olarak ekle'), true);
const chatOnlyPr = P.buildConversationalPrompt('Siber güvenlikte sıfır güven nedir?', ctx, []);
eq('yalın istemde EYLEM şeması şişkinliği yok', /EYLEM/.test(chatOnlyPr.system), false);
eq('yalın istem kompakt (< 900 char)', chatOnlyPr.system.length < 900, true);
const actPr = P.buildConversationalPrompt('Yarın sabah raporu acil olarak ekle', ctx, []);
eq('eylem isteğinde EYLEM ipucu eklenir', /EYLEM/.test(actPr.system), true);

eq('style fast maxTokens < balanced < social',
  P.buildConversationalPrompt('Merhaba', ctx, [], 'fast').maxTokens < P.buildConversationalPrompt('Merhaba', ctx, [], 'balanced').maxTokens
  && P.buildConversationalPrompt('Merhaba', ctx, [], 'balanced').maxTokens < P.buildConversationalPrompt('Merhaba', ctx, [], 'social').maxTokens, true);
eq('style default balanced', P.buildConversationalPrompt('Merhaba', ctx, []).style, 'balanced');

// --- ağ/köprü yok ---
const src = require('fs').readFileSync(path.join(SRC, 'planner.js'), 'utf8');
eq('planner.js no network/bridge', /fetch\(|XMLHttpRequest|TuranNative|WebSocket/i.test(src), false);
// v1.9.2 regresyon: kavramsal sorular canlı veri kilidine takılmaz, hızlı sohbet/düşünme kipi ve kibar görev komutları tanınır
eq('v1.9.2 chatKind Bitcoin nedir → chat', P.chatKind('Bitcoin nedir?'), 'chat');
eq('v1.9.2 chatKind Deprem nasıl oluşur → chat', P.chatKind('Deprem nasıl oluşur?'), 'chat');
eq('v1.9.2 chatKind Enflasyon nedir → chat', P.chatKind('Enflasyon nedir, kısaca açıklar mısın?'), 'chat');
eq('v1.9.2 chatKind Bugün deprem oldu mu → live', P.chatKind('Bugün deprem oldu mu?'), 'live');
eq('v1.9.2 chatKind Bugün dolar kaç lira → live', P.chatKind('Bugün dolar kaç lira?'), 'live');
eq('v1.9.2 sysAction hızlı sohbet moduna geç', P.detectSystemAction('hızlı sohbet moduna geç')?.value, 'fast');
eq('v1.9.2 sysAction hızlı düşünme moduna geç', P.detectSystemAction('hızlı düşünme moduna geç')?.value, 'fast');
eq('v1.9.2 detect bugün ne yapmalıyım', P.detect('bugün ne yapmalıyım')?.mode, 'plan_day');
eq('v1.9.2 sysAction kibar acil yap', P.detectSystemAction('rapor görevini acil yapabilir misin?')?.type, 'reprioritize');
eq('v1.9.2 sysAction kibar tekil sil', P.detectSystemAction('deneme görevini siler misin?')?.type, 'task_delete');
eq('v1.9.3 chatKind Altın atom numarası → chat', P.chatKind('Altın elementinin atom numarası kaçtır'), 'chat');
eq('v1.9.3 chatKind Fenerbahçe maçı kaç kaç bitti → live', P.chatKind('Fenerbahçe maçı kaç kaç bitti'), 'live');
eq('v1.9.3 sysAction acil değil yap', P.detectSystemAction('sunum görevini acil değil yap')?.acil, false);
console.log(fail ? '\nBAŞARISIZ: ' + fail : '\nTÜM TESTLER GEÇTİ');
process.exit(fail ? 1 : 0);
