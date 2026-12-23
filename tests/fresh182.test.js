// v1.8.2 TUR-23: ilk kurulum temiz — kaynakta örnek/hazır iş (SEED) yok; boş durum yalnız kayıt yoksa kurulur.
const fs = require('fs'), path = require('path');
const W = process.env.WEB_SRC || path.join(__dirname, '..', 'web');
let n = 0, bad = 0;
function ok(name, c) { n++; if (!c) bad++; console.log((c ? '✓ ' : '✗ ') + name); }
const app = fs.readFileSync(path.join(W, 'app.js'), 'utf8');
ok('SEED dizisi yok', !/\bSEED\b/.test(app));
ok('seed kimlikli hazır iş yok', !/id:\s*'seed'/.test(app));
for (const t of ['Haftalık rapor hazırlığı', 'Toplantı notlarını düzenle', 'Fatura ödemesi kontrolü', 'Sözleşme yenileme takibi', 'Ofis malzemesi siparişi'])
  ok('hazır iş metni yok: ' + t, !app.includes(t));
const load = app.slice(app.indexOf('function load()'), app.indexOf('function cleanupOrphans'));
ok('boş durum yalnız kayıtlı durum yoksa kurulur (if (!state))', /if \(!state\) \{[\s\S]*items: \[\]/.test(load));
ok('kayıtlı durum olduğu gibi ayrıştırılır', /state = JSON\.parse\(raw\)/.test(load));
ok('ilk durumda items boş dizi', /items: \[\]/.test(load) && !/items\.push/.test(load));
const html = fs.readFileSync(path.join(W, 'index.html'), 'utf8');
ok('boş liste metni', html.includes('Komutanım, takipte açık iş bulunmuyor.'));
console.log('SONUÇ %d/%d', n - bad, n);
process.exit(bad ? 1 : 0);
