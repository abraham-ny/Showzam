/**
 * Showzam backend. Publicly callable by design, so it does very little:
 * returns public configuration, accepts small telemetry batches, and proxies
 * three allow-listed upstream calls with keys held in Script Properties.
 */
var VERSION = 1;
var MAX_BODY = 8000;
var EVENT_TYPES = ['app_open', 'identified', 'identify_failed'];
var UPSTREAM = {
  identify: { provider: 'wyzie', perClient: 6, perDay: 900 },
  quote: { provider: 'wyzie-quote', perClient: 12, perDay: 100 },
  tmdb: { provider: 'tmdb', perClient: 60, perDay: 8000 }
};
var SHEETS = {
  Config: ['key', 'value', 'updated_at', 'description'],
  Providers: ['provider_id', 'enabled', 'priority', 'daily_limit', 'usage_count', 'reset_at', 'status', 'updated_at'],
  AffiliateServices: ['service_id', 'name', 'logo_url', 'url_template', 'countries', 'content_types', 'priority',
    'button_style', 'enabled', 'affiliate', 'disclosure', 'start_date', 'end_date'],
  Announcements: ['announcement_id', 'title', 'message', 'type', 'enabled', 'start_date', 'end_date', 'priority'],
  Campaigns: ['campaign_id', 'title', 'message', 'category', 'enabled', 'start_date', 'end_date'],
  Clips: ['imdb_id', 'url', 'enabled', 'licence_note'],
  Telemetry: ['event_id', 'installation_id', 'event_type', 'app_version', 'timestamp', 'metadata'],
  AggregateStats: ['date', 'total_sessions', 'successful_identifications', 'failed_identifications', 'provider_usage', 'app_versions']
};

/** Run once from the editor. Safe to run again. */
function setup() {
  var book = SpreadsheetApp.getActiveSpreadsheet();
  Object.keys(SHEETS).forEach(function (name) {
    var sheet = book.getSheetByName(name) || book.insertSheet(name);
    if (sheet.getLastRow() === 0) sheet.appendRow(SHEETS[name]);
  });
  var providers = book.getSheetByName('Providers');
  if (providers.getLastRow() === 1) {
    Object.keys(UPSTREAM).forEach(function (a, i) {
      providers.appendRow([UPSTREAM[a].provider, true, (i + 1) * 10, UPSTREAM[a].perDay, 0, today(), 'ok', new Date()]);
    });
    // Queried directly by the app; this row only lets you disable or reorder it.
    providers.appendRow(['yarn', true, 25, 0, 0, today(), 'ok', new Date()]);
  }
}

function doGet(e) {
  try {
    var p = (e && e.parameter) || {};
    if (p.v !== String(VERSION) || p.action !== 'config') return reply({ ok: false, status: 400, error: 'bad_request' });
    var cache = CacheService.getScriptCache();
    var hit = cache.get('config');
    if (hit) return ContentService.createTextOutput(hit).setMimeType(ContentService.MimeType.JSON);
    var body = JSON.stringify({ ok: true, status: 200, data: publicConfig() });
    if (body.length < 90000) cache.put('config', body, 300);
    return ContentService.createTextOutput(body).setMimeType(ContentService.MimeType.JSON);
  } catch (err) {
    console.error(err);
    return reply({ ok: false, status: 500, error: 'server_error' });
  }
}

function doPost(e) {
  try {
    var raw = e && e.postData && e.postData.contents;
    if (!raw || raw.length > MAX_BODY) return reply({ ok: false, status: 413, error: 'too_large' });
    var req;
    try { req = JSON.parse(raw); } catch (x) { return reply({ ok: false, status: 400, error: 'bad_json' }); }
    if (!req || req.v !== VERSION || !isId(req.installationId) || typeof req.payload !== 'object' || !req.payload) {
      return reply({ ok: false, status: 400, error: 'bad_request' });
    }
    // Installation IDs can be forged, so a global limit backs up the per-client one.
    if (!allow('global', 120, 60) || !allow('c:' + req.installationId, 30, 60)) {
      return reply({ ok: false, status: 429, error: 'rate_limited' });
    }
    if (req.action === 'telemetry') return reply(telemetry(req));
    if (Object.prototype.hasOwnProperty.call(UPSTREAM, req.action)) return reply(proxy(req));
    return reply({ ok: false, status: 400, error: 'unknown_action' });
  } catch (err) {
    console.error(err);
    return reply({ ok: false, status: 500, error: 'server_error' });
  }
}

