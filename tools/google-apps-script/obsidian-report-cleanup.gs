/** Limpieza del receptor de reportes Obsidian.
 * La limpieza manual no forma parte de doPost(); la limpieza por release usa un trigger aparte.
 * Ejecuta previewObsidianReportCleanup() para ver el alcance.
 * Ejecuta clearObsidianReportsNow() solo cuando quieras vaciar la hoja y mandar los TXT a la papelera.
 */

function previewObsidianReportCleanup() {
  const sheet = getObsidianReportsSheet_();
  const rows = Math.max(0, sheet.getLastRow() - 1);
  const files = listObsidianReportFiles_();
  const message = 'Hoja: ' + SHEET_NAME + '; filas de datos que se vaciarían: ' + rows +
    '; TXT Obsidian-reporte-*.txt que se mandarían a papelera: ' + files.length +
    '. No se modificó nada.';
  console.log(message);
  return message;
}

/** Acción manual destructiva (pero recuperable desde la papelera de Drive). */
function clearObsidianReportsNow() {
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    const result = clearObsidianReportsLocked_();
    PropertiesService.getScriptProperties().setProperty(
      OBSIDIAN_RETENTION_LAST_CLEANUP_KEY, String(Date.now())
    );
    return result;
  } finally {
    lock.releaseLock();
  }
}

const OBSIDIAN_RETENTION_INTERVAL_MS = 48 * 60 * 60 * 1000;
const OBSIDIAN_RETENTION_CHECK_INTERVAL_HOURS = 1;
const OBSIDIAN_RETENTION_LAST_CLEANUP_KEY = 'obsidian_reports_last_48h_cleanup_ms';
const OBSIDIAN_RETENTION_HANDLER = 'checkObsidian48HourReportCleanup';

/**
 * Run once as the script owner. Installs one hourly trigger and starts the 48-hour
 * retention clock now; setup itself never clears the sheet or trashes files.
 */
function enableObsidian48HourReportCleanup() {
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    const triggers = ScriptApp.getProjectTriggers().filter(
      trigger => trigger.getHandlerFunction() === OBSIDIAN_RETENTION_HANDLER
    );
    if (triggers.length === 0) {
      ScriptApp.newTrigger(OBSIDIAN_RETENTION_HANDLER)
        .timeBased()
        .everyHours(OBSIDIAN_RETENTION_CHECK_INTERVAL_HOURS)
        .create();
    } else {
      // Keep exactly one copy of this maintenance trigger; preserve all other triggers.
      triggers.slice(1).forEach(trigger => ScriptApp.deleteTrigger(trigger));
    }

    const properties = PropertiesService.getScriptProperties();
    if (!properties.getProperty(OBSIDIAN_RETENTION_LAST_CLEANUP_KEY)) {
      properties.setProperty(OBSIDIAN_RETENTION_LAST_CLEANUP_KEY, String(Date.now()));
    }
    const nextMs = Number(properties.getProperty(OBSIDIAN_RETENTION_LAST_CLEANUP_KEY)) +
      OBSIDIAN_RETENTION_INTERVAL_MS;
    const next = Utilities.formatDate(new Date(nextMs), Session.getScriptTimeZone(), 'yyyy-MM-dd HH:mm:ss');
    const result = 'Limpieza automática configurada: revisión cada hora; próxima limpieza desde ' +
      next + ' (' + Session.getScriptTimeZone() + '). La configuración no borró datos.';
    console.log(result);
    return result;
  } finally {
    lock.releaseLock();
  }
}

/** Clock trigger: clears all report rows and matching TXT after 48 hours have elapsed. */
function checkObsidian48HourReportCleanup() {
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    const properties = PropertiesService.getScriptProperties();
    const lastCleanupMs = Number(properties.getProperty(OBSIDIAN_RETENTION_LAST_CLEANUP_KEY));
    if (!Number.isFinite(lastCleanupMs) || lastCleanupMs <= 0) {
      // Safe recovery if a trigger exists but setup metadata was removed: start the clock,
      // never erase data on the first uninitialized execution.
      properties.setProperty(OBSIDIAN_RETENTION_LAST_CLEANUP_KEY, String(Date.now()));
      console.log('Reloj de retención inicializado; no se borró ningún reporte.');
      return;
    }

    const elapsedMs = Date.now() - lastCleanupMs;
    if (elapsedMs < OBSIDIAN_RETENTION_INTERVAL_MS) {
      console.log('Aún no se cumplen 48 horas; no se modificaron los reportes.');
      return;
    }

    const result = clearObsidianReportsLocked_();
    // Advance only after the files and sheet have both been processed successfully.
    properties.setProperty(OBSIDIAN_RETENTION_LAST_CLEANUP_KEY, String(Date.now()));
    console.log('Limpieza automática de 48 horas: ' + result);
    return result;
  } finally {
    lock.releaseLock();
  }
}

