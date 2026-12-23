/**
 * DevVault Pro · Full Auto Google Sheets Backend (v1.1.0)
 * Deployment:
 *   1. Buka https://script.google.com -> Project Baru -> tempel seluruh kode ini.
 *   2. (Opsional disarankan) Project Settings -> Script Properties -> tambah:
 *      ALLOWED_CLIENT_ID = <Web Client ID dari Firebase / Google Cloud>
 *   3. Klik Deploy -> New deployment -> Type: Web app
 *      - Execute as: Me
 *      - Who has access: Anyone (atau Anyone with Google Account)
 *   4. Salin URL Web App (https://script.google.com/macros/s/.../exec) ke DevVault Pro -> Sheet Sync.
 */

const APP_VERSION = 'v1.1.0';
const DEFAULT_SHEET_NAME = 'DevVault_Snippets';
const LOG_SHEET_NAME = 'Sync_Logs';
const SPREADSHEET_TITLE = 'DevVault Pro Database';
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

function getOrCreateSpreadsheet(preferredId) {
  const props = PropertiesService.getScriptProperties();
  const storedId = preferredId || props.getProperty('SPREADSHEET_ID') || '';

  if (storedId) {
    try {
      const existing = SpreadsheetApp.openById(storedId);
      props.setProperty('SPREADSHEET_ID', existing.getId());
      return existing;
    } catch (err) {
      // Lanjut buat spreadsheet baru jika ID lama sudah dihapus / tidak dapat diakses
    }
  }

  const created = SpreadsheetApp.create(SPREADSHEET_TITLE);
  props.setProperty('SPREADSHEET_ID', created.getId());
  return created;
}

function ensureSheetWithHeaders(spreadsheet, sheetName, headers) {
  let sheet = spreadsheet.getSheetByName(sheetName);
  if (!sheet) {
    const defaultSheet = spreadsheet.getSheets()[0];
    if (
      sheetName === DEFAULT_SHEET_NAME &&
      defaultSheet &&
      defaultSheet.getLastRow() === 0 &&
      defaultSheet.getName() === 'Sheet1'
    ) {
      defaultSheet.setName(sheetName);
      sheet = defaultSheet;
    } else {
      sheet = spreadsheet.insertSheet(sheetName);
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
  } catch (err) {
    // Jangan gagalkan operasi utama hanya karena penulisan log gagal
  }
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

function doGet(e) {
  try {
    const action = String((e && e.parameter && e.parameter.action) || 'health');
    if (action === 'health') {
      return jsonResponse({
        ok: true,
        service: 'DevVault Pro Sheets Backend',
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
    const sheetName = String(body.sheetName || DEFAULT_SHEET_NAME).trim().slice(0, 64) || DEFAULT_SHEET_NAME;
    const spreadsheet = getOrCreateSpreadsheet(String(body.spreadsheetId || '').trim());
    const sheet = ensureSheetWithHeaders(spreadsheet, sheetName, HEADERS);

    if (action === 'init_sheet') {
      const rowCount = Math.max(0, sheet.getLastRow() - 1);
      appendSyncLog(spreadsheet, userId, 'SHEET_INIT', 'SUCCESS', 'Sheet siap digunakan');
      return jsonResponse({
        ok: true,
        version: APP_VERSION,
        spreadsheetId: spreadsheet.getId(),
        spreadsheetUrl: spreadsheet.getUrl(),
        sheetName: sheet.getName(),
        rowCount,
        message: 'Spreadsheet & header otomatis berhasil disiapkan.',
      });
    }

    if (action === 'list') {
      const values = sheet.getDataRange().getValues();
      const snippets = [];
      for (let i = 1; i < values.length; i++) {
        if (String(values[i][1]) === userId && String(values[i][0])) {
          snippets.push(rowToSnippet(values[i]));
        }
      }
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
        if (String(values[i][0]) === id && String(values[i][1]) === userId) {
          foundRow = i + 1;
          break;
        }
      }

      const rowData = [
        id,
        userId,
        neutralizeCell(String(item.title).slice(0, 160)),
        lang,
        neutralizeCell(String(item.code).slice(0, 49000)), // Batas aman 50k karakter per sel Sheets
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

      appendSyncLog(spreadsheet, userId, 'SHEET_SYNC_PUSH', 'SUCCESS', 'Upsert snippet ' + id);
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
        if (String(values[i][0]) === targetId && String(values[i][1]) === userId) {
          sheet.deleteRow(i + 1);
          deleted = true;
        }
      }
      appendSyncLog(spreadsheet, userId, 'SHEET_SYNC_PUSH', 'SUCCESS', 'Hapus snippet ' + targetId);
      return jsonResponse({ ok: true, deleted, id: targetId });
    }

    if (action === 'bulk_sync') {
      const items = Array.isArray(body.snippets) ? body.snippets : [];
      const values = sheet.getDataRange().getValues();
      const retainedRows = [];
      const userMap = {};

      for (let i = 1; i < values.length; i++) {
        const row = values[i];
        if (String(row[1]) === userId && String(row[0])) {
          userMap[String(row[0])] = row;
        } else if (String(row[0])) {
          retainedRows.push(row);
        }
      }

      const nowIso = new Date().toISOString();
      items.forEach(function (item) {
        if (!item || !item.id || !item.title || !item.code) return;
        const id = String(item.id).trim();
        const existingRow = userMap[id];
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
          Math.max(1, Number(item.syncVersion) || 1),
          String(item.updatedAt || nowIso),
          existingRow ? String(existingRow[8] || nowIso) : String(item.createdAt || nowIso),
        ];
      });

      const mergedUserRows = Object.keys(userMap).map(function (k) {
        return userMap[k];
      });
      const finalRows = retainedRows.concat(mergedUserRows);

      if (sheet.getLastRow() > 1) {
        sheet.getRange(2, 1, sheet.getLastRow() - 1, HEADERS.length).clearContent();
      }
      if (finalRows.length > 0) {
        sheet.getRange(2, 1, finalRows.length, HEADERS.length).setValues(finalRows);
      }

      appendSyncLog(
        spreadsheet,
        userId,
        'SHEET_SYNC_PUSH',
        'SUCCESS',
        'Bulk sync ' + items.length + ' snippet (total user: ' + mergedUserRows.length + ')'
      );
      return jsonResponse({
        ok: true,
        spreadsheetId: spreadsheet.getId(),
        spreadsheetUrl: spreadsheet.getUrl(),
        sheetName: sheet.getName(),
        rowCount: mergedUserRows.length,
        message: 'Bulk sync selesai.',
      });
    }

    return jsonResponse({ ok: false, error: 'Action tidak dikenali: ' + action });
  } catch (err) {
    return jsonResponse({ ok: false, error: err.message });
  } finally {
    lock.releaseLock();
  }
}
