# STAR POS Enterprise Testing Report

## Automated Tests (run in this repository)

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
- Three flavor source sets (superadmin/business/employee) compile
  successfully.

## Not Tested Here (Honest Limits)

This environment has no Android device/emulator, so UI flows could not be
executed on-device. The GitHub Actions release build compiles and signs
all three APKs; behavior below should be checked manually on a phone.

## Manual Test Checklist (Device)

### App 1: Super Admin
- [ ] First launch → create Super Admin account.
- [ ] Login as Super Admin (every launch).
- [ ] Create Admin account → business auto-created.
- [ ] Generate license key → assign to Admin.
- [ ] Set license expiry and device limits.
- [ ] Block/revoke device.
- [ ] View all businesses, branches, employees.
- [ ] Platform reports and activity logs.
- [ ] Suspend/reactivate Admin.

### App 2: Business
- [ ] First launch → License Activation screen.
- [ ] Enter license key → verified through server.
- [ ] Device registered.
- [ ] Admin login (every launch, no session restore).
- [ ] Forgot Password flow.
- [ ] Business Dashboard, Branch Management, Warehouse Management.
- [ ] Employee Management, Role Management, Permission Management.
- [ ] Product Management (auto codes, barcode, pack size).
- [ ] Inventory Management (adjustments, alerts, valuation).
- [ ] Billing / New Sale.
- [ ] Sales History, Purchase Management.
- [ ] Supplier Management, Customer Management.
- [ ] Accounts and Reports.
- [ ] Backup and Restore.
- [ ] Data isolation: Admin cannot see another Admin's business.

### App 3: Employee
- [ ] Employee login (Username or Employee ID + Password).
- [ ] Employee Dashboard with permission-gated actions.
- [ ] Billing (if authorized), Inventory view (if authorized).
- [ ] Sales history (if authorized).
- [ ] Reports (if authorized).
- [ ] Profile, Logout.
- [ ] Cannot access unauthorized features.

### Cross-App Tests
- [ ] License expiry blocks Admin login.
- [ ] License revocation blocks access.
- [ ] Device limit prevents additional device registration.
- [ ] Multiple businesses on same server: isolation maintained.
- [ ] Multiple branches per business: correct data attribution.
- [ ] Offline operations: POS works without internet, sync when online.
- [ ] Data synchronization: push/pull between device and server.
- [ ] Existing POS features still work after migration.
