/**
 * STDC · Full Auto Google Drive & Google Sheets Backend (v1.4.0)
 * Deployment:
 *   1. Buka https://script.google.com -> Project Baru -> tempel seluruh kode ini.
 *   2. (Opsional disarankan) Project Settings -> Script Properties -> tambah:
 *      ALLOWED_CLIENT_ID = <Web Client ID dari Firebase / Google Cloud>
 *   3. Klik Deploy -> New deployment -> Type: Web app
 *      - Execute as: Me
 *      - Who has access: Anyone (atau Anyone with Google Account)
 *   4. Salin URL Web App (https://script.google.com/macros/s/.../exec) ke STDC -> Drive & Sheets.
 */

const APP_VERSION = 'v1.4.0';
const DEFAULT_SHEET_NAME = 'STDC_Snippets';
const LEGACY_SHEET_NAME = 'DevVault_Snippets';
const LOG_SHEET_NAME = 'Sync_Logs';
const SPREADSHEET_TITLE = 'STDC Database';
const LEGACY_SPREADSHEET_TITLE = 'DevVault Pro Database';
const LOCK_TIMEOUT_MS = 15000;

const HEADERS = [
  'id',
  'user_id',
  'title',
  'language',
  'code',
  'size_bytes',
  'sync_version',
  'updated_at',
  'created_at',
];

const LOG_HEADERS = ['timestamp', 'user_id', 'action', 'status', 'detail'];
const ALLOWED_LANGUAGES = ['javascript', 'python', 'cpp', 'html', 'css'];

function jsonResponse(payload) {
  return ContentService.createTextOutput(JSON.stringify(payload)).setMimeType(
    ContentService.MimeType.JSON
  );
}

function userPropKey(userId) {
  const safe = String(userId || '').replace(/[^a-zA-Z0-9_]/g, '_').slice(0, 64);
  return 'STDC_SHEET_ID_' + safe;
}

function driveBackupFileName(userId) {
  const safe = String(userId || 'default').replace(/[^a-zA-Z0-9_\-]/g, '_').slice(0, 24) || 'default';
  return 'STDC_Drive_Backup_' + safe + '.json';
}

function upsertDriveBackup(userId, snippets) {
  try {
    const fileName = driveBackupFileName(userId);
    const payload = JSON.stringify(Array.isArray(snippets) ? snippets : [], null, 2);
    const iter = DriveApp.getFilesByName(fileName);
    while (iter.hasNext()) {
      const f = iter.next();
      if (!f.isTrashed()) {
        f.setContent(payload);
        return f.getId();
      }
    }
    const created = DriveApp.createFile(fileName, payload, MimeType.PLAIN_TEXT);
    return created.getId();
  } catch (err) {
    return '';
  }
}

function readDriveBackup(userId) {
  try {
    const iter = DriveApp.getFilesByName(driveBackupFileName(userId));
    while (iter.hasNext()) {
      const f = iter.next();
      if (!f.isTrashed()) {
        const parsed = JSON.parse(f.getBlob().getDataAsString() || '[]');
        return Array.isArray(parsed) ? parsed : [];
      }
    }
  } catch (err) {}
  return [];
}

function listDriveSpreadsheetsAndFiles() {
  const files = [];
  try {
    const ssIter = DriveApp.getFilesByType(MimeType.GOOGLE_SHEETS);
    let count = 0;
    while (ssIter.hasNext() && count < 40) {
      const f = ssIter.next();
      if (f.isTrashed()) continue;
      files.push({
        id: f.getId(),
        name: f.getName(),
        mimeType: f.getMimeType(),
        modifiedTime: f.getLastUpdated().toISOString(),
        sizeBytes: f.getSize(),
        webViewLink: f.getUrl(),
      });
      count++;
    }
  } catch (err) {
    // Drive scope optional jika belum diotorisasi di Apps Script
  }
  return files;
}

