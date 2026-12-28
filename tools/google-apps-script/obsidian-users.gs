/**
 * Obsidian (module 'usuarios'): the user base, the notices, the per-phone summary, the grouped errors, the
 * messages to testers and the remote compatibility list, all in the reports' spreadsheet. A second file of the same
 * Apps Script project, beside 'obsidian-report-ingest.gs' (the receiver, whose 'doPost' calls three things here):
 *   1. right after 'const request = JSON.parse(raw);'     -> if (request.action) return handleAction_(request);
 *   2. after 'sheet.appendRow(row); SpreadsheetApp.flush();' -> try { registrarReporte_(summary, id, receivedUtc); } catch (e) { ... }
 *   3. in 'payload_'                                        -> install_id: text_(summary.install_id, 60)
 * Tabs (created on first use, 'prepararHoja()' makes them all and installs the trigger of "Acciones"):
 *   Usuarios       one row per installation id: when, device, version, reports, nicknames, tags, contact (by hand).
 *   Avisos         the notices the launcher shows (pop-up and bell), for everyone or for some models, GPUs, versions, ids or tags.
 *   Resumen        one row per model + GPU + version: attempts and how they ended, the share with problems.
 *   Errores        one row per kind of error, however many reports carry it: how many times, which players and phones.
 *   Acciones       "tell the players who had this error / this phone": one row, Enviar = SI, and a notice is made for them.
 *   Compatibilidad rules the launcher and the game apply to a phone (graphics API first, no flat draws, pack threads, no prewarm).
 *   Panel          counts of everything above.
 * Resumen, Errores and Usuarios are kept up to date by each report, so they outlive the 48-hour cleanup of "Reportes".
 * The id is a random UUID: nothing here reads a device identifier, an e-mail or a token.
 */
const USERS_SHEET = 'Usuarios';
const NOTICES_SHEET = 'Avisos';
const SUMMARY_SHEET = 'Resumen';
const ERRORS_SHEET = 'Errores';
const ACTIONS_SHEET = 'Acciones';
const COMPAT_SHEET = 'Compatibilidad';
const PANEL_SHEET = 'Panel';
const USERS_HEADERS = [
  'ID de instalación', 'Primera vez UTC', 'Última vez UTC', 'Versión', 'Fabricante', 'Modelo', 'GPU', 'Android',
  'Reportes', 'Último cierre', 'Etiquetas', 'Contacto (opcional, a mano)', 'Notas',
  'Apodo en uso', 'Cuenta vinculada (nombre de Minecraft)', 'Nombres sin cuenta'
];
const NOTICES_HEADERS = [
  'ID del aviso', 'Activo (SI/NO)', 'Desde UTC', 'Hasta UTC', 'Título', 'Texto', 'Imagen (https)',
  'Botón 1 texto', 'Botón 1 enlace', 'Botón 2 texto', 'Botón 2 enlace', 'Botón 3 texto', 'Botón 3 enlace',
  'Modelos (separados por comas)', 'GPU contiene', 'Versiones (separadas por comas)', 'IDs (separados por comas)',
  'Etiquetas (separadas por comas)', 'Prioridad (mayor primero)', 'Se puede ocultar (SI/NO)'
];
const SUMMARY_HEADERS = [
  'Clave', 'Fabricante', 'Modelo', 'GPU', 'Versión', 'Intentos', 'Terminaron bien', 'No responde', 'Poca memoria',
  'Fallo nativo', 'Señal', 'Sistema', 'Sin causa', 'Otros', 'Con error en el registro', '% con problema', 'Última vez UTC'
];
const ERRORS_HEADERS = [
  'Clave', 'Firma del error', 'Veces', 'Jugadores distintos', 'Modelos', 'GPU', 'Versiones', 'Primera vez UTC',
  'Última vez UTC', 'Ejemplo (ID de reporte)', 'Estado (nuevo / en estudio / arreglado)', 'Notas', 'IDs de jugadores'
];
const ACTIONS_HEADERS = [
  'Firma del error contiene', 'Modelo contiene', 'GPU contiene', 'Título', 'Texto', 'Botón 1 texto', 'Botón 1 enlace',
  'Botón 2 texto', 'Botón 2 enlace', 'Imagen (https)', 'Hasta UTC (vacío = 14 días)', 'Enviar (SI)', 'Estado'
];
const COMPAT_HEADERS = [
  'Regla', 'Activa (SI/NO)', 'Fabricante contiene', 'Modelo contiene', 'GPU contiene', 'Android desde', 'Android hasta',
  'Versiones de Obsidian (vacío = todas)', 'API primero (vacío / gl / vulkan)', 'Sin dibujo plano (SI)',
  'Hilos para compilar el shader (número)', 'Sin precarga (SI)', 'Nota'
];
const USER_ID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const MAX_NOTICES_PER_ANSWER = 5;
const MAX_IDS_PER_ERROR = 1000;
const OK_EXITS = ['normal_exit', 'user_requested'];
const SUMMARY_EXIT_COLUMN = {
  not_responding: 8, low_memory: 9, native_crash: 10, signal: 11, system_other: 12, exit_unmatched: 13
};

