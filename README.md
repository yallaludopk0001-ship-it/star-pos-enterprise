# star-pos-enterprise
Enterprise POS and Smart Distribution System - Three-App Ecosystem

## Overview

STAR POS Enterprise is now a complete three-application ecosystem, all connecting
to one central FastAPI backend with a shared multi-tenant database.

| App | Package | Purpose |
|-----|---------|---------|
| **Star POS Super Admin** | `com.starpos.superadmin` | Platform control - original owner only |
| **Star POS Business** | `com.starpos.enterprise` | Shop/business management |
| **Star POS Employee** | `com.starpos.employee` | Employee task execution |

## Modules (All Apps Share Core)

- Billing / New Sale
- Products & Inventory
- Sales History
- Purchase Management
- Customers & Suppliers
- Accounts & Reports
- Database Backup (local + Google Drive)
- Branch & Warehouse Management
- Inventory Management with Stock Movements
- Platform Administration (Super Admin / Multi-Admin)
- License Management & Device Registration
- Offline-First Sync with WorkManager

## Database Version: 11

Existing installs are migrated on first launch; opening balances are seeded
without touching existing data.

## Documentation

- [docs/API.md](docs/API.md) - API documentation
- [docs/SECURITY.md](docs/SECURITY.md) - Security documentation
- [docs/INSTALL.md](docs/INSTALL.md) - Installation guide
- [docs/TESTING.md](docs/TESTING.md) - Testing report
- [docs/SCHEMA.md](docs/SCHEMA.md) - Database schema

## Build

Three APKs are built via GitHub Actions:

- `STAR-POS-SUPERADMIN-APK`
- `STAR-POS-BUSINESS-APK`
- `STAR-POS-EMPLOYEE-APK`

Required repository secrets: `STARPOS_KEYSTORE_BASE64`, `STARPOS_KEYSTORE_PASSWORD`.
