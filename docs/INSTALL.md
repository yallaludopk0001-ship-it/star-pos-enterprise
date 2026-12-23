# STAR POS Enterprise Installation Guide

## 1. Android app

### Via GitHub Actions (recommended)

Every push to `main` builds a signed release APK:

1. GitHub → Actions → **STAR POS Android Build** → latest run.
2. Download artifact **STAR-POS-RELEASE-APK**.
3. Install `app-release.apk` on the device (allow install from this source).

Required repository secrets: `STARPOS_KEYSTORE_BASE64`,
`STARPOS_KEYSTORE_PASSWORD`.

### Locally

```bash
cd android-app
# needs Android SDK + JDK 17, Gradle 8.13
export STARPOS_KEYSTORE_PASSWORD=...
gradle assembleRelease
```

APK output: `android-app/app/build/outputs/apk/release/`.

## 2. Central server

```bash
cd backend
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
uvicorn main:app --host 0.0.0.0 --port 8000
```

OpenAPI docs: `http://<host>:8000/docs`

Environment variables:

| Variable | Default | Purpose |
|---|---|---|
| `STARPOS_SERVER_DB` | `backend/starpos_server.db` | Server SQLite file |

Database schema is created automatically on startup (`backend/schema.sql`).

### First server setup (once!)

```bash
curl -X POST http://<host>:8000/api/setup \
  -H 'Content-Type: application/json' \
  -d '{"username":"owner","password":"change-me-now"}'
```

Afterwards the same endpoint returns `409`.

### Production HTTPS

Run uvicorn behind a reverse proxy, for example nginx + certbot:

```nginx
server {
    server_name pos.example.com;
    location / {
        proxy_pass http://127.0.0.1:8000;
        proxy_set_header Host $host;
        proxy_set_header X-Forwarded-For $remote_addr;
    }
}
```

```bash
sudo certbot --nginx -d pos.example.com
```

## 3. App configuration

1. Open the app → **PLATFORM ADMIN**.
2. First run: create the **Super Admin** (owner) account.
3. Super Admin dashboard:
   - **MANAGE ADMINS** → create an Admin account (business is created
     automatically with a Main Branch and default roles).
   - **LICENSES & DEVICES** → generate a license key.
   - Back in the Admin screen: tap the Admin → **Assign license**.
4. Admin logs in with their own account → **SERVER SYNC**:
   - Server URL: `https://pos.example.com`
   - Server username/password: the Admin's server account
   - **LOGIN**, then **SYNC NOW**.

## 4. Upgrade

- Installing a newer APK keeps the existing database; migrations run on
  first launch (currently version 10).
- Before upgrading, take a backup from **DATABASE BACKUP**.
- Restore accepts database versions 5–10 and upgrades them in place.

## 5. Default data

- Database version: `10`
- Warehouse: `WH-MAIN` / Branch `BR-MAIN` created automatically.
- Every new business gets 6 default roles and a Main Branch.
