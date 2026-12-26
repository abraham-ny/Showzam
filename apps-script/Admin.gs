/**
 * Spreadsheet admin panel: Showzam menu → Admin panel.
 * It runs only inside the spreadsheet, for people who can already edit it. The web app
 * serves no HTML, and every entry point also requires the spreadsheet UI.
 */
function onOpen() {
  SpreadsheetApp.getUi().createMenu('Showzam')
    .addItem('Admin panel', 'showAdmin')
    .addItem('Run setup', 'setup')
    .addToUi();
}

function showAdmin() {
  var html = HtmlService.createHtmlOutputFromFile('AdminPanel').setWidth(940).setHeight(640);
  SpreadsheetApp.getUi().showModelessDialog(html, 'Showzam admin');
}

/** Field types drive both the form and the validation. The first field is the row's key. */
var ADMIN_TABLES = {
  Providers: { fixed: true, fields: [
    ['provider_id', 'key'], ['enabled', 'bool'], ['priority', 'int:0:1000'], ['daily_limit', 'int:0:100000']] },
  AffiliateServices: { fields: [
    ['service_id', 'id'], ['name', 'text:40!'], ['url_template', 'template!'], ['logo_url', 'https'],
    ['countries', 'countries'], ['content_types', 'list:MOVIE,TV'], ['priority', 'int:0:1000'],
    ['button_style', 'choice:filled,outline'], ['enabled', 'bool'], ['affiliate', 'bool'], ['disclosure', 'text:200'],
    ['start_date', 'date'], ['end_date', 'date']] },
  Announcements: { fields: [
    ['announcement_id', 'id'], ['title', 'text:80!'], ['message', 'text:300'], ['type', 'choice:info,warning'],
    ['enabled', 'bool'], ['start_date', 'date'], ['end_date', 'date'], ['priority', 'int:0:1000']] },
  Campaigns: { fields: [
    ['campaign_id', 'id'], ['title', 'text:80!'], ['message', 'text:300'], ['category', 'choice:product,recommendation'],
    ['enabled', 'bool'], ['start_date', 'date'], ['end_date', 'date']] },
  Clips: { fields: [
    ['imdb_id', 'imdb'], ['url', 'https!'], ['enabled', 'bool'], ['licence_note', 'text:200!']] }
};

/** Settings the app reads. Blank removes the setting, so the app's default applies. */
var ADMIN_CONFIG = [
  ['flag_clips', 'choice:,true,false', 'Show licensed clips'],
  ['minimum_supported_version_code', 'int:0:100000000', 'Warn older versions (1.0.0 is 10000)'],
  ['update_threshold_days', 'int:30:3650', 'Installation age before an update is required (default 90)']
];

function adminLoad() {
  requireUi_();
  var tables = {};
  Object.keys(ADMIN_TABLES).forEach(function (name) {
    tables[name] = { fields: ADMIN_TABLES[name].fields, fixed: !!ADMIN_TABLES[name].fixed, rows: rows(name) };
  });
  var values = {};
  rows('Config').forEach(function (r) { values[r.key] = r.value; });
  return {
    tables: tables,
    config: ADMIN_CONFIG.map(function (c) { return { key: c[0], type: c[1], label: c[2], value: values[c[0]] || '' }; }),
    stats: adminStats_()
  };
}

/** Adds a row, or replaces the one whose key is originalKey. */
function adminSave(table, record, originalKey) {
  requireUi_();
  var spec = tableSpec_(table);
  var clean_ = {};
  spec.fields.forEach(function (f) { clean_[f[0]] = validate_(f[0], f[1], record[f[0]]); });
  var keyName = spec.fields[0][0];
  withLock_(function () {
    var sheet = sheet_(table);
    var values = sheet.getDataRange().getValues();
    var head = values[0];
    var current = findRow_(values, head.indexOf(keyName), originalKey);
    var clash = findRow_(values, head.indexOf(keyName), clean_[keyName]);
    if (clash > 0 && clash !== current) throw new Error(keyName + ' "' + clean_[keyName] + '" already exists.');
    if (current < 0 && spec.fixed) throw new Error('Rows in this table cannot be added.');
    var row = head.map(function (h, i) {
      // Columns the panel does not edit (such as usage counters) are preserved.
      if (!(h in clean_)) return current < 0 ? '' : values[current][i];
      return clean(clean_[h]);
    });
    sheet.getRange(current < 0 ? values.length + 1 : current + 1, 1, 1, row.length).setValues([row]);
  });
  changed_();
  return adminLoad();
}

function adminDelete(table, key) {
  requireUi_();
  if (tableSpec_(table).fixed) throw new Error('Rows in this table cannot be deleted.');
  withLock_(function () {
    var sheet = sheet_(table);
    var values = sheet.getDataRange().getValues();
    var index = findRow_(values, values[0].indexOf(ADMIN_TABLES[table].fields[0][0]), key);
    if (index > 0) sheet.deleteRows(index + 1, 1);
  });
  changed_();
  return adminLoad();
}

