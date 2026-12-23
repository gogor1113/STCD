/**
 * STDC · Scalable Sharded Backend & Master Admin Database (v1.5.0)
 * Architecture:
 *   - Per-user lightweight Spreadsheet shard + permanent Drive JSON backup
 *   - Admin Master Index Spreadsheet ("STDC Master Admin Database" / tab "Users_Index")
 *     owned by ADMIN_EMAIL (default: gogor11112@gmail.com) storing directory & metrics
 *     of all registered users WITHOUT stuffing everyone into one giant sheet.
 *   - Server-side Google identity verification via accessToken (userinfo) or idToken (tokeninfo)
 *   - CacheService caching + TextFinder row lookup + paginated list/admin endpoints
 *   - ZERO clearContent() calls — permanent non-destructive merge storage.
 *
 * Deployment:
 *   1. Buka https://script.google.com (login sebagai gogor11112@gmail.com) -> Project Baru.
 *   2. Tempel seluruh kode ini.
 *   3. (Opsional disarankan) Project Settings -> Script Properties:
 *      - ADMIN_EMAIL = gogor11112@gmail.com
 *      - ALLOWED_CLIENT_ID = <Google OAuth Web Client ID>
 *   4. Deploy -> New deployment -> Type: Web app
 *      - Execute as: Me (akun Admin)
 *      - Who has access: Anyone (verifikasi identitas dilakukan oleh Google OAuth token)
 *   5. Salin URL Web App (https://script.google.com/macros/s/.../exec) ke STDC -> Drive & Sheets.
 */

const APP_VERSION = 'v1.5.0';
const DEFAULT_ADMIN_EMAIL = 'gogor11112@gmail.com';
const DEFAULT_SHEET_NAME = 'STDC_Snippets';
const LEGACY_SHEET_NAME = 'DevVault_Snippets';
const LOG_SHEET_NAME = 'Sync_Logs';
const MASTER_TITLE = 'STDC Master Admin Database';
const MASTER_INDEX_TAB = 'Users_Index';
const SPREADSHEET_TITLE = 'STDC Database';
const LEGACY_SPREADSHEET_TITLE = 'DevVault Pro Database';
const LOCK_TIMEOUT_MS = 12000;
const CACHE_TTL_SEC = 360;
const MAX_CELL_CHARS = 49000;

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

const MASTER_HEADERS = [
  'user_id',
  'email',
  'display_name',
  'spreadsheet_id',
  'spreadsheet_url',
  'drive_backup_id',
  'snippet_count',
  'storage_bytes',
  'last_sync_at',
  'created_at',
];

const LOG_HEADERS = ['timestamp', 'user_id', 'action', 'status', 'detail'];
const ALLOWED_LANGUAGES = ['javascript', 'python', 'cpp', 'html', 'css'];

function jsonResponse(payload) {
  return ContentService.createTextOutput(JSON.stringify(payload)).setMimeType(
    ContentService.MimeType.JSON
  );
}

function getAdminEmail() {
  try {
    const fromProp = String(PropertiesService.getScriptProperties().getProperty('ADMIN_EMAIL') || '').trim();
    if (fromProp) return fromProp.toLowerCase();
  } catch (err) {}
  return DEFAULT_ADMIN_EMAIL.toLowerCase();
}

function getCache() {
  try { return CacheService.getScriptCache(); } catch (err) { return null; }
}

function cacheGet(key) {
  const c = getCache();
  if (!c) return '';
  try { return c.get(key) || ''; } catch (err) { return ''; }
}

function cachePut(key, val, ttl) {
  const c = getCache();
  if (!c || !val) return;
  try { c.put(key, String(val), ttl || CACHE_TTL_SEC); } catch (err) {}
}

function userPropKey(userId) {
  const safe = String(userId || '').replace(/[^a-zA-Z0-9_]/g, '_').slice(0, 64);
  return 'STDC_SHEET_ID_' + safe;
}

function driveBackupFileName(userId) {
  const safe = String(userId || 'default').replace(/[^a-zA-Z0-9_\-]/g, '_').slice(0, 24) || 'default';
  return 'STDC_Drive_Backup_' + safe + '.json';
}

function nameOrDefault(sheetName) {
  return String(sheetName || DEFAULT_SHEET_NAME).replace(/[\[\]*?\/\\:]/g, '_').trim().slice(0, 64) || DEFAULT_SHEET_NAME;
}

