# STAR POS Enterprise Installation Guide

## Overview

Three separate APKs are built, each installable independently:

| APK Artifact | Package | Purpose |
|--------------|---------|---------|
| `STAR-POS-SUPERADMIN-APK` | `com.starpos.superadmin` | Platform control - Super Admin only |
| `STAR-POS-BUSINESS-APK` | `com.starpos.enterprise` | Shop/business management |
| `STAR-POS-EMPLOYEE-APK` | `com.starpos.employee` | Employee task execution |

## 1. Android Apps (via GitHub Actions)

Every push to `main` builds three signed release APKs:

1. GitHub → Actions → **STAR POS Android Build** → latest run.
2. Download the needed artifact(s):
   - **STAR-POS-SUPERADMIN-APK** → for the platform owner
   - **STAR-POS-BUSINESS-APK** → for shop/business owners
   - **STAR-POS-EMPLOYEE-APK** → for employees
3. Install on the device (allow install from this source).

Required repository secrets: `STARPOS_KEYSTORE_BASE64`,
`STARPOS_KEYSTORE_PASSWORD`.

### Locally

```bash
cd android-app
# needs Android SDK + JDK 17, Gradle 8.13
export STARPOS_KEYSTORE_PASSWORD=...
gradle assembleSuperadminRelease assembleBusinessRelease assembleEmployeeRelease
```

APK outputs:
- `android-app/app/build/outputs/apk/superadmin/release/`
- `android-app/app/build/outputs/apk/business/release/`
- `android-app/app/build/outputs/apk/employee/release/`

## 2. Central Server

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

## 3. App Configuration

### App 1: Super Admin (`com.starpos.superadmin`)

1. Open the app → Super Admin Login.
2. First run: create the **Super Admin** (owner) account.
3. Super Admin dashboard:
   - **MANAGE ADMINS** → create an Admin account (business created automatically).
   - **LICENSES & DEVICES** → generate a license key, set device limits.
   - Assign license to Admin from **MANAGE ADMINS**.
4. Super Admin controls the complete platform.

### App 2: Business (`com.starpos.enterprise`)

1. Open the app → **License Activation** screen.
2. Enter the central Server URL (`https://...`) and License Key (from Super Admin).
3. License verified through central server; device registered.
4. Business Admin Login screen appears (every launch requires fresh login;
   the saved license activation is kept).
5. Admin can access only their own business:
   - Business Dashboard, Branch Management, Warehouse Management
   - Employee Management, Role Management, Permission Management
   - Product Management, Inventory Management, Billing
   - Sales History, Purchase Management, Supplier Management
   - Customer Management, Accounts and Reports
   - Backup and Restore

### App 3: Employee (`com.starpos.employee`)

1. Open the app → Employee Login.
2. Enter Username or Employee ID + Password.
3. Employee can access only authorized features:
   - Employee Dashboard, Billing (if authorized)
   - Inventory (if authorized), Sales (if authorized)
   - Reports (if authorized), Profile, Logout

## 4. Upgrade

- Installing a newer APK keeps the existing database; migrations run on
  first launch (currently version 11).
- Before upgrading, take a backup from **DATABASE BACKUP**.
- Restore accepts database versions 5–11 and upgrades them in place.

## 5. Default Data

- Database version: `11`
- Warehouse: `WH-MAIN` / Branch `BR-MAIN` created automatically.
- Every new business gets 6 default roles and a Main Branch.