function adminSaveConfig(input) {
  requireUi_();
  var next = {};
  ADMIN_CONFIG.forEach(function (c) { next[c[0]] = validate_(c[0], c[1], input[c[0]]); });
  withLock_(function () {
    var sheet = sheet_('Config');
    var values = sheet.getDataRange().getValues();
    Object.keys(next).forEach(function (key) {
      var index = findRow_(values, 0, key);
      if (index < 0) {
        if (next[key] === '') return;
        index = values.length;
        values.push([key]);
        sheet.getRange(index + 1, 1).setValue(key);
      }
      sheet.getRange(index + 1, 2, 1, 2).setValues([[next[key], new Date()]]);
    });
  });
  changed_();
  return adminLoad();
}

function adminAggregate() {
  requireUi_();
  aggregate();
  return adminLoad();
}

function adminStats_() {
  var zone = SpreadsheetApp.getActiveSpreadsheet().getSpreadsheetTimeZone();
  var usage = rows('Providers').map(function (r) {
    var used = r.reset_at === today() ? Number(r.usage_count) || 0 : 0;
    return { provider: r.provider_id, used: used, limit: Number(r.daily_limit) || 0, status: r.status };
  });
  var pending = {};
  var sheet = sheet_('Telemetry');
  if (sheet.getLastRow() > 1) {
    sheet.getRange(2, 3, sheet.getLastRow() - 1, 1).getValues().forEach(function (r) {
      pending[r[0]] = (pending[r[0]] || 0) + 1;
    });
  }
  var days = sheet_('AggregateStats').getDataRange().getValues().slice(1).slice(-14).map(function (r) {
    return [r[0] instanceof Date ? Utilities.formatDate(r[0], zone, 'yyyy-MM-dd') : String(r[0]), r[1], r[2], r[3]];
  });
  return { usage: usage, pending: pending, days: days };
}

/** Same rules the app applies, so a row that saves here is not silently dropped there. */
function validate_(name, type, raw) {
  var v = String(raw === undefined || raw === null ? '' : raw).trim();
  var required = /!$/.test(type);
  var parts = type.replace(/!$/, '').split(':');
  var kind = parts[0];
  function bad(why) { throw new Error(name + ': ' + why); }

  if (kind === 'bool') return String(v.toLowerCase() === 'true');
  if (kind === 'key' || kind === 'id') return /^[\w.\-]{1,64}$/.test(v) ? v : bad('use letters, digits, dot, dash or underscore.');
  if (kind === 'imdb') return /^tt\d{5,12}$/.test(v) ? v : bad('expected an IMDb id such as tt0133093.');
  if (kind === 'choice') {
    var options = parts[1].split(',');
    if (v === '' && options.indexOf('') < 0) return options[0];
    return options.indexOf(v) >= 0 ? v : bad('choose ' + options.join(' or ') + '.');
  }
  if (v === '') return required ? bad('is required.') : '';
  if (kind === 'text') return v.length <= Number(parts[1]) ? v : bad('at most ' + parts[1] + ' characters.');
  if (kind === 'int') {
    var n = Number(v);
    return /^\d+$/.test(v) && n >= Number(parts[1]) && n <= Number(parts[2]) ? v : bad('a whole number from ' + parts[1] + ' to ' + parts[2] + '.');
  }
  if (kind === 'date') {
    var real = /^\d{4}-\d{2}-\d{2}$/.test(v) && !isNaN(Date.parse(v)) && new Date(v).toISOString().slice(0, 10) === v;
    return real ? v : bad('use yyyy-MM-dd.');
  }
  if (kind === 'countries' || kind === 'list') {
    var allowed = kind === 'list' ? parts[1].split(',') : null;
    var items = v.toUpperCase().split(',').map(function (s) { return s.trim(); }).filter(String);
    items.forEach(function (s) {
      if (allowed ? allowed.indexOf(s) < 0 : !/^[A-Z]{2}$/.test(s)) bad('"' + s + '" is not valid.');
    });
    return items.join(',');
  }
  if (kind === 'https' || kind === 'template') {
    var probe = kind === 'template' ? v.replace(/\{(title|imdb|year)\}/g, 'x') : v;
    // HTTPS, a plain host with no credentials, and no spaces or leftover braces.
    var ok = v.length <= 2000 && /^https:\/\/[A-Za-z0-9.\-]+(:\d+)?([\/?#][^\s{}<>"]*)?$/.test(probe);
    if (ok && kind === 'template') ok = v.slice(8).split(/[\/?#]/)[0].indexOf('{') < 0;
    return ok ? v : bad('must be a safe https:// address.');
  }
  bad('unknown field type.');
}

function requireUi_() { SpreadsheetApp.getUi(); } // Throws outside the spreadsheet.
function changed_() { CacheService.getScriptCache().remove('config'); }
function tableSpec_(name) {
  if (!Object.prototype.hasOwnProperty.call(ADMIN_TABLES, name)) throw new Error('Unknown table.');
  return ADMIN_TABLES[name];
}
function sheet_(name) {
  var sheet = SpreadsheetApp.getActiveSpreadsheet().getSheetByName(name);
  if (!sheet) throw new Error('The ' + name + ' tab is missing. Choose Showzam → Run setup.');
  return sheet;
}
function findRow_(values, column, key) {
  if (key === undefined || key === null || key === '') return -1;
  for (var i = 1; i < values.length; i++) if (String(values[i][column]) === String(key)) return i;
  return -1;
}
function withLock_(work) {
  var lock = LockService.getScriptLock();
  if (!lock.tryLock(5000)) throw new Error('The sheet is busy. Try again.');
  try { work(); } finally { lock.releaseLock(); }
}
