// Runs Code.gs under Node with stand-ins for the Google services.
const vm = require('vm'), fs = require('fs'), assert = require('assert'), path = require('path');
const books = {}, cache = new Map(), props = { WYZIE_KEY: 'k', TMDB_TOKEN: 't' };
let upstream = { code: 200, body: '{"match":null}' }, lastUrl = '';
function sheet() {
  const d = [];
  return {
    d, appendRow: r => d.push(r), getLastRow: () => d.length,
    getDataRange: () => ({ getValues: () => d.map(r => r.slice()) }),
    getRange: (row, col, n = 1, m = 1) => ({
      setValue: v => { d[row - 1][col - 1] = v; },
      setValues: vs => vs.forEach((r, i) => { d[row - 1 + i] = d[row - 1 + i] || []; r.forEach((v, j) => { d[row - 1 + i][col - 1 + j] = v; }); }),
      getValues: () => d.slice(row - 1, row - 1 + n).map(r => r.slice(col - 1, col - 1 + m)),
    }),
    deleteRows: (a, n) => d.splice(a - 1, n),
  };
}
const ctx = {
  console,
  SpreadsheetApp: { getActiveSpreadsheet: () => ({ getSheetByName: n => books[n], insertSheet: n => (books[n] = sheet()) }) },
  CacheService: { getScriptCache: () => ({ get: k => cache.get(k) || null, put: (k, v) => cache.set(k, v), putAll: o => Object.entries(o).forEach(([k, v]) => cache.set(k, v)) }) },
  LockService: { getScriptLock: () => ({ tryLock: () => true, releaseLock() {} }) },
  PropertiesService: { getScriptProperties: () => ({ getProperty: k => props[k] }) },
  Utilities: { formatDate: d => d.toISOString().slice(0, 10) },
  UrlFetchApp: { fetch: url => { lastUrl = url; return { getResponseCode: () => upstream.code, getContentText: () => upstream.body }; } },
  ContentService: { MimeType: { JSON: 'json' }, createTextOutput: s => ({ s, setMimeType() { return this; } }) },
};
vm.createContext(ctx);
vm.runInContext(fs.readFileSync(path.join(__dirname, 'Code.gs'), 'utf8'), ctx);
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
console.log('Apps Script tests passed');