function findExistingSpreadsheetForUser(userId, preferredId) {
  const props = PropertiesService.getScriptProperties();
  const candidates = [];
  if (preferredId) candidates.push(preferredId);
  const perUserId = props.getProperty(userPropKey(userId));
  if (perUserId) candidates.push(perUserId);

  for (let i = 0; i < candidates.length; i++) {
    try {
      const ss = SpreadsheetApp.openById(candidates[i]);
      props.setProperty(userPropKey(userId), ss.getId());
      return { spreadsheet: ss, created: false, matchedExisting: true };
    } catch (err) {}
  }

  // Cari di Google Drive berdasarkan nama STDC / DevVault
  try {
    const targets = [
      SPREADSHEET_TITLE + ' - ' + userId.slice(0, 24),
      SPREADSHEET_TITLE,
      LEGACY_SPREADSHEET_TITLE,
    ];
    for (let t = 0; t < targets.length; t++) {
      const iter = DriveApp.getFilesByName(targets[t]);
      while (iter.hasNext()) {
        const file = iter.next();
        if (!file.isTrashed() && file.getMimeType() === MimeType.GOOGLE_SHEETS) {
          const ss = SpreadsheetApp.openById(file.getId());
          props.setProperty(userPropKey(userId), ss.getId());
          return { spreadsheet: ss, created: false, matchedExisting: true };
        }
      }
    }
  } catch (err) {}

  return { spreadsheet: null, created: false, matchedExisting: false };
}

function getOrCreateSpreadsheetForUser(userId, preferredId, customTitle) {
  const found = findExistingSpreadsheetForUser(userId, preferredId);
  if (found.spreadsheet && !customTitle) {
    return found;
  }
  const title = String(customTitle || (SPREADSHEET_TITLE + ' - ' + userId.slice(0, 12)))
    .trim()
    .slice(0, 120);
  const created = SpreadsheetApp.create(title);
  PropertiesService.getScriptProperties().setProperty(userPropKey(userId), created.getId());
  return { spreadsheet: created, created: true, matchedExisting: false };
}

function ensureSheetWithHeaders(spreadsheet, sheetName, headers) {
  let sheet = spreadsheet.getSheetByName(sheetName);
  if (!sheet && sheetName === DEFAULT_SHEET_NAME) {
    sheet = spreadsheet.getSheetByName(LEGACY_SHEET_NAME);
  }
  if (!sheet) {
    const defaultSheet = spreadsheet.getSheets()[0];
    if (
      sheetName === DEFAULT_SHEET_NAME &&
      defaultSheet &&
      defaultSheet.getLastRow() === 0 &&
      defaultSheet.getName() === 'Sheet1'
    ) {
      defaultSheet.setName(nameOrDefault(sheetName));
      sheet = defaultSheet;
    } else {
      sheet = spreadsheet.insertSheet(nameOrDefault(sheetName));
    }
  }

  if (sheet.getLastRow() === 0) {
    const headerRange = sheet.getRange(1, 1, 1, headers.length);
    headerRange.setValues([headers]);
    headerRange.setBackground('#0B1121');
    headerRange.setFontColor('#60CFFF');
    headerRange.setFontWeight('bold');
    sheet.setFrozenRows(1);
    sheet.getRange(1, 1, sheet.getMaxRows(), headers.length).setNumberFormat('@');
  }

  return sheet;
}

function nameOrDefault(sheetName) {
  return String(sheetName || DEFAULT_SHEET_NAME).trim().slice(0, 64) || DEFAULT_SHEET_NAME;
}

function verifyRequestIdentity(body) {
  const userId = String(body.userId || '').trim();
  if (!userId || userId.length > 128) {
    return { ok: false, error: 'userId wajib diisi dan valid' };
  }

  const idToken = String(body.idToken || '').trim();
  const props = PropertiesService.getScriptProperties();
  const allowedClientId = String(props.getProperty('ALLOWED_CLIENT_ID') || '').trim();

  if (allowedClientId) {
    if (!idToken) {
      return { ok: false, error: 'idToken wajib disertakan untuk verifikasi server' };
    }
    try {
      const resp = UrlFetchApp.fetch(
        'https://oauth2.googleapis.com/tokeninfo?id_token=' + encodeURIComponent(idToken),
        { muteHttpExceptions: true }
      );
      if (resp.getResponseCode() !== 200) {
        return { ok: false, error: 'Token Google tidak valid atau kedaluwarsa' };
      }
      const claims = JSON.parse(resp.getContentText());
      if (claims.aud !== allowedClientId) {
        return { ok: false, error: 'Audience token tidak cocok dengan ALLOWED_CLIENT_ID' };
      }
      if (String(claims.user_id || claims.sub || '') === '') {
        return { ok: false, error: 'Token Google tidak memiliki subject ID' };
      }
    } catch (err) {
      return { ok: false, error: 'Gagal memverifikasi token Google: ' + err.message };
    }
  }

  return { ok: true, userId };
}