/** Caller must hold the script lock. */
function clearObsidianReportsLocked_() {
  const sheet = getObsidianReportsSheet_();
  const files = listObsidianReportFiles_();
  const rowCount = Math.max(0, sheet.getLastRow() - 1);

  // TXT are recoverable in Drive trash. If any operation fails, retain the sheet rows.
  files.forEach(file => file.setTrashed(true));

  // Keep header and formatting; clear only report values.
  if (rowCount > 0) {
    sheet.getRange(2, 1, rowCount, Math.max(1, sheet.getLastColumn())).clearContent();
  }
  SpreadsheetApp.flush();

  const result = rowCount + ' fila(s) vaciadas en ' + SHEET_NAME + '; ' +
    files.length + ' TXT movidos a la papelera de Drive.';
  console.log(result);
  return result;
}

function getObsidianReportsSheet_() {
  const spreadsheet = SpreadsheetApp.openById(SPREADSHEET_ID);
  const sheet = spreadsheet.getSheetByName(SHEET_NAME);
  if (!sheet) throw new Error('No existe la pestaña ' + SHEET_NAME + '. No se modificó nada.');
  return sheet;
}

/** Solo selecciona TXT creados por el receptor: Obsidian-reporte-<id>.txt */
function listObsidianReportFiles_() {
  const iterator = DriveApp.searchFiles("title contains 'Obsidian-reporte-' and trashed = false");
  const matches = [];
  while (iterator.hasNext()) {
    const file = iterator.next();
    if (/^Obsidian-reporte-[a-f0-9-]{16,80}\.txt$/i.test(file.getName())) matches.push(file);
  }
  return matches;
}

// The public releases API includes pre-releases; GitHub's /latest endpoint does not.
const OBSIDIAN_RELEASES_URL = 'https://api.github.com/repos/Gruktoolz/obsidian-better-together/releases?per_page=20';
const OBSIDIAN_RELEASE_ID_KEY = 'obsidian_reports_release_id';
const OBSIDIAN_RELEASE_VERSION_KEY = 'obsidian_reports_release_version';
const OBSIDIAN_RELEASE_HANDLER = 'checkObsidianReleaseForReportCleanup';

/** Run once as the script owner. The current release becomes the baseline; no data is deleted. */
function enableObsidianReleaseCleanup() {
  const release = getNewestObsidianApkRelease_();
  const properties = PropertiesService.getScriptProperties();
  if (!properties.getProperty(OBSIDIAN_RELEASE_ID_KEY)) {
    properties.setProperty(OBSIDIAN_RELEASE_ID_KEY, String(release.id));
    properties.setProperty(OBSIDIAN_RELEASE_VERSION_KEY, release.version);
  }
  const installed = ScriptApp.getProjectTriggers().some(
    trigger => trigger.getHandlerFunction() === OBSIDIAN_RELEASE_HANDLER
  );
  if (!installed) {
    ScriptApp.newTrigger(OBSIDIAN_RELEASE_HANDLER).timeBased().everyMinutes(15).create();
  }
  const message = 'Vigilancia activa cada 15 min. Base: ' +
    properties.getProperty(OBSIDIAN_RELEASE_VERSION_KEY) + '. No se borró ningún reporte.';
  console.log(message);
  return message;
}

/** Run by the clock trigger. A failed GitHub request never starts cleanup. */
function checkObsidianReleaseForReportCleanup() {
  const release = getNewestObsidianApkRelease_();
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    const properties = PropertiesService.getScriptProperties();
    const previousId = properties.getProperty(OBSIDIAN_RELEASE_ID_KEY);
    if (!previousId) {
      properties.setProperty(OBSIDIAN_RELEASE_ID_KEY, String(release.id));
      properties.setProperty(OBSIDIAN_RELEASE_VERSION_KEY, release.version);
      console.log('Versión inicial registrada; no se borró ningún reporte: ' + release.version);
      return;
    }
    if (previousId === String(release.id)) return;
    // Recreating or editing a release with the same app version is not a new update.
    if (properties.getProperty(OBSIDIAN_RELEASE_VERSION_KEY) === release.version) {
      properties.setProperty(OBSIDIAN_RELEASE_ID_KEY, String(release.id));
      return;
    }

    const sheet = getObsidianReportsSheet_();
    const lastRow = sheet.getLastRow();
    const lastColumn = Math.max(23, sheet.getLastColumn());
    const rows = lastRow > 1 ? sheet.getRange(2, 1, lastRow - 1, lastColumn).getValues() : [];
    const currentIds = new Set();
    const oldIds = new Set();
    const oldRowNumbers = [];
    rows.forEach((row, index) => {
      const id = String(row[0] || '');
      if (!id) return;
      if (String(row[2] || '').replace(/^v/i, '') === release.version) {
        currentIds.add(id);
      } else {
        oldIds.add(id);
        oldRowNumbers.push(index + 2);
      }
    });

    const publishedMs = new Date(release.published_at).getTime();
    const oldFiles = listObsidianReportFiles_().filter(file => {
      const id = file.getName().slice('Obsidian-reporte-'.length, -'.txt'.length);
      return !currentIds.has(id) &&
        (oldIds.has(id) || file.getDateCreated().getTime() < publishedMs);
    });
    // Keep each execution well within the Apps Script time limit. A later trigger resumes.
    const batch = oldFiles.slice(0, 100);
    batch.forEach(file => file.setTrashed(true));
    if (oldFiles.length > batch.length) {
      console.log('Limpieza de ' + release.version + ': ' + batch.length +
        ' TXT a papelera; quedan ' + (oldFiles.length - batch.length) + '.');
      return;
    }

    if (oldRowNumbers.length) {
      const ranges = [];
      let first = oldRowNumbers[0];
      let last = first;
      oldRowNumbers.slice(1).forEach(row => {
        if (row === last + 1) {
          last = row;
        } else {
          ranges.push('A' + first + ':' + columnLetter_(lastColumn) + last);
          first = last = row;
        }
      });
      ranges.push('A' + first + ':' + columnLetter_(lastColumn) + last);
      sheet.getRangeList(ranges).clearContent();
      SpreadsheetApp.flush();
    }
    properties.setProperty(OBSIDIAN_RELEASE_ID_KEY, String(release.id));
    properties.setProperty(OBSIDIAN_RELEASE_VERSION_KEY, release.version);
    console.log('Nueva versión ' + release.version + ': ' + oldRowNumbers.length +
      ' filas anteriores vaciadas; ' + batch.length + ' TXT a papelera. Reportes de ' +
      release.version + ' conservados.');
  } finally {
    lock.releaseLock();
  }
}

