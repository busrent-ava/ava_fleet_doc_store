# AVA Fleet Document Manager — v3 (Fixed & Complete)

Offline-first **Fleet Document Manager** PWA with OCR (images + PDF), expiry alerts, duty tracking, suppliers, and Google Sheets + Google Drive auto-sync.

## What was fixed in v3 (vs v2)

- **Expiry status logic** — clear buckets: Expired / ≤30 days / ≤90 days / Valid (filters match labels)
- **Sync queue** — only sends `action`, `tab`, `record`, `fileData` to the server; continues safely on individual failures
- **Google Drive sharing** — uploaded files are set to “anyone with the link can view” so “View file” works
- **Secret required** — Cloud Settings refuses to save a URL without a secret; Apps Script rejects empty secret
- **Object URL leak** — CSV/JSON downloads revoke blob URLs
- **IndexedDB** — isolated to `ava_files_v3` (no clash with older installs)
- **Local storage keys** — bumped to v3 so old sample/queue data does not interfere
- **Service worker** — cache `ava-fleet-docs-v3`, safer CORS handling for CDN libraries
- **Apps Script** — `doGet` health check, safer empty-sheet handling, explicit text formatting
- **Duty toggle** on both Drivers and Vehicles
- **UI** — KPI cards, empty states, WhatsApp links with `rel="noopener"`

## Included files

| File | Purpose |
|------|---------|
| `index.html` | Full app |
| `manifest.json` | PWA manifest + icons |
| `sw.js` | Offline service worker |
| `icon-192.png` / `icon-512.png` | Install icons |
| `netlify.toml` | Netlify headers |
| `google-apps-script/Code.gs` | Sheets + Drive backend |

## Deploy the frontend (Netlify — recommended)

### Option A — Drag & drop (≈30 seconds)

1. Unzip this folder.
2. Open [app.netlify.com/drop](https://app.netlify.com/drop).
3. Drag the **entire unzipped folder** onto the page.
4. Copy the HTTPS URL Netlify gives you.

### Option B — GitHub + Netlify

1. Push the contents of this folder to a new GitHub repository.
2. Netlify → **Add new site** → **Import an existing project** → GitHub.
3. Deploy (no build command; `netlify.toml` is included).

## Connect Google Sheets + Google Drive

1. **Drive**  
   Create a folder named `Fleet_Documents`. Open it and copy the **Folder ID** from the URL  
   (`https://drive.google.com/drive/folders/THIS_IS_THE_ID`).

2. **Sheet**  
   Create a Google Sheet named `Fleet_Document_Manager_DB` (any name is fine).

3. **Apps Script**  
   - Extensions → **Apps Script**  
   - Delete any default code and paste the full contents of `google-apps-script/Code.gs`  
   - Set:
     ```js
     const DRIVE_FOLDER_ID = 'paste_your_folder_id_here';
     const SYNC_SECRET = 'a-long-random-passcode-you-choose';
     ```
   - Save.

4. **Deploy Web App**  
   - Deploy → **New deployment** → Type: **Web app**  
   - Execute as: **Me**  
   - Who has access: **Anyone**  
   - Deploy → copy the **Web app URL** (`https://script.google.com/macros/s/.../exec`).

5. **In the app**  
   - Open your Netlify URL  
   - **Cloud Settings**  
   - Paste Web App URL + the **same** secret  
   - **Save & Sync Now**

## First-time offline tip

Open the app once while online and wait ~1 minute so Tesseract + PDF.js can download and cache. After that, OCR works offline.

## Local-only mode

You can use the app without Google at all. Data stays in the browser (localStorage + IndexedDB). Use **Backup JSON** regularly.

## Upgrading from v1/v2

- Deploy this v3 frontend as a **new** site or overwrite the old one.
- Redeploy Apps Script as a **new version** (or new deployment).
- Old local data uses different storage keys — use **Backup JSON** on the old app, then **Restore JSON** on v3 if you need to migrate records.