function proxy(req) {
  var rule = UPSTREAM[req.action];
  var p = req.payload;
  var props = PropertiesService.getScriptProperties();
  var url, options = { muteHttpExceptions: true, followRedirects: false };

  if (req.action === 'identify') {
    var lines = p.lines;
    if (!Array.isArray(lines) || lines.length < 1 || lines.length > 8 || !lines.every(isLine)) return fail(400);
    var key = props.getProperty('WYZIE_KEY');
    if (!key) return fail(401);
    url = 'https://sub.wyzie.io/identify?key=' + encodeURIComponent(key);
    options.method = 'post';
    options.contentType = 'application/json';
    options.payload = JSON.stringify({ lines: lines });
  } else if (req.action === 'quote') {
    if (!isLine(p.q)) return fail(400);
    var qkey = props.getProperty('WYZIE_KEY');
    if (!qkey) return fail(401);
    url = 'https://sub.wyzie.io/quote?limit=5&q=' + encodeURIComponent(p.q) + '&key=' + encodeURIComponent(qkey);
  } else {
    var path = String(p.path || '');
    if (!/^((movie|tv)\/\d{1,9}(\/watch\/providers)?|tv\/\d{1,9}\/season\/\d{1,3}\/episode\/\d{1,4}|find\/tt\d{5,12}|search\/(movie|tv))$/.test(path)) return fail(400);
    var token = props.getProperty('TMDB_TOKEN');
    if (!token) return fail(401);
    var query = [];
    var q = p.query || {};
    if (q.append_to_response === 'credits,recommendations,videos') query.push('append_to_response=' + encodeURIComponent(q.append_to_response));
    if (q.external_source === 'imdb_id') query.push('external_source=imdb_id');
    if (typeof q.query === 'string' && q.query.length <= 100) query.push('query=' + encodeURIComponent(q.query));
    ['year', 'first_air_date_year'].forEach(function (k) {
      if (/^\d{4}$/.test(q[k])) query.push(k + '=' + q[k]);
    });
    url = 'https://api.themoviedb.org/3/' + path + (query.length ? '?' + query.join('&') : '');
    options.headers = { Authorization: 'Bearer ' + token };
  }

  if (!allow(req.action + ':' + req.installationId, rule.perClient, 600)) return fail(429);
  if (!spend(rule.provider, rule.perDay, req.action === 'identify' ? p.lines.length * 2 : 1)) return fail(402);
  var res = UrlFetchApp.fetch(url, options);
  var status = res.getResponseCode();
  // Upstream error bodies are not forwarded. A 404 from identify carries candidates.
  var pass = status === 200 || (status === 404 && req.action === 'identify');
  return { ok: status === 200, status: status, data: pass ? res.getContentText() : '' };
}

function telemetry(req) {
  var events = req.payload.events;
  var version = String(req.payload.appVersion || '').slice(0, 20);
  if (!Array.isArray(events) || events.length < 1 || events.length > 20) return fail(400);
  var cache = CacheService.getScriptCache();
  var lock = LockService.getScriptLock();
  if (!lock.tryLock(5000)) return fail(503);
  try {
    var rows = [], ids = {};
    events.forEach(function (ev) {
      if (!ev || !isId(ev.eventId) || EVENT_TYPES.indexOf(ev.type) < 0 || cache.get('ev:' + ev.eventId)) return;
      ids['ev:' + ev.eventId] = '1';
      rows.push([ev.eventId, req.installationId, ev.type, clean(version),
        new Date(Number(ev.timestamp) || Date.now()), clean(metadata(ev.metadata))]);
    });
    if (rows.length) {
      var sheet = SpreadsheetApp.getActiveSpreadsheet().getSheetByName('Telemetry');
      if (sheet.getLastRow() < 50000) {
        sheet.getRange(sheet.getLastRow() + 1, 1, rows.length, rows[0].length).setValues(rows);
      }
      cache.putAll(ids, 21600);
    }
    return { ok: true, status: 200, data: '' };
  } finally {
    lock.releaseLock();
  }
}

/** Keeps only two known, short fields so transcripts can never be stored. */
function metadata(raw) {
  try {
    var m = JSON.parse(raw), out = {};
    ['provider', 'reason'].forEach(function (k) {
      if (typeof m[k] === 'string' && /^[\w+\-]{1,40}$/.test(m[k])) out[k] = m[k];
    });
    return JSON.stringify(out);
  } catch (x) {
    return '{}';
  }
}