function getNewestObsidianApkRelease_() {
  const response = UrlFetchApp.fetch(OBSIDIAN_RELEASES_URL, {
    muteHttpExceptions: true,
    headers: {
      Accept: 'application/vnd.github+json',
      'User-Agent': 'Obsidian-Report-Maintenance',
      'X-GitHub-Api-Version': '2022-11-28'
    }
  });
  // Apps Script may share GitHub's unauthenticated API egress bucket. Fall back
  // to the public Atom feed and inspect that release's expanded asset list.
  if (response.getResponseCode() === 403) return getNewestObsidianApkReleaseFromFeed_();
  if (response.getResponseCode() !== 200) {
    throw new Error('GitHub Releases no respondió 200: ' + response.getResponseCode());
  }
  const releases = JSON.parse(response.getContentText());
  if (!Array.isArray(releases)) throw new Error('Respuesta de releases inválida.');
  const eligible = releases.filter(release => !release.draft && release.published_at &&
    Array.isArray(release.assets) && release.assets.some(asset =>
      asset.state === 'uploaded' && /\.apk$/i.test(asset.name || '')));
  eligible.sort((a, b) => Date.parse(b.published_at) - Date.parse(a.published_at));
  if (!eligible.length) throw new Error('No se encontró una release publicada con APK.');
  const release = eligible[0];
  const version = String(release.tag_name || '').replace(/^v/i, '');
  if (!/^\d+\.\d+\.\d+(?:[-.][a-z0-9.]+)?$/i.test(version)) {
    throw new Error('Tag de versión inesperado; no se limpió nada.');
  }
  return { id: release.id, version, published_at: release.published_at };
}

function getNewestObsidianApkReleaseFromFeed_() {
  const feedResponse = UrlFetchApp.fetch(
    'https://github.com/Gruktoolz/obsidian-better-together/releases.atom',
    { muteHttpExceptions: true, headers: { 'User-Agent': 'Obsidian-Report-Maintenance' } }
  );
  if (feedResponse.getResponseCode() !== 200) {
    throw new Error('Feed de releases respondió: ' + feedResponse.getResponseCode());
  }
  const document = XmlService.parse(feedResponse.getContentText());
  const namespace = XmlService.getNamespace('http://www.w3.org/2005/Atom');
  const entries = document.getRootElement().getChildren('entry', namespace);
  for (let i = 0; i < entries.length; i++) {
    const entry = entries[i];
    const link = entry.getChild('link', namespace);
    const href = link && link.getAttribute('href') ? link.getAttribute('href').getValue() : '';
    const match = href.match(/\/releases\/tag\/(v?\d+\.\d+\.\d+(?:[-.][a-z0-9.]+)?)/i);
    if (!match) continue;
    const version = match[1].replace(/^v/i, '');
    const publishedAt = entry.getChildText('updated', namespace) || '';
    const assetsUrl = 'https://github.com/Gruktoolz/obsidian-better-together/releases/expanded_assets/' +
      encodeURIComponent(match[1]);
    const assetsResponse = UrlFetchApp.fetch(assetsUrl, {
      muteHttpExceptions: true,
      headers: { 'User-Agent': 'Obsidian-Report-Maintenance' }
    });
    if (assetsResponse.getResponseCode() !== 200) {
      throw new Error('No se pudieron verificar assets de ' + version + ': ' + assetsResponse.getResponseCode());
    }
    if (/\.apk/i.test(assetsResponse.getContentText())) {
      return { id: 'feed:' + match[1] + ':' + publishedAt, version, published_at: publishedAt };
    }
  }
  throw new Error('No se encontró una release publicada con APK en el feed de GitHub.');
}

function columnLetter_(column) {
  let result = '';
  while (column > 0) {
    column--;
    result = String.fromCharCode(65 + column % 26) + result;
    column = Math.floor(column / 26);
  }
  return result;
}