// ---------------------------------------------------------------- the launcher's requests

function handleAction_(request) {
  let lock;
  try {
    const action = String(request.action || '');
    if (action === 'compat') return json_({ ok: true, rules: compatRules_() });
    const id = String(request.install_id || '').toLowerCase();
    if (!USER_ID_PATTERN.test(id)) return json_({ ok: false, error: 'Identificador inválido.' });
    lock = LockService.getScriptLock();
    lock.waitLock(20000);
    if (action === 'avisos') return json_({ ok: true, notices: noticesFor_(id, request) });
    if (action === 'borrar') return json_(deleteUser_(id));
    return json_({ ok: false, error: 'Acción desconocida.' });
  } catch (err) {
    console.error('Action failed: ' + String(err).slice(0, 500));
    return json_({ ok: false, error: 'No se pudo completar la acción.' });
  } finally {
    if (lock && lock.hasLock()) lock.releaseLock();
  }
}

/** Called by 'doPost' with the lock held, once a new report is stored: keeps Usuarios, Resumen and Errores up to date. */
function registrarReporte_(summary, reportId, receivedUtc) {
  const stamp = new Date(receivedUtc || Date.now());
  const data = Object.assign({}, summary, { report_id: reportId });
  upsertUser_(data, stamp);
  upsertSummary_(data, stamp);
  upsertError_(data, stamp);
}

// ---------------------------------------------------------------- sheets

function sheet_(name, headers) {
  const book = SpreadsheetApp.openById(SPREADSHEET_ID);
  let sheet = book.getSheetByName(name);
  if (!sheet) {
    sheet = book.insertSheet(name);
    sheet.getRange(1, 1, 1, headers.length).setValues([headers]).setFontWeight('bold');
    sheet.setFrozenRows(1);
  }
  return sheet;
}

function findRow_(sheet, key, column) {
  const last = sheet.getLastRow();
  if (last < 2) return 0;
  const match = sheet.getRange(2, column || 1, last - 1, 1).createTextFinder(key).matchEntireCell(true).findNext();
  return match ? match.getRow() : 0;
}

function splitList_(value) {
  return String(value || '').split(',').map(function (s) { return s.trim().toLowerCase(); }).filter(Boolean);
}

function addToSet_(list, value, max) {
  const items = String(list || '').split(',').map(function (s) { return s.trim(); }).filter(Boolean);
  const v = String(value || '').trim();
  if (v && items.indexOf(v) < 0 && items.length < max) items.push(v);
  return items.join(', ');
}

// ---------------------------------------------------------------- Usuarios