function publicConfig() {
  var config = {};
  rows('Config').forEach(function (r) {
    if (/^(flag_[a-z_]+|minimum_supported_version_code|update_threshold_days)$/.test(r.key)) config[r.key] = String(r.value);
  });
  var enabled = function (r) { return String(r.enabled).toLowerCase() === 'true'; };
  return {
    config: config,
    providers: rows('Providers').map(function (r) {
      return { provider_id: r.provider_id, enabled: r.enabled, priority: r.priority };
    }),
    affiliates: rows('AffiliateServices').filter(enabled),
    announcements: rows('Announcements').filter(enabled),
    campaigns: rows('Campaigns').filter(enabled),
    clips: rows('Clips').filter(enabled).map(function (r) { return { imdb_id: r.imdb_id, url: r.url }; })
  };
}

function rows(name) {
  var sheet = SpreadsheetApp.getActiveSpreadsheet().getSheetByName(name);
  if (!sheet || sheet.getLastRow() < 2) return [];
  var values = sheet.getDataRange().getValues();
  var head = values.shift();
  return values.slice(0, 100).map(function (row) {
    var o = {};
    head.forEach(function (h, i) {
      o[h] = row[i] instanceof Date ? cellDate(row[i]) : String(row[i]);
    });
    return o;
  });
}

/** Fixed-window limiter. Cache-based, so approximate. */
function allow(name, max, seconds) {
  var cache = CacheService.getScriptCache();
  var key = 'rl:' + name + ':' + Math.floor(Date.now() / (seconds * 1000));
  var used = Number(cache.get(key) || 0);
  if (used >= max) return false;
  cache.put(key, String(used + 1), seconds);
  return true;
}

/** Daily upstream budget, mirrored into the Providers sheet where the limit can be edited. */
function spend(provider, fallbackLimit, cost) {
  var lock = LockService.getScriptLock();
  if (!lock.tryLock(5000)) return false;
  try {
    var sheet = SpreadsheetApp.getActiveSpreadsheet().getSheetByName('Providers');
    var values = sheet.getDataRange().getValues();
    for (var i = 1; i < values.length; i++) {
      var r = values[i];
      if (r[0] !== provider) continue;
      if (String(r[1]).toLowerCase() === 'false') return false;
      var limit = Number(r[3]) || fallbackLimit;
      var day = r[5] instanceof Date ? cellDate(r[5]) : String(r[5]);
      var used = day === today() ? Number(r[4]) || 0 : 0;
      if (used + cost > limit) {
        sheet.getRange(i + 1, 7).setValue('quota_exhausted');
        return false;
      }
      sheet.getRange(i + 1, 5, 1, 4).setValues([[used + cost, today(), 'ok', new Date()]]);
      return true;
    }
    return false;
  } finally {
    lock.releaseLock();
  }
}

/** Optional daily trigger: rolls telemetry up into one row and trims raw rows. */
function aggregate() {
  var book = SpreadsheetApp.getActiveSpreadsheet();
  var sheet = book.getSheetByName('Telemetry');
  if (sheet.getLastRow() < 2) return;
  var values = sheet.getRange(2, 1, sheet.getLastRow() - 1, 6).getValues();
  var total = 0, good = 0, bad = 0, providers = {}, versions = {};
  values.forEach(function (r) {
    if (r[2] === 'identified') { good++; var p = JSON.parse(r[5] || '{}').provider; if (p) providers[p] = (providers[p] || 0) + 1; }
    if (r[2] === 'identify_failed') bad++;
    if (r[2] === 'app_open') total++;
    versions[r[3]] = (versions[r[3]] || 0) + 1;
  });
  book.getSheetByName('AggregateStats').appendRow([today(), total, good, bad, JSON.stringify(providers), JSON.stringify(versions)]);
  sheet.deleteRows(2, values.length);
}

function isId(s) { return typeof s === 'string' && /^[0-9a-fA-F-]{36}$/.test(s); }
function isLine(s) { return typeof s === 'string' && s.length >= 3 && s.length <= 200; }
/** Prevents spreadsheet formula injection. */
function clean(s) { return /^[=+\-@]/.test(s) ? "'" + s : s; }
/** Sheets stores a typed date at midnight in the spreadsheet's zone, so read it back in that zone. */
function cellDate(d) {
  return Utilities.formatDate(d, SpreadsheetApp.getActiveSpreadsheet().getSpreadsheetTimeZone(), 'yyyy-MM-dd');
}
function today() { return Utilities.formatDate(new Date(), 'UTC', 'yyyy-MM-dd'); }
function fail(status) { return { ok: false, status: status, data: '' }; }
function reply(o) { return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON); }
