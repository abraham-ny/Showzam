// Runs Code.gs under Node with stand-ins for the Google services.
const vm = require('vm'), fs = require('fs'), assert = require('assert'), path = require('path');
const books = {}, cache = new Map(), props = { WYZIE_KEY: 'k', TMDB_TOKEN: 't' };
let inSheet = false;
let upstream = { code: 200, body: '{"match":null}' }, lastUrl = '';
function sheet() {
  const d = [];
  return {
    d, appendRow: r => d.push(r), getLastRow: () => d.length,
    getDataRange: () => ({ getValues: () => d.map(r => r.slice()) }),
    getRange: (row, col, n = 1, m = 1) => ({
      setValue: v => { d[row - 1] = d[row - 1] || []; d[row - 1][col - 1] = v; },
      setValues: vs => vs.forEach((r, i) => { d[row - 1 + i] = d[row - 1 + i] || []; r.forEach((v, j) => { d[row - 1 + i][col - 1 + j] = v; }); }),
      getValues: () => d.slice(row - 1, row - 1 + n).map(r => r.slice(col - 1, col - 1 + m)),
    }),
    deleteRows: (a, n) => d.splice(a - 1, n),
  };
}
const ctx = {
  console,
  SpreadsheetApp: {
    getActiveSpreadsheet: () => ({ getSheetByName: n => books[n], insertSheet: n => (books[n] = sheet()), getSpreadsheetTimeZone: () => 'Africa/Nairobi' }),
    getUi: () => { if (!inSheet) throw new Error('no UI here'); return {}; },
  },
  CacheService: { getScriptCache: () => ({ get: k => cache.get(k) || null, put: (k, v) => cache.set(k, v), remove: k => cache.delete(k), putAll: o => Object.entries(o).forEach(([k, v]) => cache.set(k, v)) }) },
  LockService: { getScriptLock: () => ({ tryLock: () => true, releaseLock() {} }) },
  PropertiesService: { getScriptProperties: () => ({ getProperty: k => props[k] }) },
  Utilities: { formatDate: (d, tz) => new Date(d.getTime() + (tz === 'Africa/Nairobi' ? 3 : 0) * 3600000).toISOString().slice(0, 10) },
  UrlFetchApp: { fetch: url => { lastUrl = url; return { getResponseCode: () => upstream.code, getContentText: () => upstream.body }; } },
  ContentService: { MimeType: { JSON: 'json' }, createTextOutput: s => ({ s, setMimeType() { return this; } }) },
};
vm.createContext(ctx);
for (const f of ['Code.gs', 'Admin.gs']) vm.runInContext(fs.readFileSync(path.join(__dirname, f), 'utf8'), ctx);
// Date must be the script realm's own for instanceof checks.
const run = s => vm.runInContext(s, ctx);
const id = n => `00000000-0000-0000-0000-${String(n).padStart(12, '0')}`;
const post = (action, payload, who = id(1)) => JSON.parse(ctx.doPost({ postData: { contents: JSON.stringify({ v: 1, action, payload, installationId: who }) } }).s);

