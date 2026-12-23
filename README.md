# star-pos-enterprise
Enterprise POS and Smart Distribution System

## Modules

- Billing / New Sale
- Products & Inventory
- Sales History
- Purchase Management
- Customers & Suppliers
- Accounts & Reports
- Database Backup (local + Google Drive)
- **Branch & Warehouse**
  - Manage branches and warehouses
  - View stock per warehouse
  - Transfer stock between warehouses (with transfer history)
  - Total product stock stays synced: new stock/purchases go to the default
    warehouse, sales deduct from warehouses, product edits adjust the default
    warehouse automatically.
  - New database version: `8` (existing installs are migrated on first launch).
- **Inventory Management**
  - Real-time stock tracking on the products table (`quantity REAL`).
  - Automatic stock deduction after sales and addition after purchases.
  - Low-stock and out-of-stock alerts with red/amber highlighting.
  - Stock adjustment with a required reason (count correction, damage,
    expiry, theft, supplier return, customer return, samples, data
    correction, other) and optional note.
  - Complete stock movement history (`stock_movements`): opening, sale,
    purchase, adjustment, edit and delete records with before/after
    quantity and reference numbers.
  - Inventory valuation (cost value, retail value, potential profit) and
    per-category breakdown.
  - Stock report by period (today / 7 days / 30 days / all time).
  - Barcode-based product identification (search by name, SKU or barcode).
  - Decimal quantities supported in stock, adjustments, transfers and
    valuation (billing line quantities remain whole units for
    backward compatibility).
  - Pack-size management (`pack_size`, editable per product).
  - New database version: `9` (existing installs are migrated on first
    launch; opening balances are seeded without touching existing data).
- **Platform Administration (Super Admin / Multi-Admin)**
  - One Super Admin (owner), enforced by the database. First-run setup.
  - Admin accounts: create, edit, activate, suspend, deactivate, reset
    password, assign licenses, set expiry dates, manage permissions,
    view activities.
  - Admin panel: own business only - branches, employees, roles,
    permissions, business reports, license info.
  - Employee roles: Manager, Cashier, Accountant, Inventory Manager,
    Salesperson + custom roles. Permission-gated POS access.
  - Licenses and device registration with expiry/suspension/revocation
    and device limits.
  - Security: PBKDF2 password hashing, hashed session tokens, 5-attempt
    lockout, RBAC, business data isolation, activity logs.
  - Central server API (FastAPI) in `backend/` with authentication,
    admin/user/license/device/permission endpoints and sync.
  - New database version: `10`.
  - Documentation: [docs/API.md](docs/API.md),
    [docs/SECURITY.md](docs/SECURITY.md),
    [docs/INSTALL.md](docs/INSTALL.md),
    [docs/TESTING.md](docs/TESTING.md),
    [docs/SCHEMA.md](docs/SCHEMA.md).