function neutralizeCell(value) {
  const str = String(value === null || value === undefined ? '' : value);
  if (/^[=+\-@\t\r]/.test(str)) {
    return "'" + str;
  }
  return str;
}

function restoreCell(value) {
  const str = String(value === null || value === undefined ? '' : value);
  if (str.length > 1 && str[0] === "'" && /^[=+\-@\t\r]/.test(str[1])) {
    return str.slice(1);
  }
  return str;
}

function appendSyncLog(spreadsheet, userId, action, status, detail) {
  try {
    const logSheet = ensureSheetWithHeaders(spreadsheet, LOG_SHEET_NAME, LOG_HEADERS);
    logSheet.appendRow([
      new Date().toISOString(),
      userId,
      String(action).slice(0, 64),
      String(status).slice(0, 20),
      neutralizeCell(String(detail).slice(0, 300)),
    ]);
  } catch (err) {}
}

function rowToSnippet(row) {
  return {
    id: String(row[0] || ''),
    userId: String(row[1] || ''),
    title: restoreCell(row[2]),
    language: ALLOWED_LANGUAGES.includes(String(row[3]).toLowerCase())
      ? String(row[3]).toLowerCase()
      : 'javascript',
    code: restoreCell(row[4]),
    sizeBytes: Number(row[5]) || 0,
    syncVersion: Math.max(1, Number(row[6]) || 1),
    updatedAt: String(row[7] || ''),
    createdAt: String(row[8] || ''),
  };
}

function collectUserSnippets(sheet, userId) {
  const values = sheet.getDataRange().getValues();
  const snippets = [];
  for (let i = 1; i < values.length; i++) {
    const rowOwner = String(values[i][1] || '').trim();
    if (String(values[i][0]) && (rowOwner === userId || rowOwner === '')) {
      snippets.push(rowToSnippet(values[i]));
    }
  }
  return snippets;
}

function doGet(e) {
  try {
    const action = String((e && e.parameter && e.parameter.action) || 'health');
    if (action === 'health') {
      return jsonResponse({
        ok: true,
        service: 'STDC Drive & Sheets Backend',
        version: APP_VERSION,
        timestamp: new Date().toISOString(),
      });
    }
    return jsonResponse({ ok: false, error: 'Gunakan HTTP POST untuk operasi data.' });
  } catch (err) {
    return jsonResponse({ ok: false, error: err.message });
  }
}