/** One row per installation, kept up to date by each report (and by each ask for notices). */
function upsertUser_(summary, now) {
  const id = String((summary && summary.install_id) || '').toLowerCase();
  if (!USER_ID_PATTERN.test(id)) return;
  const sheet = sheet_(USERS_SHEET, USERS_HEADERS);
  const row = findRow_(sheet, id, 1);
  const stamp = now || new Date();
  const fields = [
    text_(summary.app_version, 80), text_(summary.manufacturer, 120), text_(summary.model, 120),
    text_(summary.gpu, 300), text_(summary.android, 40)
  ].map(safeCell_);
  // The nicknames linked to the id: the one in use, the linked account's Minecraft name, the offline names.
  const names = [
    text_(summary.nickname, 40), text_(summary.account_name, 40), text_(summary.offline_names, 300)
  ].map(safeCell_);
  if (row) {
    const reports = Number(sheet.getRange(row, 9).getValue()) || 0;
    sheet.getRange(row, 3).setValue(stamp);
    sheet.getRange(row, 4, 1, 5).setValues([fields]);
    sheet.getRange(row, 9).setValue(summary.report_id ? reports + 1 : reports);
    if (summary.last_exit_reason) sheet.getRange(row, 10).setValue(safeCell_(text_(summary.last_exit_reason, 100)));
    if (names[0] || names[1] || names[2]) sheet.getRange(row, 14, 1, 3).setValues([names]);
  } else {
    sheet.appendRow([
      id, stamp, stamp, ...fields, summary.report_id ? 1 : 0,
      safeCell_(text_(summary.last_exit_reason, 100)), '', '', '', ...names
    ]);
  }
}

/** "Borrar mis datos": the person's row in Usuarios, their id in the error lists and every report that carries it. */
function deleteUser_(id) {
  let users = 0, reports = 0;
  const usersSheet = sheet_(USERS_SHEET, USERS_HEADERS);
  const userRow = findRow_(usersSheet, id, 1);
  if (userRow) { usersSheet.deleteRow(userRow); users = 1; }
  const errors = sheet_(ERRORS_SHEET, ERRORS_HEADERS);
  const lastError = errors.getLastRow();
  if (lastError > 1) {
    const cells = errors.getRange(2, 13, lastError - 1, 1).getValues();
    for (let i = 0; i < cells.length; i++) {
      const ids = String(cells[i][0] || '');
      if (ids.toLowerCase().indexOf(id) < 0) continue;
      const kept = ids.split(',').map(function (s) { return s.trim(); }).filter(function (s) { return s && s.toLowerCase() !== id; });
      errors.getRange(i + 2, 13).setValue(kept.join(','));
      errors.getRange(i + 2, 4).setValue(kept.length);
    }
  }
  const reportsSheet = SpreadsheetApp.openById(SPREADSHEET_ID).getSheetByName(SHEET_NAME);
  if (reportsSheet && reportsSheet.getLastRow() > 1) {
    const last = reportsSheet.getLastRow();
    const payloads = reportsSheet.getRange(2, SUMMARY_COLUMN, last - 1, 1).getValues();
    for (let i = payloads.length - 1; i >= 0; i--) {
      const cell = String(payloads[i][0]);
      if (cell.toLowerCase().indexOf(id) < 0) continue;
      const file = /drive\.google\.com\/file\/d\/([A-Za-z0-9_-]+)/.exec(cell);
      if (file) { try { DriveApp.getFileById(file[1]).setTrashed(true); } catch (e) { /* already gone */ } }
      reportsSheet.deleteRow(i + 2);
      reports++;
    }
  }
  return { ok: true, deleted_users: users, deleted_reports: reports };
}

// ---------------------------------------------------------------- Resumen (por teléfono)

function exitColumn_(reason) {
  if (OK_EXITS.indexOf(reason) >= 0) return 7;
  return SUMMARY_EXIT_COLUMN[reason] || 14;
}

