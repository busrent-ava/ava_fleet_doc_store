/**
 * AVA Fleet Document Manager — Google Apps Script backend (v3)
 *
 * Setup:
 * 1. Replace DRIVE_FOLDER_ID with your Google Drive folder ID
 * 2. Set SYNC_SECRET to a long random passcode (required)
 * 3. Deploy → New deployment → Web app
 *    - Execute as: Me
 *    - Who has access: Anyone
 * 4. Paste the Web App URL + the same secret into the app Cloud Settings
 */

const DRIVE_FOLDER_ID = 'YOUR_FOLDER_ID_HERE';
const SYNC_SECRET = ''; // REQUIRED — must match Cloud Settings in the app

const TABS = {
  drivers:   ['id', 'name', 'docNumber', 'phone', 'whatsapp', 'issueDate', 'expiryDate', 'dutyStart', 'dutyStop', 'driveUrl', 'updatedAt'],
  vehicles:  ['id', 'name', 'docNumber', 'ownerId', 'ownerName', 'issueDate', 'expiryDate', 'dutyStart', 'dutyStop', 'driveUrl', 'updatedAt'],
  permits:   ['id', 'name', 'docNumber', 'issueDate', 'expiryDate', 'driveUrl', 'updatedAt'],
  suppliers: ['id', 'type', 'name', 'docNumber', 'trn', 'phone', 'accountDetails', 'location', 'expiryDate', 'vatExpiryDate', 'driveUrl', 'updatedAt']
};

function setupSheets() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  Object.keys(TABS).forEach(function (tabName) {
    let sheet = ss.getSheetByName(tabName);
    if (!sheet) {
      sheet = ss.insertSheet(tabName);
      sheet.appendRow(TABS[tabName]);
      sheet.getRange(1, 1, 1, TABS[tabName].length).setFontWeight('bold');
    }
  });
}

function readAll() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  const data = {};
  Object.keys(TABS).forEach(function (t) {
    const sheet = ss.getSheetByName(t);
    if (!sheet) {
      data[t] = [];
      return;
    }
    const values = sheet.getDataRange().getDisplayValues();
    if (values.length < 2) {
      data[t] = [];
      return;
    }
    const headers = values[0];
    data[t] = values.slice(1).map(function (row) {
      const obj = {};
      headers.forEach(function (h, i) {
        obj[h] = row[i] !== undefined && row[i] !== null ? String(row[i]) : '';
      });
      return obj;
    });
  });
  return data;
}

function doGet() {
  return jsonOut({
    status: 'ok',
    message: 'AVA Fleet Document Manager backend is running',
    version: 3,
    tabs: Object.keys(TABS)
  });
}

function doPost(e) {
  const lock = LockService.getScriptLock();
  lock.waitLock(15000);
  try {
    setupSheets();

    if (!e || !e.postData || !e.postData.contents) {
      return jsonOut({ status: 'error', message: 'Empty request body' });
    }

    const body = JSON.parse(e.postData.contents);

    if (!SYNC_SECRET || body.secret !== SYNC_SECRET) {
      return jsonOut({ status: 'error', message: 'Unauthorized: invalid or missing secret' });
    }

    const action = body.action;
    const tab = body.tab;
    const record = body.record || {};
    const fileData = body.fileData || null;

    if (action === 'pull') {
      return jsonOut({ status: 'ok', data: readAll() });
    }

    if (!tab || !TABS[tab]) {
      return jsonOut({ status: 'error', message: 'Invalid tab: ' + tab });
    }

    const ss = SpreadsheetApp.getActiveSpreadsheet();
    const sheet = ss.getSheetByName(tab);
    if (!sheet) throw new Error('Sheet missing: ' + tab);

    const headers = TABS[tab];
    const rows = sheet.getDataRange().getValues();
    const idColIndex = headers.indexOf('id');
    const existingRowIdx = rows.findIndex(function (r, idx) {
      return idx > 0 && String(r[idColIndex]) === String(record.id);
    });

    if (action === 'delete') {
      if (existingRowIdx > 0) sheet.deleteRow(existingRowIdx + 1);
      return jsonOut({ status: 'ok', action: 'deleted', id: record.id });
    }

    // Upload file to Drive if provided
    let driveUrl = record.driveUrl || '';
    if (
      fileData &&
      fileData.base64 &&
      fileData.name &&
      DRIVE_FOLDER_ID &&
      DRIVE_FOLDER_ID.indexOf('YOUR_FOLDER_ID') === -1
    ) {
      const folder = DriveApp.getFolderById(DRIVE_FOLDER_ID);
      const blob = Utilities.newBlob(
        Utilities.base64Decode(fileData.base64),
        fileData.mimeType || 'image/jpeg',
        tab + '_' + record.id + '_' + fileData.name
      );
      const file = folder.createFile(blob);
      // Anyone with the link can view (needed for "View file" button in the app)
      file.setSharing(DriveApp.Access.ANYONE_WITH_LINK, DriveApp.Permission.VIEW);
      driveUrl = file.getUrl();
    }

    // Keep previous driveUrl on update if no new file
    if (!driveUrl && existingRowIdx > 0) {
      const driveCol = headers.indexOf('driveUrl');
      if (driveCol >= 0) driveUrl = String(rows[existingRowIdx][driveCol] || '');
    }

    record.driveUrl = driveUrl;
    record.updatedAt = new Date().toISOString();

    const rowData = headers.map(function (h) {
      return record[h] !== undefined && record[h] !== null ? record[h] : '';
    });

    if (existingRowIdx > 0) {
      sheet.getRange(existingRowIdx + 1, 1, 1, headers.length).setNumberFormat('@').setValues([rowData]);
    } else {
      const nextRow = Math.max(sheet.getLastRow() + 1, 2);
      sheet.getRange(nextRow, 1, 1, headers.length).setNumberFormat('@').setValues([rowData]);
    }

    return jsonOut({ status: 'ok', action: 'saved', id: record.id, driveUrl: driveUrl });
  } catch (err) {
    return jsonOut({ status: 'error', message: String(err.message || err) });
  } finally {
    lock.releaseLock();
  }
}

function jsonOut(obj) {
  return ContentService
    .createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