function neutralizeCell(value) {
  const str = String(value === null || value === undefined ? '' : value);
  return /^[=+\-@\t\r]/.test(str) ? "'" + str : str;
}

function restoreCell(value) {
  const str = String(value === null || value === undefined ? '' : value);
  return (str.length > 1 && str[0] === "'" && /^[=+\-@\t\r]/.test(str[1])) ? str.slice(1) : str;
}

function safeHttpsUrl(url) {
  const s = String(url || '').trim();
  return s.indexOf('https://') === 0 ? s : '';
}

function verifyRequestIdentity(body, requireVerifiedForAdmin) {
  const props = PropertiesService.getScriptProperties();
  const allowedClientId = String(props.getProperty('ALLOWED_CLIENT_ID') || '').trim();
  const idToken = String(body.idToken || '').trim();
  const accessToken = String(body.accessToken || '').trim();
  const adminEmail = getAdminEmail();

  if (accessToken) {
    try {
      const resp = UrlFetchApp.fetch('https://www.googleapis.com/oauth2/v3/userinfo', {
        headers: { Authorization: 'Bearer ' + accessToken },
        muteHttpExceptions: true,
      });
      if (resp.getResponseCode() !== 200) {
        return { ok: false, error: 'Google accessToken tidak valid atau kedaluwarsa.' };
      }
      const prof = JSON.parse(resp.getContentText() || '{}');
      const sub = String(prof.sub || '').trim();
      const email = String(prof.email || '').trim().toLowerCase();
      const emailVerified = Boolean(prof.email_verified);
      if (!sub) return { ok: false, error: 'Profil Google tidak memiliki sub ID.' };
      return {
        ok: true,
        verified: true,
        userId: sub,
        email: email,
        name: String(prof.name || '').trim().slice(0, 120),
        isAdmin: Boolean(emailVerified && email === adminEmail),
      };
    } catch (err) {
      return { ok: false, error: 'Gagal memverifikasi accessToken Google: ' + err.message };
    }
  }

  if (idToken) {
    try {
      const resp = UrlFetchApp.fetch(
        'https://oauth2.googleapis.com/tokeninfo?id_token=' + encodeURIComponent(idToken),
        { muteHttpExceptions: true }
      );
      if (resp.getResponseCode() !== 200) {
        return { ok: false, error: 'idToken Google tidak valid atau kedaluwarsa.' };
      }
      const claims = JSON.parse(resp.getContentText() || '{}');
      if (allowedClientId && claims.aud !== allowedClientId) {
        return { ok: false, error: 'Audience token tidak cocok dengan ALLOWED_CLIENT_ID.' };
      }
      const sub = String(claims.user_id || claims.sub || '').trim();
      const email = String(claims.email || '').trim().toLowerCase();
      const emailVerified = String(claims.email_verified) === 'true' || claims.email_verified === true;
      if (!sub) return { ok: false, error: 'idToken tidak memiliki subject ID.' };
      return {
        ok: true,
        verified: true,
        userId: sub,
        email: email,
        name: String(claims.name || '').trim().slice(0, 120),
        isAdmin: Boolean(emailVerified && email === adminEmail),
      };
    } catch (err) {
      return { ok: false, error: 'Gagal memverifikasi idToken Google: ' + err.message };
    }
  }

  if (requireVerifiedForAdmin) {
    return { ok: false, error: 'Akses Admin wajib menyertakan Google token terverifikasi.' };
  }
  if (allowedClientId) {
    return { ok: false, error: 'Token Google (idToken/accessToken) wajib disertakan.' };
  }

  const fallbackUid = String(body.userId || '').trim();
  if (!fallbackUid || fallbackUid.length > 128) {
    return { ok: false, error: 'userId wajib diisi dan valid.' };
  }
  return {
    ok: true,
    verified: false,
    userId: fallbackUid,
    email: String(body.email || '').trim().toLowerCase().slice(0, 160),
    name: String(body.displayName || '').trim().slice(0, 120),
    isAdmin: false, // Never grant admin without cryptographic server token verification
  };
}