/** One row per model + GPU + version: how many attempts, and how each one ended. */
function upsertSummary_(summary, now) {
  const model = text_(summary.model, 120), gpu = text_(summary.gpu, 300), version = text_(summary.app_version, 80);
  if (!model) return;
  const key = [model, gpu, version].join(' | ');
  const sheet = sheet_(SUMMARY_SHEET, SUMMARY_HEADERS);
  let row = findRow_(sheet, key, 1);
  if (!row) {
    sheet.appendRow([key, safeCell_(text_(summary.manufacturer, 120)), safeCell_(model), safeCell_(gpu), safeCell_(version),
      0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, now]);
    row = sheet.getLastRow();
  }
  const values = sheet.getRange(row, 1, 1, SUMMARY_HEADERS.length).getValues()[0];
  values[5] = (Number(values[5]) || 0) + 1;
  const column = exitColumn_(String(summary.last_exit_reason || ''));
  values[column - 1] = (Number(values[column - 1]) || 0) + 1;
  if (String(summary.error || '').trim()) values[14] = (Number(values[14]) || 0) + 1;
  const bad = (Number(values[7]) || 0) + (Number(values[8]) || 0) + (Number(values[9]) || 0) + (Number(values[10]) || 0) + (Number(values[14]) || 0);
  values[15] = Math.round(1000 * Math.min(1, bad / values[5])) / 10;
  values[16] = now;
  sheet.getRange(row, 1, 1, SUMMARY_HEADERS.length).setValues([values]);
}

// ---------------------------------------------------------------- Errores (agrupados)

