# STAR POS Enterprise Security Documentation

## 1. Identity and roles

| Role | Scope | Created by |
|---|---|---|
| Super Admin (`SUPER_ADMIN`) | Whole platform | First-run setup only, exactly one |
| Business Admin (`BUSINESS_ADMIN`) | Own business | Super Admin |
| Employee (`EMPLOYEE`) | Own business + branch | Business Admin |

- `super_admin` is a single-row table (`id INTEGER PRIMARY KEY CHECK(id = 1)`),
  so a second Super Admin is impossible at the database level.
- Login is role-scoped by the required `app_type`: `superadmin` only checks
  `super_admin`, `business` only checks `admins`, and `employee` only checks
  `users`. Usernames are unique across all three (checked on creation).
- Missing/invalid `app_type` returns `400`; valid credentials for the wrong
  app return `403` with a clear message naming the correct app.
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
- Each session row stores the `app_type` that created it; a token whose
  principal role does not match its bound `app_type` is rejected.
- Tokens are kept in app-private `SharedPreferences`.
- Business and Employee login sessions are cleared at app launch (no
  automatic session restore); license activation is stored separately and
  remains saved.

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

| App | Package | `app_type` | Allowed Login Types |
|-----|---------|------------|---------------------|
| Super Admin | `com.starpos.superadmin` | `superadmin` | `SUPER_ADMIN` only |
| Business | `com.starpos.enterprise` | `business` | `BUSINESS_ADMIN` only |
| Employee | `com.starpos.employee` | `employee` | `EMPLOYEE` only |

- The Android client sends `app_type` with every login request.
- The server requires `app_type` and enforces the mapping above: a Super
  Admin cannot login to the Business app, a Business Admin cannot login to
  the Super Admin app, and an Employee cannot login to either admin app.
- Sessions are bound to `app_type`; Super Admin APIs require `SUPER_ADMIN`,
  and business APIs are scoped to the token's `business_id`.
- Each app has its own launcher and entry point.
- Admin sessions are NOT automatically restored: every Business app launch
  revokes the previous Admin session and requires fresh login. Employee
  sessions are also cleared on launch.
- License activation in the Business app calls `POST /api/licenses/activate`
  on the central server (key verification + device registration) before
  saving the activation in app-private SharedPreferences.

## 9. Transport

- The Android sync client only accepts `https://` server URLs
  (`http://localhost` and `http://10.0.2.2` are allowed for development only).
- The server must be deployed behind HTTPS (reverse proxy + certificate).
- Android manifests currently set `android:usesCleartextTraffic="true"` for local development testing only. For production, revert to `"false"` and use HTTPS.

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
