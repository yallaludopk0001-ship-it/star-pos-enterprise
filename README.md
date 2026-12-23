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
