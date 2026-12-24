# STAR POS Enterprise Database Schema

Two SQLite databases, no table duplication between them:

1. **Local app database** (`star_pos.db`) - full POS + administration.
2. **Central server database** (`starpos_server.db`) - platform API only
   (DDL: `backend/schema.sql`).

## Local app database (version 12)

### Existing POS tables (unchanged)
`products`, `product_code_counter`, `sales`, `sale_items`,
`bill_counter`, `suppliers`, `purchases`, `purchase_items`,
`purchase_counter`, `customers`, `customer_transactions`,
`branches`, `warehouses`, `warehouse_stock`, `stock_transfers`,
`stock_movements`.

### Reused tables (extended, never duplicated)
- `branches` (from Branch & Warehouse) + `business_id`.
- `sales` / `purchases` + `business_id`, `branch_id` (attribution only).

### Platform tables (new in v10)
| Table | Purpose |
|---|---|
| `super_admin` | Exactly one owner row (`CHECK(id = 1)`) |
| `admins` | Admin accounts, status, license, expiry, permissions |
| `businesses` | One per Admin |
| `users` | Employees (business + branch scoped) |
| `roles` | Per-business roles (6 defaults + custom) |
| `permissions` | Global permission catalog (20 codes) |
| `role_permissions` | Role → permission |
| `user_roles` | Employee → role |
| `licenses` | Keys, status, expiry, device limit |
| `registered_devices` | Device binding (hashed device id) |
| `activity_logs` | Security/business audit trail |
| `sessions` | Hashed session tokens with expiry |
| `login_attempts` | Every login attempt |
| `platform_settings` | Global settings (license enforcement, server URL) |
| `sync_outbox` | Offline sync queue |

## Migrations

| From | To | Change |
|---|---|---|
| 7 | 8 | Branch & Warehouse tables |
| 8 | 9 | `stock_movements` + indexes + opening balances |
| 9 | 10 | Platform tables, `business_id`/`branch_id` columns, permission seed |

Migrations are additive (`CREATE TABLE IF NOT EXISTS`,
`ALTER TABLE ... ADD COLUMN` after `PRAGMA table_info` check).
Existing rows are never updated or deleted.

## Server database

Same core tables (`super_admin`, `admins`, `businesses`, `branches`,
`users`, `roles`, `permissions`, `role_permissions`, `user_roles`,
`licenses`, `registered_devices`, `activity_logs`, `sessions`,
`login_attempts`, `platform_settings`) plus `sync_records`.
See `backend/schema.sql`.
