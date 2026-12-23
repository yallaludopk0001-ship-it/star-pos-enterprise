# STAR POS Enterprise Testing Report

## Automated tests (run in this repository)

### Backend API (FastAPI) - 10/10 passed

```bash
cd backend
pip install -r requirements.txt pytest "httpx<0.28"
python -m pytest tests -q
```

Covered:

1. Super Admin setup (and rejection of a second one).
2. Login with wrong and correct password.
3. Super Admin dashboard counts + `/auth/me`.
4. Admin creation (business + Main Branch + default roles), duplicate username.
5. Admin login and **data isolation** (Admin 1 cannot read or edit
   Admin 2's branch → 404).
6. Default roles exist; employee creation; role assignment; employee
   permissions (Cashier can bill, cannot manage branches → 403).
7. License generation/assignment/validation; invalid key rejected;
   device registration; device limit enforced (403); device blocking.
8. Admin suspension: sessions revoked (401) and login blocked (403).
9. Sync push/pull per business; other business sees no records.
10. Authorization edge cases (no token, Admin on Super routes,
    employee on employee-management route).

### Database / SQL

- Platform schema DDL executed on real SQLite: tables, indexes,
  `business_id` migration, default-role permission counts
  (Manager 20, Cashier 4, Accountant 4, Inventory Manager 6,
  Salesperson 4, Custom 0).
- Single Super Admin enforced by `CHECK(id = 1)`.
- Business isolation query verified.
- Inventory SQL (valuation, low/out-of-stock, movement summary, barcode
  lookup, idempotent opening balances) verified on real SQLite.

### Android Java

- All new/changed Java files type-checked with `javac --release 11`
  against the Android API jar (Android SDK/Gradle are not available in
  this environment; GitHub Actions performs the real Gradle build).

## Not tested here (honest limits)

This environment has no Android device/emulator, so UI flows could not be
executed on-device. The GitHub Actions release build compiles and signs the
APK; behavior below should be checked manually on a phone.

## Manual test checklist (device)

- [ ] First launch → PLATFORM ADMIN → create Super Admin.
- [ ] Logout, login as Super Admin.
- [ ] Create Admin → dashboard counts increase.
- [ ] Assign license to Admin → Admin login shows license info.
- [ ] Suspend Admin → Admin cannot login; activate again.
- [ ] Admin login → add branch, employee, assign Cashier role.
- [ ] Employee login → only permitted POS buttons visible; billing opens;
      branch management not visible.
- [ ] Admin A and Admin B on the same device: each sees only own branches,
      employees and roles.
- [ ] Wrong password 5x → 15-minute lockout.
- [ ] Existing POS features still work: products, billing, sales history,
      purchase, supplier, reports, backup/restore.
- [ ] Server sync: configure URL → login → SYNC NOW → pending count 0.
- [ ] Offline operations: turn off internet, make a sale, sync later.