function ensureSheetWithHeaders(spreadsheet, sheetName, headers) {
  const clean = nameOrDefault(sheetName);
  let sheet = spreadsheet.getSheetByName(clean);
  if (!sheet && clean === DEFAULT_SHEET_NAME) {
    sheet = spreadsheet.getSheetByName(LEGACY_SHEET_NAME);
  }
  if (!sheet) {
    const first = spreadsheet.getSheets()[0];
    if (
      (clean === DEFAULT_SHEET_NAME || clean === MASTER_INDEX_TAB) &&
      first &&
      first.getLastRow() === 0 &&
      first.getName() === 'Sheet1'
    ) {
      first.setName(clean);
      sheet = first;
    } else {
      sheet = spreadsheet.insertSheet(clean);
    }
  }
  if (sheet.getLastRow() === 0) {
    const headerRange = sheet.getRange(1, 1, 1, headers.length);
    headerRange.setValues([headers]);
    headerRange.setBackground('#0B1121');
    headerRange.setFontColor('#60CFFF');
    headerRange.setFontWeight('bold');
    sheet.setFrozenRows(1);
    sheet.getRange(1, 1, Math.min(sheet.getMaxRows(), 1000), headers.length).setNumberFormat('@');
  }
  return sheet;
}

function getOrCreateMasterSpreadsheet() {
  const props = PropertiesService.getScriptProperties();
  const cachedId = cacheGet('STDC_MASTER_ID') || props.getProperty('STDC_MASTER_SHEET_ID') || '';
  if (cachedId) {
    try {
      const ss = SpreadsheetApp.openById(cachedId);
      cachePut('STDC_MASTER_ID', ss.getId(), CACHE_TTL_SEC);
      return ss;
    } catch (err) {}
  }
  try {
    const it = DriveApp.getFilesByName(MASTER_TITLE);
    while (it.hasNext()) {
      const f = it.next();
      if (!f.isTrashed() && f.getMimeType() === MimeType.GOOGLE_SHEETS) {
        const ss = SpreadsheetApp.openById(f.getId());
        props.setProperty('STDC_MASTER_SHEET_ID', ss.getId());
        cachePut('STDC_MASTER_ID', ss.getId(), CACHE_TTL_SEC);
        return ss;
      }
    }
  } catch (err) {}
  const created = SpreadsheetApp.create(MASTER_TITLE);
  ensureSheetWithHeaders(created, MASTER_INDEX_TAB, MASTER_HEADERS);
  ensureSheetWithHeaders(created, LOG_SHEET_NAME, LOG_HEADERS);
  props.setProperty('STDC_MASTER_SHEET_ID', created.getId());
  cachePut('STDC_MASTER_ID', created.getId(), CACHE_TTL_SEC);
  return created;
}

function upsertMasterUserRecord(record) {
  try {
    const masterSs = getOrCreateMasterSpreadsheet();
    const indexSheet = ensureSheetWithHeaders(masterSs, MASTER_INDEX_TAB, MASTER_HEADERS);
    const uid = String(record.userId || '').trim();
    if (!uid) return '';
    const lastRow = indexSheet.getLastRow();
    let rowIdx = -1;
    let existingCreatedAt = new Date().toISOString();

    if (lastRow > 1) {
      const found = indexSheet
        .getRange(2, 1, lastRow - 1, 1)
        .createTextFinder(uid)
        .matchEntireCell(true)
        .findNext();
      if (found) {
        rowIdx = found.getRow();
        existingCreatedAt = String(indexSheet.getRange(rowIdx, 10).getValue() || existingCreatedAt);
      }
    }

    const nowIso = new Date().toISOString();
    const row = [
      uid,
      neutralizeCell(String(record.email || '').slice(0, 160)),
      neutralizeCell(String(record.displayName || '').slice(0, 120)),
      String(record.spreadsheetId || '').slice(0, 128),
      safeHttpsUrl(record.spreadsheetUrl).slice(0, 300),
      String(record.driveBackupId || '').slice(0, 128),
      Math.max(0, Number(record.snippetCount) || 0),
      Math.max(0, Number(record.storageBytes) || 0),
      nowIso,
      existingCreatedAt,
    ];

    if (rowIdx > 0) {
      indexSheet.getRange(rowIdx, 1, 1, MASTER_HEADERS.length).setValues([row]);
    } else {
      indexSheet.appendRow(row);
    }
    return masterSs.getId();
  } catch (err) {
    return '';
  }
}