function doPost(e) {
  const lock = LockService.getScriptLock();
  try {
    lock.waitLock(LOCK_TIMEOUT_MS);
  } catch (lockErr) {
    return jsonResponse({
      ok: false,
      code: 'RATE_LIMITED',
      error: 'Spreadsheet sedang sibuk, silakan coba beberapa detik lagi.',
    });
  }

  try {
    const rawBody = (e && e.postData && e.postData.contents) || '{}';
    const body = JSON.parse(rawBody);
    const action = String(body.action || '').trim();
    const auth = verifyRequestIdentity(body);
    if (!auth.ok) {
      return jsonResponse({ ok: false, code: 'UNAUTHORIZED', error: auth.error });
    }

    const userId = auth.userId;
    const sheetName = nameOrDefault(body.sheetName);

    if (action === 'list_drive') {
      return jsonResponse({
        ok: true,
        version: APP_VERSION,
        driveFiles: listDriveSpreadsheetsAndFiles(),
      });
    }

    const preferredId = String(body.spreadsheetId || '').trim();
    const customTitle = action === 'create_spreadsheet'
      ? String(body.title || (SPREADSHEET_TITLE + ' - ' + userId.slice(0, 12))).trim()
      : '';
    const resolved = getOrCreateSpreadsheetForUser(userId, preferredId, customTitle);
    const spreadsheet = resolved.spreadsheet;
    const sheet = ensureSheetWithHeaders(spreadsheet, sheetName, HEADERS);

    if (action === 'init_sheet' || action === 'auto_discover_and_init' || action === 'create_spreadsheet') {
      const sheetSnippets = collectUserSnippets(sheet, userId);
      const backupSnippets = readDriveBackup(userId);
      const mergedMap = {};
      sheetSnippets.forEach(function (s) { mergedMap[s.id] = s; });
      backupSnippets.forEach(function (b) {
        if (!b || !b.id) return;
        const prev = mergedMap[b.id];
        const bVer = Math.max(1, Number(b.syncVersion) || 1);
        const pVer = prev ? Math.max(1, Number(prev.syncVersion) || 1) : 0;
        if (!prev || bVer > pVer || (bVer === pVer && String(b.code || '').length > String(prev.code || '').length)) {
          mergedMap[b.id] = b;
        }
      });
      const snippets = Object.keys(mergedMap).map(function (k) { return mergedMap[k]; });
      const msg = resolved.created
        ? 'Spreadsheet baru dibuat otomatis & backup Drive permanen siap.'
        : 'Spreadsheet lama terhubung otomatis (' + snippets.length + ' snippet permanen).';
      appendSyncLog(spreadsheet, userId, 'SHEET_INIT', 'SUCCESS', msg);
      return jsonResponse({
        ok: true,
        version: APP_VERSION,
        created: resolved.created,
        matchedExisting: resolved.matchedExisting,
        spreadsheetId: spreadsheet.getId(),
        spreadsheetUrl: spreadsheet.getUrl(),
        sheetName: sheet.getName(),
        rowCount: snippets.length,
        snippets,
        driveFiles: listDriveSpreadsheetsAndFiles(),
        message: msg,
      });
    }

    if (action === 'list') {
      const snippets = collectUserSnippets(sheet, userId);
      appendSyncLog(spreadsheet, userId, 'SHEET_SYNC_PULL', 'SUCCESS', 'Dimuat ' + snippets.length + ' snippet');
      return jsonResponse({
        ok: true,
        spreadsheetId: spreadsheet.getId(),
        spreadsheetUrl: spreadsheet.getUrl(),
        sheetName: sheet.getName(),
        snippets,
        rowCount: snippets.length,
      });
    }

    if (action === 'upsert') {
      const item = body.snippet;
      if (!item || !item.id || !item.title || !item.code) {
        return jsonResponse({ ok: false, error: 'Payload snippet tidak lengkap.' });
      }
      const id = String(item.id).trim();
      const lang = ALLOWED_LANGUAGES.includes(String(item.language || '').toLowerCase())
        ? String(item.language).toLowerCase()
        : 'javascript';
      const nowIso = new Date().toISOString();
      const values = sheet.getDataRange().getValues();
      let foundRow = -1;
      for (let i = 1; i < values.length; i++) {
        if (String(values[i][0]) === id && (String(values[i][1]) === userId || String(values[i][1]) === '')) {
          foundRow = i + 1;
          break;
        }
      }

      const rowData = [
        id,
        userId,
        neutralizeCell(String(item.title).slice(0, 160)),
        lang,
        neutralizeCell(String(item.code).slice(0, 49000)),
        Number(item.sizeBytes) || 0,
        Math.max(1, Number(item.syncVersion) || 1),
        String(item.updatedAt || nowIso),
        foundRow > 0 ? String(values[foundRow - 1][8] || nowIso) : String(item.createdAt || nowIso),
      ];

      if (foundRow > 0) {
        sheet.getRange(foundRow, 1, 1, HEADERS.length).setValues([rowData]);
      } else {
        sheet.appendRow(rowData);
      }

      upsertDriveBackup(userId, collectUserSnippets(sheet, userId));
      appendSyncLog(spreadsheet, userId, 'SHEET_SYNC_PUSH', 'SUCCESS', 'Upsert permanen ' + id);
      return jsonResponse({
        ok: true,
        spreadsheetId: spreadsheet.getId(),
        spreadsheetUrl: spreadsheet.getUrl(),
        sheetName: sheet.getName(),
        id,
      });
    }

    if (action === 'delete') {
      const targetId = String(body.snippetId || '').trim();
      if (!targetId) {
        return jsonResponse({ ok: false, error: 'snippetId wajib diisi.' });
      }
      const values = sheet.getDataRange().getValues();
      let deleted = false;
      for (let i = values.length - 1; i >= 1; i--) {
        if (String(values[i][0]) === targetId && (String(values[i][1]) === userId || String(values[i][1]) === '')) {
          sheet.deleteRow(i + 1);
          deleted = true;
        }
      }
      upsertDriveBackup(userId, collectUserSnippets(sheet, userId));
      appendSyncLog(spreadsheet, userId, 'SHEET_MANUAL_DELETE', 'WARNING', 'Hapus manual ' + targetId);
      return jsonResponse({ ok: true, deleted, id: targetId });
    }

    if (action === 'bulk_sync' || action === 'sync_backup') {
      const items = Array.isArray(body.snippets) ? body.snippets : [];
      const values = sheet.getDataRange().getValues();
      const retainedRows = [];
      const userMap = {};

      for (let i = 1; i < values.length; i++) {
        const row = values[i];
        const rowId = String(row[0] || '').trim();
        if (!rowId) continue;
        const rowOwner = String(row[1] || '').trim();
        if (rowOwner === userId || rowOwner === '') {
          userMap[rowId] = row;
        } else {
          retainedRows.push(row);
        }
      }

      const nowIso = new Date().toISOString();
      items.forEach(function (item) {
        if (!item || !item.id || !item.title || !item.code) return;
        const id = String(item.id).trim();
        const existingRow = userMap[id];
        const inVer = Math.max(1, Number(item.syncVersion) || 1);
        const inUpd = Date.parse(item.updatedAt || '') || 0;
        const prevVer = existingRow ? Math.max(1, Number(existingRow[6]) || 1) : 0;
        const prevUpd = existingRow ? (Date.parse(existingRow[7] || '') || 0) : 0;

        // Non-destructive merge: never overwrite a newer remote version with an older payload
        if (existingRow && (inVer < prevVer || (inVer === prevVer && inUpd < prevUpd))) {
          return;
        }

        const lang = ALLOWED_LANGUAGES.includes(String(item.language || '').toLowerCase())
          ? String(item.language).toLowerCase()
          : 'javascript';
        userMap[id] = [
          id,
          userId,
          neutralizeCell(String(item.title).slice(0, 160)),
          lang,
          neutralizeCell(String(item.code).slice(0, 49000)),
          Number(item.sizeBytes) || 0,
          inVer,
          String(item.updatedAt || nowIso),
          existingRow ? String(existingRow[8] || nowIso) : String(item.createdAt || nowIso),
        ];
      });

      const mergedUserRows = Object.keys(userMap).map(function (k) {
        return userMap[k];
      });
      const finalRows = retainedRows.concat(mergedUserRows);

      // Write merged superset in place WITHOUT clearContent()
      if (finalRows.length > 0) {
        sheet.getRange(2, 1, finalRows.length, HEADERS.length).setValues(finalRows);
      }

      const mergedSnippets = mergedUserRows.map(rowToSnippet);
      upsertDriveBackup(userId, mergedSnippets);

      appendSyncLog(
        spreadsheet,
        userId,
        'SHEET_SYNC_PUSH',
        'SUCCESS',
        'Merge permanen ' + items.length + ' snippet (total user: ' + mergedUserRows.length + ')'
      );
      return jsonResponse({
        ok: true,
        spreadsheetId: spreadsheet.getId(),
        spreadsheetUrl: spreadsheet.getUrl(),
        sheetName: sheet.getName(),
        rowCount: mergedUserRows.length,
        snippets: mergedSnippets,
        message: 'Sinkronisasi permanen selesai.',
      });
    }

    return jsonResponse({ ok: false, error: 'Action tidak dikenali: ' + action });
  } catch (err) {
    return jsonResponse({ ok: false, error: err.message });
  } finally {
    lock.releaseLock();
  }
}
