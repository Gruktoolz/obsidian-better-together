/** Obsidian private diagnostic receiver. Deploy as owner; Drive files remain private. */
const SPREADSHEET_ID = '1IwYqReQoSEckU9QcWwPMvsSihnYsEcdSlYr6Ip9lg8s';
const SHEET_NAME = 'Reportes';
const MAX_BODY_CHARS = 17000000;
const MAX_DIAGNOSTIC_BYTES = 8 * 1024 * 1024;
// Keep the cap below the consumer Drive file-creation quota while allowing
// the current pre-alpha test group to submit more than one round of reports.
const MAX_REPORTS_PER_DAY = 200;
const REPORT_ID_COLUMN = 1;
const SUMMARY_COLUMN = 22;
const RECEIVED_UTC_COLUMN = 23;

function doGet() {
  return json_({ ok: true, service: 'Obsidian report receiver', schema_version: 1 });
}

function doPost(e) {
  let lock;
  try {
    const raw = e && e.postData && e.postData.contents;
    if (!raw || raw.length > MAX_BODY_CHARS) return json_({ ok: false, error: 'Solicitud vacía o demasiado grande.' });
    const request = JSON.parse(raw);
    if (request.schema_version !== 1) return json_({ ok: false, error: 'Versión de reporte no compatible.' });
    const summary = request.summary || {};
    const id = text_(request.report_id || summary.report_id, 80);
    if (!/^[a-f0-9-]{16,80}$/i.test(id)) return json_({ ok: false, error: 'Identificador inválido.' });
    const diagnosticReport = request.diagnostic_report;
    if (typeof diagnosticReport !== 'string' || diagnosticReport.length === 0) {
      return json_({ ok: false, error: 'El reporte completo está vacío.' });
    }
    const reportName = 'Obsidian-reporte-' + id + '.txt';
    const reportBlob = Utilities.newBlob(diagnosticReport, MimeType.PLAIN_TEXT, reportName);
    if (reportBlob.getBytes().length > MAX_DIAGNOSTIC_BYTES) {
      return json_({ ok: false, error: 'El reporte completo supera el máximo de 8 MiB.' });
    }

    lock = LockService.getScriptLock();
    lock.waitLock(20000);
    const sheet = SpreadsheetApp.openById(SPREADSHEET_ID).getSheetByName(SHEET_NAME);
    if (!sheet) throw new Error('No existe la pestaña configurada.');
    // After release cleanup is initialized, acknowledge but do not store reports
    // from builds older than the latest published release with an APK.
    const latestVersion = PropertiesService.getScriptProperties()
      .getProperty('obsidian_reports_release_version');
    const incomingVersion = String(summary.app_version || '').replace(/^v/i, '');
    if (latestVersion && incomingVersion !== latestVersion) {
      console.log('Reporte ignorado por versión obsoleta: ' + incomingVersion + '; actual: ' + latestVersion);
      return json_({ ok: true, ignored: true, reason: 'obsolete_app_version', current_version: latestVersion });
    }
    ensureReceivedColumn_(sheet);
    const existing = findReportRow_(sheet, id);
    if (!existing && countToday_(sheet) >= MAX_REPORTS_PER_DAY) {
      return json_({ ok: false, error: 'Se alcanzó el límite diario configurado de 200 reportes del receptor. El informe no se guardó; vuelve a intentarlo después del reinicio diario UTC.' });
    }
    const file = findOrCreatePrivateFile_(reportName, reportBlob);
    const receivedUtc = new Date();

    if (existing) {
      // Repair the row if Drive succeeded earlier but the sheet write did not.
      sheet.getRange(existing, SUMMARY_COLUMN).setValue(JSON.stringify(payload_(summary, id, file)));
      if (!sheet.getRange(existing, RECEIVED_UTC_COLUMN).getValue()) {
        sheet.getRange(existing, RECEIVED_UTC_COLUMN).setValue(receivedUtc);
      }
      SpreadsheetApp.flush();
      return json_({ ok: true, duplicate: true, message: 'Este reporte ya estaba registrado.' });
    }

    const receivedSummary = payload_(summary, id, file);
    const row = [
      id, text_(summary.created_utc, 40), text_(summary.app_version, 80),
      text_(summary.manufacturer, 120), text_(summary.model, 120),
      text_(summary.cpu_soc, 300), text_(summary.android, 40),
      text_(summary.android_build, 180), text_(summary.gpu, 300),
      text_(summary.gpu_driver, 300), text_(summary.total_ram_mb, 40),
      text_(summary.available_ram_mb, 40), text_(summary.process_pss_mb, 40),
      text_(summary.process_rss_mb, 40), text_(summary.thermal_status, 40),
      text_(summary.last_exit_reason, 100), text_(summary.fps, 40),
      text_(summary.frame_p95_ms, 40), text_(summary.render_distance, 40),
      text_(summary.error, 1600), text_(summary.description, 4000),
      JSON.stringify(receivedSummary), receivedUtc
    ].map(safeCell_);
    sheet.appendRow(row);
    SpreadsheetApp.flush();
    return json_({ ok: true, duplicate: false, message: 'Reporte completo con registros recibido.' });
  } catch (err) {
    console.error('Report ingest failed: ' + String(err).slice(0, 500));
    return json_({ ok: false, error: 'No se pudo guardar el reporte. Inténtalo de nuevo más tarde.' });
  } finally {
    if (lock && lock.hasLock()) lock.releaseLock();
  }
}