function listMasterUsers(offset, limit, search) {
  const masterSs = getOrCreateMasterSpreadsheet();
  const indexSheet = ensureSheetWithHeaders(masterSs, MASTER_INDEX_TAB, MASTER_HEADERS);
  const lastRow = indexSheet.getLastRow();
  const users = [];
  let totalSnippets = 0;
  let totalBytes = 0;
  const q = String(search || '').trim().toLowerCase();

  if (lastRow > 1) {
    const vals = indexSheet.getRange(2, 1, lastRow - 1, MASTER_HEADERS.length).getValues();
    for (let i = 0; i < vals.length; i++) {
      const r = vals[i];
      const uid = String(r[0] || '').trim();
      if (!uid) continue;
      const email = restoreCell(r[1]);
      const displayName = restoreCell(r[2]);
      const snippetCount = Math.max(0, Number(r[6]) || 0);
      const storageBytes = Math.max(0, Number(r[7]) || 0);
      totalSnippets += snippetCount;
      totalBytes += storageBytes;
      if (q && uid.toLowerCase().indexOf(q) === -1 && email.toLowerCase().indexOf(q) === -1 && displayName.toLowerCase().indexOf(q) === -1) {
        continue;
      }
      users.push({
        userId: uid,
        email: email,
        displayName: displayName,
        spreadsheetId: String(r[3] || ''),
        spreadsheetUrl: safeHttpsUrl(r[4]),
        driveBackupId: String(r[5] || ''),
        snippetCount: snippetCount,
        storageBytes: storageBytes,
        lastSyncAt: String(r[8] || ''),
        createdAt: String(r[9] || ''),
      });
    }
  }

  users.sort(function (a, b) {
    return (Date.parse(b.lastSyncAt) || 0) - (Date.parse(a.lastSyncAt) || 0);
  });

  const safeOffset = Math.max(0, Number(offset) || 0);
  const safeLimit = Math.min(100, Math.max(1, Number(limit) || 25));
  return {
    masterSpreadsheetId: masterSs.getId(),
    masterSpreadsheetUrl: masterSs.getUrl(),
    totalUsers: Math.max(0, lastRow - 1),
    matchedUsers: users.length,
    totalSnippets: totalSnippets,
    totalBytes: totalBytes,
    users: users.slice(safeOffset, safeOffset + safeLimit),
    offset: safeOffset,
    limit: safeLimit,
  };
}

function upsertDriveBackup(userId, snippets) {
  try {
    const fileName = driveBackupFileName(userId);
    const payload = JSON.stringify(Array.isArray(snippets) ? snippets : []);
    const cachedFid = cacheGet('STDC_BAK_' + userId.slice(0, 48));
    if (cachedFid) {
      try {
        const cf = DriveApp.getFileById(cachedFid);
        if (!cf.isTrashed()) {
          cf.setContent(payload);
          return cf.getId();
        }
      } catch (err) {}
    }
    const iter = DriveApp.getFilesByName(fileName);
    while (iter.hasNext()) {
      const f = iter.next();
      if (!f.isTrashed()) {
        f.setContent(payload);
        cachePut('STDC_BAK_' + userId.slice(0, 48), f.getId(), CACHE_TTL_SEC);
        return f.getId();
      }
    }
    const created = DriveApp.createFile(fileName, payload, MimeType.PLAIN_TEXT);
    cachePut('STDC_BAK_' + userId.slice(0, 48), created.getId(), CACHE_TTL_SEC);
    return created.getId();
  } catch (err) {
    return '';
  }
}