/** The kind of error a report carries: its error line without the parts that change (times, numbers, paths, ids). */
function errorSignature_(error, exitReason) {
  let s = String(error || '').trim();
  if (!s && ['native_crash', 'not_responding', 'low_memory', 'signal'].indexOf(String(exitReason || '')) >= 0) {
    s = 'cierre: ' + exitReason;
  }
  if (!s) return '';
  s = s.replace(/^\[[^\]]*\]\s*(\[[^\]]*\]:\s*)?/, '')
    .replace(/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/gi, '<id>')
    .replace(/0x[0-9a-f]+/gi, '0x#')
    .replace(/\/[^\s:"']+\//g, '…/')
    .replace(/\d+/g, '#')
    .replace(/\s+/g, ' ')
    .trim();
  return s.slice(0, 200);
}

function errorKey_(signature) {
  const digest = Utilities.computeDigest(Utilities.DigestAlgorithm.MD5, signature, Utilities.Charset.UTF_8);
  return digest.map(function (b) { return ('0' + (b & 0xff).toString(16)).slice(-2); }).join('').slice(0, 12);
}

/** One row per kind of error: how many reports, which players and phones. */
function upsertError_(summary, now) {
  const signature = errorSignature_(summary.error, summary.last_exit_reason);
  if (!signature) return;
  const key = errorKey_(signature);
  const sheet = sheet_(ERRORS_SHEET, ERRORS_HEADERS);
  let row = findRow_(sheet, key, 1);
  if (!row) {
    sheet.appendRow([key, safeCell_(signature), 0, 0, '', '', '', now, now, safeCell_(text_(summary.report_id, 80)), 'nuevo', '', '']);
    row = sheet.getLastRow();
  }
  const values = sheet.getRange(row, 1, 1, ERRORS_HEADERS.length).getValues()[0];
  values[2] = (Number(values[2]) || 0) + 1;
  values[4] = addToSet_(values[4], text_(summary.model, 120), 12);
  values[5] = addToSet_(values[5], text_(summary.gpu, 120), 8);
  values[6] = addToSet_(values[6], text_(summary.app_version, 80), 8);
  values[8] = now;
  const id = String(summary.install_id || '').toLowerCase();
  if (USER_ID_PATTERN.test(id)) {
    const ids = String(values[12] || '').split(',').filter(Boolean);
    if (ids.indexOf(id) < 0 && ids.length < MAX_IDS_PER_ERROR) ids.push(id);
    values[12] = ids.join(',');
    values[3] = ids.length;
  }
  sheet.getRange(row, 1, 1, ERRORS_HEADERS.length).setValues([values]);
}

// ---------------------------------------------------------------- Avisos (para quien le tocan)

/** True when a notice row (already read as an array) is for this installation. Pure: tested in 'test_users.js'. */
function noticeFits_(r, who, now) {
  if (String(r[1]).trim().toUpperCase() !== 'SI') return false;
  if (r[2] instanceof Date && r[2] > now) return false;
  if (r[3] instanceof Date && r[3] < now) return false;
  const models = splitList_(r[13]), gpus = splitList_(r[14]), versions = splitList_(r[15]);
  const ids = splitList_(r[16]), wanted = splitList_(r[17]);
  if (models.length && models.indexOf(who.model) < 0) return false;
  if (gpus.length && !gpus.some(function (g) { return who.gpu.indexOf(g) >= 0; })) return false;
  if (versions.length && versions.indexOf(who.version) < 0) return false;
  if (ids.length && ids.indexOf(who.id) < 0) return false;
  if (wanted.length && !wanted.some(function (t) { return who.tags.indexOf(t) >= 0; })) return false;
  return true;
}

function noticeToJson_(r) {
  const buttons = [];
  [[7, 8], [9, 10], [11, 12]].forEach(function (p) {
    const label = String(r[p[0]] || '').trim(), url = String(r[p[1]] || '').trim();
    if (label && /^https:\/\//i.test(url)) buttons.push({ text: label.slice(0, 40), url: url.slice(0, 500) });
  });
  const image = String(r[6] || '').trim();
  return {
    id: String(r[0]).slice(0, 60), title: String(r[4]).slice(0, 120), text: String(r[5]).slice(0, 600),
    image: /^https:\/\//i.test(image) ? image.slice(0, 500) : '', buttons: buttons,
    dismissible: String(r[19]).trim().toUpperCase() !== 'NO', priority: Number(r[18]) || 0
  };
}

/** The notices that fit this installation: active, in their dates, for everyone or for this id, model, GPU, version or tag. */
function noticesFor_(id, request) {
  upsertUser_({
    install_id: id, app_version: request.app_version, manufacturer: request.manufacturer,
    model: request.model, gpu: request.gpu, android: request.android,
    nickname: request.nickname, account_name: request.account_name, offline_names: request.offline_names
  }, new Date());
  const sheet = sheet_(NOTICES_SHEET, NOTICES_HEADERS);
  const last = sheet.getLastRow();
  if (last < 2) return [];
  const rows = sheet.getRange(2, 1, last - 1, NOTICES_HEADERS.length).getValues();
  const usersSheet = sheet_(USERS_SHEET, USERS_HEADERS);
  const userRow = findRow_(usersSheet, id, 1);
  const who = {
    id: id,
    model: String(request.model || '').toLowerCase(),
    gpu: String(request.gpu || '').toLowerCase(),
    version: String(request.app_version || '').replace(/^v/i, '').toLowerCase(),
    tags: userRow ? splitList_(usersSheet.getRange(userRow, 11).getValue()) : []
  };
  const now = new Date();
  const out = rows.filter(function (r) { return noticeFits_(r, who, now); }).map(noticeToJson_);
  out.sort(function (a, b) { return b.priority - a.priority; });
  return out.slice(0, MAX_NOTICES_PER_ANSWER);
}

// ---------------------------------------------------------------- Acciones (avisar a los afectados)

/** The ids of the players an "Acciones" row is for: those who had the error, or whose phone it names. */
function actionIds_(row) {
  const firma = String(row[0] || '').trim().toLowerCase();
  const model = String(row[1] || '').trim().toLowerCase();
  const gpu = String(row[2] || '').trim().toLowerCase();
  let ids = null;
  if (firma) {
    ids = [];
    const errors = sheet_(ERRORS_SHEET, ERRORS_HEADERS);
    const last = errors.getLastRow();
    if (last > 1) {
      errors.getRange(2, 1, last - 1, 13).getValues().forEach(function (e) {
        if (String(e[1]).toLowerCase().indexOf(firma) >= 0) ids = ids.concat(String(e[12] || '').split(',').filter(Boolean));
      });
    }
  }
  if (model || gpu) {
    const users = sheet_(USERS_SHEET, USERS_HEADERS);
    const last = users.getLastRow();
    const fromPhone = [];
    if (last > 1) {
      users.getRange(2, 1, last - 1, 7).getValues().forEach(function (u) {
        if (model && String(u[5]).toLowerCase().indexOf(model) < 0) return;
        if (gpu && String(u[6]).toLowerCase().indexOf(gpu) < 0) return;
        fromPhone.push(String(u[0]).toLowerCase());
      });
    }
    ids = ids === null ? fromPhone : ids.filter(function (id) { return fromPhone.indexOf(id) >= 0; });
  }
  const unique = [];
  (ids || []).forEach(function (id) { if (unique.indexOf(id) < 0) unique.push(id); });
  return unique.slice(0, MAX_IDS_PER_ERROR);
}

/**
 * Makes a notice for each "Acciones" row with Enviar = SI that has no Estado yet. Runs every 10 minutes
 * ('prepararHoja' installs the trigger) and can be run by hand.
 */
function procesarAcciones() {
  const actions = sheet_(ACTIONS_SHEET, ACTIONS_HEADERS);
  const last = actions.getLastRow();
  if (last < 2) return;
  const notices = sheet_(NOTICES_SHEET, NOTICES_HEADERS);
  const rows = actions.getRange(2, 1, last - 1, ACTIONS_HEADERS.length).getValues();
  rows.forEach(function (r, i) {
    if (String(r[11]).trim().toUpperCase() !== 'SI' || String(r[12]).trim()) return;
    if (!String(r[3]).trim() || !String(r[4]).trim()) { actions.getRange(i + 2, 13).setValue('Falta el título o el texto'); return; }
    if (!String(r[0]).trim() && !String(r[1]).trim() && !String(r[2]).trim()) {
      actions.getRange(i + 2, 13).setValue('Indica un error, un modelo o una GPU (para todos usa la pestaña Avisos)');
      return;
    }
    const ids = actionIds_(r);
    if (!ids.length) { actions.getRange(i + 2, 13).setValue('Sin jugadores que coincidan (todavía)'); return; }
    const now = new Date();
    const until = r[10] instanceof Date ? r[10] : new Date(now.getTime() + 14 * 24 * 3600 * 1000);
    const noticeId = 'acc-' + Utilities.formatDate(now, 'UTC', 'yyyyMMddHHmm') + '-' + (i + 2);
    notices.appendRow([noticeId, 'SI', now, until, safeCell_(String(r[3])), safeCell_(String(r[4])), String(r[9] || ''),
      safeCell_(String(r[5] || '')), String(r[6] || ''), safeCell_(String(r[7] || '')), String(r[8] || ''), '', '',
      '', '', '', ids.join(','), '', 50, 'SI']);
    actions.getRange(i + 2, 13).setValue('Enviado a ' + ids.length + ' jugadores (aviso ' + noticeId + ')');
  });
}

// ---------------------------------------------------------------- Compatibilidad (reglas remotas)

/** Every active rule, as the launcher receives it: it picks the ones for its device itself (the request carries nothing about the player). */
function compatRules_() {
  const sheet = sheet_(COMPAT_SHEET, COMPAT_HEADERS);
  const last = sheet.getLastRow();
  if (last < 2) return [];
  return sheet.getRange(2, 1, last - 1, COMPAT_HEADERS.length).getValues().filter(function (r) {
    return String(r[1]).trim().toUpperCase() === 'SI';
  }).map(function (r) {
    const api = String(r[8] || '').trim().toLowerCase();
    return {
      name: String(r[0]).slice(0, 80), manufacturer: String(r[2] || '').trim().toLowerCase(),
      model: String(r[3] || '').trim().toLowerCase(), gpu: String(r[4] || '').trim().toLowerCase(),
      android_min: Number(r[5]) || 0, android_max: Number(r[6]) || 0, versions: splitList_(r[7]),
      api_first: api === 'gl' || api === 'vulkan' ? api : '',
      no_flat: String(r[9]).trim().toUpperCase() === 'SI',
      pack_threads: Math.max(0, Math.min(8, Number(r[10]) || 0)),
      no_prewarm: String(r[11]).trim().toUpperCase() === 'SI'
    };
  });
}

// ---------------------------------------------------------------- the sheet itself

/** Run once by hand: makes every tab, seeds the compatibility rules and the Panel, and installs the 10-minute trigger. */
function prepararHoja() {
  sheet_(USERS_SHEET, USERS_HEADERS);
  sheet_(NOTICES_SHEET, NOTICES_HEADERS);
  sheet_(SUMMARY_SHEET, SUMMARY_HEADERS);
  sheet_(ERRORS_SHEET, ERRORS_HEADERS);
  sheet_(ACTIONS_SHEET, ACTIONS_HEADERS);
  const compat = sheet_(COMPAT_SHEET, COMPAT_HEADERS);
  if (compat.getLastRow() < 2) {
    compat.appendRow(['Xiaomi 2109119DG (Adreno 642L): OpenGL ES no enlaza el terreno', 'SI', '', '2109119DG', '', '', '', '', 'vulkan', 'SI', '', '',
      'El juego no abría en OpenGL ES («Terrain solid» sin mensaje del driver). Vulkan primero y sin dibujo plano; si falla, el juego prueba la otra API.']);
    compat.appendRow(['Mali-G57: el compilador de shaders del driver se cae con packs grandes', 'NO', '', '', 'Mali-G57', '', '', '', '', '', 1, '',
      'Un solo hilo al compilar el pack (SIGSEGV en cmpbe_v2_compile_multiple_shaders con Bliss). Activar si se repite.']);
    compat.appendRow(['Ejemplo: apagar la precarga en un modelo', 'NO', '', 'MODELO', '', '', '', '', '', '', '', 'SI', 'Plantilla: cambia el modelo y pon Activa = SI.']);
  }
  {
    // The Panel is derived from the other tabs: it is rebuilt each time.
    const panel = sheet_(PANEL_SHEET, ['Panel de Obsidian', '']);
    panel.clear();
    panel.getRange(1, 1).setValue('Panel de Obsidian').setFontWeight('bold');
    const rows = [
      ['Jugadores (IDs distintos)', '=COUNTA(Usuarios!A2:A)'],
      ['Nuevos en los últimos 7 días', '=COUNTIF(Usuarios!B2:B,">"&(NOW()-7))'],
      ['Activos en los últimos 7 días', '=COUNTIF(Usuarios!C2:C,">"&(NOW()-7))'],
      ['Con apodo guardado', '=COUNTA(Usuarios!N2:N)'],
      ['Intentos de juego registrados', '=SUM(Resumen!F2:F)'],
      ['Tipos de error distintos', '=COUNTA(Errores!A2:A)'],
      ['Avisos activos', '=COUNTIF(Avisos!B2:B,"SI")'],
      ['Reglas de compatibilidad activas', '=COUNTIF(Compatibilidad!B2:B,"SI")']
    ];
    // The labels are text and the counts are formulas: each goes in with its own call (setFormulas turns a plain label into an error).
    panel.getRange(2, 1, rows.length, 1).setValues(rows.map(function (r) { return [r[0]]; }));
    panel.getRange(2, 2, rows.length, 1).setFormulas(rows.map(function (r) { return [r[1]]; }));
    panel.getRange(11, 1).setValue('Modelos con más problemas (3 intentos o más)').setFontWeight('bold');
    panel.getRange(12, 1).setFormula('=IFERROR(QUERY(Resumen!A2:Q,"select C,D,E,F,P where F>=3 order by P desc limit 10 label C \'Modelo\', D \'GPU\', E \'Versión\', F \'Intentos\', P \'% con problema\'",0),"Todavía no hay datos")');
    panel.getRange(25, 1).setValue('Errores más repetidos').setFontWeight('bold');
    panel.getRange(26, 1).setFormula('=IFERROR(QUERY(Errores!A2:M,"select B,C,D,E where C>=1 order by C desc limit 10 label B \'Error\', C \'Veces\', D \'Jugadores\', E \'Modelos\'",0),"Todavía no hay datos")');
    panel.setColumnWidth(1, 360);
  }
  const has = ScriptApp.getProjectTriggers().some(function (t) { return t.getHandlerFunction() === 'procesarAcciones'; });
  if (!has) ScriptApp.newTrigger('procesarAcciones').timeBased().everyMinutes(10).create();
}