ctx.setup(); ctx.setup();
assert.strictEqual(books.Providers.d.length, 5);
assert.strictEqual(post('tmdb', { path: 'search/movie', query: { query: 'Up & Away', year: '2009' } }).status, 200);
assert.ok(lastUrl.endsWith('search/movie?query=Up%20%26%20Away&year=2009'));
assert.strictEqual(JSON.parse(ctx.doGet({ parameter: { v: '1', action: 'config' } }).s).ok, true);
assert.strictEqual(JSON.parse(ctx.doGet({ parameter: { v: '1', action: 'dump' } }).s).status, 400);
assert.strictEqual(post('readSheet', {}).status, 400);
assert.strictEqual(post('identify', { lines: ['ab'] }).status, 400);
assert.strictEqual(post('tmdb', { path: 'account/1' }).status, 400);
assert.strictEqual(post('tmdb', { path: 'movie/603/../../account' }).status, 400);
assert.strictEqual(post('identify', { lines: ['I am your father'] }).status, 200);
assert.ok(lastUrl.startsWith('https://sub.wyzie.io/identify'));
upstream = { code: 500, body: 'secret detail' };
assert.strictEqual(post('quote', { q: 'hello there' }).data, '');
upstream = { code: 200, body: '[]' };
books.Providers.d[1][3] = 2; // identify budget already used
assert.strictEqual(post('identify', { lines: ['another line'] }, id(2)).status, 402);
const ev = { eventId: id(9), type: 'identified', timestamp: 1, metadata: '{"provider":"wyzie","transcript":"secret"}' };
post('telemetry', { appVersion: '=1+1', events: [ev] }, id(3));
post('telemetry', { appVersion: '1.0', events: [ev] }, id(3));
assert.strictEqual(books.Telemetry.d.length, 2);
assert.strictEqual(books.Telemetry.d[1][3], "'=1+1");
assert.ok(!books.Telemetry.d[1][5].includes('secret'));
let last;
for (let i = 0; i < 40; i++) last = post('readSheet', {}, id(4));
assert.strictEqual(last.status, 429);
// A date cell (midnight, spreadsheet zone) must still count as today, or limits never apply.
const todayUtc = new Date().toISOString().slice(0, 10);
books.Providers.d[3] = ['tmdb', true, 30, 5, 5, run(`new Date('${todayUtc}T00:00:00+03:00')`), 'ok', ''];
assert.strictEqual(post('tmdb', { path: 'movie/603' }, id(5)).status, 402);

// Admin panel: unreachable without the spreadsheet UI.
for (const call of [() => ctx.adminLoad(), () => ctx.adminSave('Clips', {}, ''), () => ctx.adminDelete('Clips', 'x'), () => ctx.adminSaveConfig({}), () => ctx.adminAggregate()]) {
  assert.throws(call, /no UI/);
}
inSheet = true;
const link = { service_id: 'shop', name: 'Shop', url_template: 'https://example.com/s?q={title}', countries: 'ke, ug', enabled: 'true' };
cache.set('config', 'stale');
assert.strictEqual(ctx.adminSave('AffiliateServices', link, '').tables.AffiliateServices.rows[0].countries, 'KE,UG');
assert.ok(!cache.has('config'));
assert.throws(() => ctx.adminSave('AffiliateServices', link, ''), /already exists/);
for (const url of ['http://example.com', 'https://{title}.example.com', 'https://u:p@example.com', 'javascript:alert(1)']) {
  assert.throws(() => ctx.adminSave('AffiliateServices', { ...link, service_id: 'x', url_template: url }, ''), /https/, url);
}
assert.throws(() => ctx.adminSave('Announcements', { announcement_id: 'a', title: 'T', start_date: '2026-02-30' }, ''), /yyyy/);
assert.throws(() => ctx.adminSave('Providers', { provider_id: 'new', priority: '1', daily_limit: '1' }, ''), /cannot be added/);
const before = books.Providers.d[1][4];
ctx.adminSave('Providers', { provider_id: 'wyzie', enabled: 'false', priority: '5', daily_limit: '700' }, 'wyzie');
assert.strictEqual(books.Providers.d[1][4], before, 'usage counter preserved');
ctx.adminSave('Announcements', { announcement_id: 'n1', title: '=HYPERLINK("x")', enabled: 'true' }, '');
assert.ok(books.Announcements.d[1][1].startsWith("'="));
ctx.adminDelete('AffiliateServices', 'shop');
assert.strictEqual(books.AffiliateServices.d.length, 1);
ctx.adminSaveConfig({ update_threshold_days: '120' });
assert.strictEqual(JSON.parse(ctx.doGet({ parameter: { v: '1', action: 'config' } }).s).data.config.update_threshold_days, '120');
assert.throws(() => ctx.adminSaveConfig({ update_threshold_days: '5' }), /30 to 3650/);
console.log('Apps Script tests passed');