function readDriveBackup(userId) {
  try {
    const cachedFid = cacheGet('STDC_BAK_' + userId.slice(0, 48));
    if (cachedFid) {
      try {
        const cf = DriveApp.getFileById(cachedFid);
        if (!cf.isTrashed()) {
          const parsed = JSON.parse(cf.getBlob().getDataAsString() || '[]');
          return Array.isArray(parsed) ? parsed : [];
        }
      } catch (err) {}
    }
    const iter = DriveApp.getFilesByName(driveBackupFileName(userId));
    while (iter.hasNext()) {
      const f = iter.next();
      if (!f.isTrashed()) {
        cachePut('STDC_BAK_' + userId.slice(0, 48), f.getId(), CACHE_TTL_SEC);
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
  } catch (err) {}
  return files;
}

function findExistingSpreadsheetForUser(userId, preferredId) {
  const props = PropertiesService.getScriptProperties();
  const cKey = 'STDC_SS_' + userId.slice(0, 48);
  const candidates = [preferredId, cacheGet(cKey), props.getProperty(userPropKey(userId)) || ''].filter(Boolean);

  for (let i = 0; i < candidates.length; i++) {
    try {
      const ss = SpreadsheetApp.openById(candidates[i]);
      props.setProperty(userPropKey(userId), ss.getId());
      cachePut(cKey, ss.getId(), CACHE_TTL_SEC);
      return { spreadsheet: ss, created: false, matchedExisting: true };
    } catch (err) {}
  }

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
          cachePut(cKey, ss.getId(), CACHE_TTL_SEC);
          return { spreadsheet: ss, created: false, matchedExisting: true };
        }
      }
    }
  } catch (err) {}

  return { spreadsheet: null, created: false, matchedExisting: false };
}

function getOrCreateSpreadsheetForUser(userId, preferredId, customTitle) {
  if (!customTitle) {
    const found = findExistingSpreadsheetForUser(userId, preferredId);
    if (found.spreadsheet) return found;
  }
  const title = String(customTitle || (SPREADSHEET_TITLE + ' - ' + userId.slice(0, 16))).trim().slice(0, 120);
  const created = SpreadsheetApp.create(title);
  PropertiesService.getScriptProperties().setProperty(userPropKey(userId), created.getId());
  cachePut('STDC_SS_' + userId.slice(0, 48), created.getId(), CACHE_TTL_SEC);
  return { spreadsheet: created, created: true, matchedExisting: false };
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
  const lang = String(row[3] || '').toLowerCase();
  return {
    id: String(row[0] || ''),
    userId: String(row[1] || ''),
    title: restoreCell(row[2]),
    language: ALLOWED_LANGUAGES.indexOf(lang) >= 0 ? lang : 'javascript',
    code: restoreCell(row[4]),
    sizeBytes: Number(row[5]) || 0,
    syncVersion: Math.max(1, Number(row[6]) || 1),
    updatedAt: String(row[7] || ''),
    createdAt: String(row[8] || ''),
  };
}

function collectUserSnippets(sheet, userId, search, offset, limit) {
  const lastRow = sheet.getLastRow();
  if (lastRow <= 1) return { items: [], total: 0, totalBytes: 0 };
  const values = sheet.getRange(2, 1, lastRow - 1, HEADERS.length).getValues();
  const q = String(search || '').trim().toLowerCase();
  const all = [];
  let totalBytes = 0;
  for (let i = 0; i < values.length; i++) {
    const row = values[i];
    const rowId = String(row[0] || '').trim();
    if (!rowId) continue;
    const rowOwner = String(row[1] || '').trim();
    if (rowOwner !== userId && rowOwner !== '') continue;
    const sn = rowToSnippet(row);
    totalBytes += sn.sizeBytes || sn.code.length;
    if (q && sn.title.toLowerCase().indexOf(q) === -1 && sn.language.toLowerCase().indexOf(q) === -1) {
      continue;
    }
    all.push(sn);
  }
  const hasPaging = limit !== undefined && limit !== null;
  if (!hasPaging) return { items: all, total: all.length, totalBytes: totalBytes };
  const safeOff = Math.max(0, Number(offset) || 0);
  const safeLim = Math.min(200, Math.max(1, Number(limit) || 50));
  return { items: all.slice(safeOff, safeOff + safeLim), total: all.length, totalBytes: totalBytes };
}