function ensureReceivedColumn_(sheet) {
  const header = sheet.getRange(1, RECEIVED_UTC_COLUMN);
  if (!header.getValue()) header.setValue('Servidor recibido UTC');
}

function findReportRow_(sheet, id) {
  const last = sheet.getLastRow();
  if (last < 2) return 0;
  const match = sheet.getRange(2, REPORT_ID_COLUMN, last - 1, 1)
    .createTextFinder(id).matchEntireCell(true).findNext();
  return match ? match.getRow() : 0;
}

function findOrCreatePrivateFile_(name, blob) {
  const matches = DriveApp.getFilesByName(name);
  if (matches.hasNext()) return matches.next();
  // createFile does not grant link access; the file inherits the owner's private Drive permissions.
  return DriveApp.createFile(blob);
}

function countToday_(sheet) {
  const last = sheet.getLastRow();
  if (last < 2) return 0;
  const today = Utilities.formatDate(new Date(), 'UTC', 'yyyy-MM-dd');
  const received = sheet.getRange(2, RECEIVED_UTC_COLUMN, last - 1, 1).getValues();
  const created = sheet.getRange(2, 2, last - 1, 1).getValues();
  let count = 0;
  for (let i = 0; i < received.length; i++) {
    const serverTime = received[i][0];
    const timestamp = serverTime instanceof Date ? serverTime.toISOString() : String(serverTime || '');
    const clientTime = String(created[i][0] || '');
    if (timestamp.slice(0, 10) === today || (!timestamp && clientTime.slice(0, 10) === today)) count++;
  }
  return count;
}

function payload_(summary, id, file) {
  return {
    schema_version: 1, platform: 'android', report_id: id,
    api: text_(summary.api, 12), abis: text_(summary.abis, 80),
    native_heap_mb: text_(summary.native_heap_mb, 40),
    process_swap_mb: text_(summary.process_swap_mb, 40),
    gpu: text_(summary.gpu, 300),
    graphics_backend: text_(summary.graphics_backend, 40),
    memory_scope: text_(summary.memory_scope, 40),
    game_exit_pss_mb: text_(summary.game_exit_pss_mb, 40),
    game_exit_rss_mb: text_(summary.game_exit_rss_mb, 40),
    last_exit_process: text_(summary.last_exit_process, 160),
    last_exit_pid: text_(summary.last_exit_pid, 20),
    last_exit_reason: text_(summary.last_exit_reason, 80),
    last_exit_status: text_(summary.last_exit_status, 100),
    last_exit_correlated: text_(summary.last_exit_correlated, 8),
    last_exit_timestamp_ms: text_(summary.last_exit_timestamp_ms, 30),
    native_crash_signal: text_(summary.native_crash_signal, 80),
    native_crash_top_frame: text_(summary.native_crash_top_frame, 600),
    performance_stage: text_(summary.performance_stage, 40),
    performance_timestamp_ms: text_(summary.performance_timestamp_ms, 30),
    performance_window_ms: text_(summary.performance_window_ms, 30),
    private_diagnostic_file: file.getUrl()
  };
}

function text_(value, max) {
  if (value === null || value === undefined) return '';
  return String(value).replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F]/g, '').slice(0, max);
}

function safeCell_(value) {
  const s = String(value == null ? '' : value);
  return /^[\s]*[=+@-]/.test(s) ? "'" + s : s;
}

function json_(value) {
  return ContentService.createTextOutput(JSON.stringify(value)).setMimeType(ContentService.MimeType.JSON);
}
