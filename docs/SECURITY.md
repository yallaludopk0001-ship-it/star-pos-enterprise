# STAR POS Enterprise Security Documentation

## 1. Identity and roles

| Role | Scope | Created by |
|---|---|---|
| Super Admin (owner) | Whole platform | First-run setup only, exactly one |
| Admin | Own business | Super Admin |
| Employee | Own business + branch | Admin |

- `super_admin` is a single-row table (`id INTEGER PRIMARY KEY CHECK(id = 1)`),
  so a second Super Admin is impossible at the database level.
- Login checks tables in order Super Admin → Admin → Employee; usernames are
  unique across all three (checked on creation).
- No Admin or employee can create/modify the Super Admin: only the Super Admin
  APIs can change platform settings and Admin accounts, and the setup endpoint
  refuses once the owner exists.

## 2. Password storage

- PBKDF2-HMAC-SHA256, 120,000 iterations, 16-byte random salt per account.
- Only `password_hash` + `salt` are stored; plain passwords never touch the DB.
- Verification uses constant-time comparison.
- Password reset and status changes revoke all sessions of that account.

## 3. Sessions

- 256-bit random opaque tokens (`SecureRandom`).
- The database stores only `SHA-256(token)`; a DB leak does not leak tokens.
- 12-hour expiry, explicit revoke, per-account revoke-all.
- Tokens are kept in app-private `SharedPreferences`.

## 4. Login protection

- 5 failed attempts → 15-minute lockout (`locked_until`).
- Every attempt is stored in `login_attempts` and `activity_logs`.
- Lockout applies equally to Super Admin, Admin and Employee.
- Suspended/deactivated accounts are rejected before password checking.

## 5. Authorization (RBAC)

- Permission catalog (`permissions`) and role mapping
  (`role_permissions`, `user_roles`).
- Default roles per business: Manager, Cashier, Accountant,
  Inventory Manager, Salesperson, Custom Role.
- Every protected screen re-checks the session and permission; hiding a
  button is never the only defence.
- Super Admin is the only principal with implicit full access.

## 6. Business data isolation

- Every business-scoped query filters on `business_id` taken from the
  session/token, never from user input.
- The Admin UI cannot pass another business id; the server API ignores any
  client-provided business id and uses the token's business.
- Cross-business edits return `404` (existence is not revealed).
- Employee role assignment only accepts roles of the same business.

## 7. Licenses and devices

- `STAR-XXXX-XXXX-XXXX-CCCC`; the last group is an HMAC-SHA256 checksum, so
  random keys are rejected, and the key must exist in the licenses table.
- License states: UNUSED, ACTIVE, SUSPENDED, REVOKED, EXPIRED.
- Expired/suspended/revoked licenses block Admin login.
- Devices are bound by a salted SHA-256 hash of the Android ID, never the raw ID.
- A blocked device, a device bound to another Admin, or exceeding
  `max_devices` is rejected at login.
- Optional hard enforcement (`license_enforcement`) blocks unlicensed Admins;
  it is off by default so existing installations keep working.

## 8. Three-App Security

| App | Package | Allowed Login Types |
|-----|---------|---------------------|
| Super Admin | `com.starpos.superadmin` | SUPER_ADMIN only |
| Business | `com.starpos.enterprise` | ADMIN only |
| Employee | `com.starpos.employee` | EMPLOYEE only |

- The Android client sends `app_type` with every login request.
- The server enforces app-type restrictions: a Super Admin cannot login
  to the Business app, an Admin cannot login to the Super Admin app,
  and an Employee cannot login to either.
- Each app has its own launcher and entry point; no shared activities
  between flavors except the common platform code.
- Admin sessions are NOT automatically restored: every app launch
  requires fresh login (Business and Employee apps).
- License activation is saved securely in app-private SharedPreferences.

## 9. Transport

- The Android sync client only accepts `https://` server URLs
  (`http://localhost` and `http://10.0.2.2` are allowed for development only).
- The server must be deployed behind HTTPS (reverse proxy + certificate).
- Android manifest: `android:usesCleartextTraffic="false"`.

## 9. What is NOT protected (honest limits)

- The app is a local Android app: a rooted device or a modified APK can read
  the local SQLite database. Licenses decrease abuse, they do not make a
  local app tamper-proof.
- The license checksum secret ships inside the app; it prevents typos and
  casual forgery, not a determined reverse engineer.
- `POST /api/setup` must be called once, immediately after deploying the
  server; afterwards it returns 409.
- Server secrets and the signing keystore live in GitHub Actions secrets.
- No biometric/2FA login yet; not requested.