function doGet(e) {
  try {
    const action = String((e && e.parameter && e.parameter.action) || 'health');
    if (action === 'health') {
      return jsonResponse({
        ok: true,
        service: 'STDC Sharded Backend & Master Admin DB',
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
  let body;
  try {
    body = JSON.parse((e && e.postData && e.postData.contents) || '{}');
  } catch (parseErr) {
    return jsonResponse({ ok: false, error: 'Payload JSON tidak valid.' });
  }

  const action = String(body.action || '').trim();
  const isAdminAction = action.indexOf('admin_') === 0;
  const auth = verifyRequestIdentity(body, isAdminAction);
  if (!auth.ok) {
    return jsonResponse({ ok: false, code: 'UNAUTHORIZED', error: auth.error });
  }
  if (isAdminAction && !auth.isAdmin) {
    return jsonResponse({
      ok: false,
      code: 'FORBIDDEN',
      error: 'Akses ditolak: hanya akun Admin (' + getAdminEmail() + ') yang diizinkan.',
    });
  }

  const lock = LockService.getScriptLock();
  try {
    lock.waitLock(LOCK_TIMEOUT_MS);
  } catch (lockErr) {
    return jsonResponse({
      ok: false,
      code: 'RATE_LIMITED',
      error: 'Server sedang sibuk, coba ulang beberapa detik lagi.',
    });
  }

  try {
    // ── ADMIN MASTER DATABASE ACTIONS (Server-Verified Admin Only) ──
    if (action === 'admin_init_master') {
      const masterSs = getOrCreateMasterSpreadsheet();
      const summary = listMasterUsers(0, 25, '');
      return jsonResponse({
        ok: true,
        version: APP_VERSION,
        isAdmin: true,
        message: 'Master Admin Database aktif & siap menampung direktori pengguna.',
        ...summary,
      });
    }

    if (action === 'admin_list_users') {
      const summary = listMasterUsers(body.offset, body.limit, body.q);
      return jsonResponse({ ok: true, version: APP_VERSION, isAdmin: true, ...summary });
    }

    if (action === 'admin_get_user_data') {
      const targetUserId = String(body.targetUserId || '').trim();
      if (!targetUserId) return jsonResponse({ ok: false, error: 'targetUserId wajib diisi.' });
      const found = findExistingSpreadsheetForUser(targetUserId, String(body.targetSpreadsheetId || '').trim());
      if (found.spreadsheet) {
        const tSheet = ensureSheetWithHeaders(found.spreadsheet, DEFAULT_SHEET_NAME, HEADERS);
        const res = collectUserSnippets(tSheet, targetUserId, body.q, body.offset || 0, body.limit || 50);
        return jsonResponse({
          ok: true,
          targetUserId: targetUserId,
          spreadsheetId: found.spreadsheet.getId(),
          spreadsheetUrl: found.spreadsheet.getUrl(),
          total: res.total,
          totalBytes: res.totalBytes,
          snippets: res.items,
        });
      }
      const backup = readDriveBackup(targetUserId);
      const safeOff = Math.max(0, Number(body.offset) || 0);
      const safeLim = Math.min(200, Math.max(1, Number(body.limit) || 50));
      return jsonResponse({
        ok: true,
        targetUserId: targetUserId,
        spreadsheetId: '',
        spreadsheetUrl: '',
        total: backup.length,
        totalBytes: backup.reduce(function (a, b) { return a + (Number(b.sizeBytes) || String(b.code || '').length); }, 0),
        snippets: backup.slice(safeOff, safeOff + safeLim),
      });
    }

    const userId = auth.userId;
    const sheetName = nameOrDefault(body.sheetName);

    if (action === 'list_drive') {
      return jsonResponse({
        ok: true,
        version: APP_VERSION,
        isAdmin: auth.isAdmin,
        driveFiles: listDriveSpreadsheetsAndFiles(),
      });
    }

    if (action === 'register_user_shard') {
      const masterId = upsertMasterUserRecord({
        userId: userId,
        email: auth.email,
        displayName: auth.name,
        spreadsheetId: body.spreadsheetId || '',
        spreadsheetUrl: body.spreadsheetUrl || '',
        driveBackupId: body.driveBackupId || '',
        snippetCount: body.snippetCount || 0,
        storageBytes: body.storageBytes || 0,
      });
      return jsonResponse({ ok: true, masterRegistered: Boolean(masterId), isAdmin: auth.isAdmin });
    }

    // ── PER-USER SHARD ACTIONS ──
    const preferredId = String(body.spreadsheetId || '').trim();
    const customTitle = action === 'create_spreadsheet'
      ? String(body.title || (SPREADSHEET_TITLE + ' - ' + (auth.email ? auth.email.split('@')[0] : userId.slice(0, 12)))).trim()
      : '';
    const resolved = getOrCreateSpreadsheetForUser(userId, preferredId, customTitle);
    const spreadsheet = resolved.spreadsheet;
    const sheet = ensureSheetWithHeaders(spreadsheet, sheetName, HEADERS);

    if (action === 'init_sheet' || action === 'auto_discover_and_init' || action === 'create_spreadsheet') {
      const sheetRes = collectUserSnippets(sheet, userId, '', 0, 5000);
      const backupSnippets = readDriveBackup(userId);
      const mergedMap = {};
      sheetRes.items.forEach(function (s) { mergedMap[s.id] = s; });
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
      const totalBytes = snippets.reduce(function (acc, s) { return acc + (Number(s.sizeBytes) || String(s.code || '').length); }, 0);
      upsertMasterUserRecord({
        userId: userId,
        email: auth.email,
        displayName: auth.name,
        spreadsheetId: spreadsheet.getId(),
        spreadsheetUrl: spreadsheet.getUrl(),
        snippetCount: snippets.length,
        storageBytes: totalBytes,
      });
      const msg = resolved.created
        ? 'Spreadsheet shard baru dibuat & terdaftar di Master Admin.'
        : 'Spreadsheet shard terhubung otomatis (' + snippets.length + ' snippet permanen).';
      appendSyncLog(spreadsheet, userId, 'SHEET_INIT', 'SUCCESS', msg);
      return jsonResponse({
        ok: true,
        version: APP_VERSION,
        isAdmin: auth.isAdmin,
        created: resolved.created,
        matchedExisting: resolved.matchedExisting,
        spreadsheetId: spreadsheet.getId(),
        spreadsheetUrl: spreadsheet.getUrl(),
        sheetName: sheet.getName(),
        rowCount: snippets.length,
        snippets: snippets,
        driveFiles: listDriveSpreadsheetsAndFiles(),
        message: msg,
      });
    }

    if (action === 'list') {
      const res = collectUserSnippets(sheet, userId, body.q, body.offset, body.limit);
      return jsonResponse({
        ok: true,
        isAdmin: auth.isAdmin,
        spreadsheetId: spreadsheet.getId(),
        spreadsheetUrl: spreadsheet.getUrl(),
        sheetName: sheet.getName(),
        snippets: res.items,
        rowCount: res.total,
        totalBytes: res.totalBytes,
      });
    }

    if (action === 'upsert') {
      const item = body.snippet;
      if (!item || !item.id || !item.title || !item.code) {
        return jsonResponse({ ok: false, error: 'Payload snippet tidak lengkap.' });
      }
      const id = String(item.id).trim();
      const langRaw = String(item.language || '').toLowerCase();
      const lang = ALLOWED_LANGUAGES.indexOf(langRaw) >= 0 ? langRaw : 'javascript';
      const nowIso = new Date().toISOString();
      const lastRow = sheet.getLastRow();
      let foundRow = -1;
      let prevCreated = String(item.createdAt || nowIso);

      if (lastRow > 1) {
        const match = sheet.getRange(2, 1, lastRow - 1, 1).createTextFinder(id).matchEntireCell(true).findNext();
        if (match) {
          const rIdx = match.getRow();
          const rowOwner = String(sheet.getRange(rIdx, 2).getValue() || '').trim();
          if (rowOwner === userId || rowOwner === '') {
            foundRow = rIdx;
            prevCreated = String(sheet.getRange(rIdx, 9).getValue() || prevCreated);
          }
        }
      }

      const rowData = [
        id,
        userId,
        neutralizeCell(String(item.title).slice(0, 160)),
        lang,
        neutralizeCell(String(item.code).slice(0, MAX_CELL_CHARS)),
        Number(item.sizeBytes) || String(item.code).length,
        Math.max(1, Number(item.syncVersion) || 1),
        String(item.updatedAt || nowIso),
        prevCreated,
      ];

      if (foundRow > 0) {
        sheet.getRange(foundRow, 1, 1, HEADERS.length).setValues([rowData]);
      } else {
        sheet.appendRow(rowData);
      }

      const countNow = Math.max(0, sheet.getLastRow() - 1);
      upsertMasterUserRecord({
        userId: userId,
        email: auth.email,
        displayName: auth.name,
        spreadsheetId: spreadsheet.getId(),
        spreadsheetUrl: spreadsheet.getUrl(),
        snippetCount: countNow,
        storageBytes: Number(body.totalBytes) || Number(item.sizeBytes) || 0,
      });
      appendSyncLog(spreadsheet, userId, 'SHEET_SYNC_PUSH', 'SUCCESS', 'Upsert ' + id);
      return jsonResponse({
        ok: true,
        isAdmin: auth.isAdmin,
        spreadsheetId: spreadsheet.getId(),
        spreadsheetUrl: spreadsheet.getUrl(),
        sheetName: sheet.getName(),
        id: id,
      });
    }

    if (action === 'delete') {
      const targetId = String(body.snippetId || '').trim();
      if (!targetId) return jsonResponse({ ok: false, error: 'snippetId wajib diisi.' });
      const lastRow = sheet.getLastRow();
      let deleted = false;
      if (lastRow > 1) {
        const matches = sheet.getRange(2, 1, lastRow - 1, 1).createTextFinder(targetId).matchEntireCell(true).findAll();
        matches
          .map(function (c) { return c.getRow(); })
          .sort(function (a, b) { return b - a; })
          .forEach(function (rIdx) {
            const owner = String(sheet.getRange(rIdx, 2).getValue() || '').trim();
            if (owner === userId || owner === '') {
              sheet.deleteRow(rIdx);
              deleted = true;
            }
          });
      }
      const resNow = collectUserSnippets(sheet, userId);
      const bakId = upsertDriveBackup(userId, resNow.items);
      upsertMasterUserRecord({
        userId: userId,
        email: auth.email,
        displayName: auth.name,
        spreadsheetId: spreadsheet.getId(),
        spreadsheetUrl: spreadsheet.getUrl(),
        driveBackupId: bakId,
        snippetCount: resNow.total,
        storageBytes: resNow.totalBytes,
      });
      appendSyncLog(spreadsheet, userId, 'SHEET_MANUAL_DELETE', 'WARNING', 'Hapus manual ' + targetId);
      return jsonResponse({ ok: true, deleted: deleted, id: targetId });
    }

    if (action === 'bulk_sync' || action === 'sync_backup') {
      const items = Array.isArray(body.snippets) ? body.snippets : [];
      const lastRow = sheet.getLastRow();
      const retainedRows = [];
      const userMap = {};

      if (lastRow > 1) {
        const values = sheet.getRange(2, 1, lastRow - 1, HEADERS.length).getValues();
        for (let i = 0; i < values.length; i++) {
          const row = values[i];
          const rowId = String(row[0] || '').trim();
          if (!rowId) continue;
          const rowOwner = String(row[1] || '').trim();
          if (rowOwner === userId || rowOwner === '') userMap[rowId] = row;
          else retainedRows.push(row);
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
        if (existingRow && (inVer < prevVer || (inVer === prevVer && inUpd < prevUpd))) return;

        const langRaw = String(item.language || '').toLowerCase();
        const lang = ALLOWED_LANGUAGES.indexOf(langRaw) >= 0 ? langRaw : 'javascript';
        userMap[id] = [
          id,
          userId,
          neutralizeCell(String(item.title).slice(0, 160)),
          lang,
          neutralizeCell(String(item.code).slice(0, MAX_CELL_CHARS)),
          Number(item.sizeBytes) || String(item.code).length,
          inVer,
          String(item.updatedAt || nowIso),
          existingRow ? String(existingRow[8] || nowIso) : String(item.createdAt || nowIso),
        ];
      });

      const mergedUserRows = Object.keys(userMap).map(function (k) { return userMap[k]; });
      const finalRows = retainedRows.concat(mergedUserRows);
      if (finalRows.length > 0) {
        sheet.getRange(2, 1, finalRows.length, HEADERS.length).setValues(finalRows);
      }

      const mergedSnippets = mergedUserRows.map(rowToSnippet);
      const totalBytes = mergedSnippets.reduce(function (a, s) { return a + (Number(s.sizeBytes) || s.code.length); }, 0);
      const bakId = upsertDriveBackup(userId, mergedSnippets);
      upsertMasterUserRecord({
        userId: userId,
        email: auth.email,
        displayName: auth.name,
        spreadsheetId: spreadsheet.getId(),
        spreadsheetUrl: spreadsheet.getUrl(),
        driveBackupId: bakId,
        snippetCount: mergedSnippets.length,
        storageBytes: totalBytes,
      });

      appendSyncLog(spreadsheet, userId, 'SHEET_SYNC_PUSH', 'SUCCESS', 'Merge permanen ' + items.length + ' snippet (total: ' + mergedUserRows.length + ')');
      return jsonResponse({
        ok: true,
        isAdmin: auth.isAdmin,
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
