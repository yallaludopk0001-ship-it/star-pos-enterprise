# STAR POS Enterprise API Documentation

Base URL: `https://<server-host>` (FastAPI, OpenAPI docs at `/docs`)

All protected endpoints use:

```http
Authorization: Bearer <token>
```

Tokens come from `POST /api/auth/login` and expire after 12 hours.

---

## Auth

### `POST /api/setup`
Creates the single Super Admin. Only works while none exists.

```json
{"username": "owner", "password": "min6chars"}
```

`201` created · `409` Super Admin already exists.

### `POST /api/auth/login`
```json
{"username": "owner", "password": "...", "app_type": "superadmin",
 "device_id": "optional-device-id"}
```

`app_type` is **required** and must be one of `superadmin`, `business`,
`employee`. Each app can only authenticate its own role:

| `app_type` | Allowed account table | `principal_type` returned |
|---|---|---|
| `superadmin` | `super_admin` | `SUPER_ADMIN` |
| `business` | `admins` | `BUSINESS_ADMIN` |
| `employee` | `users` | `EMPLOYEE` |

`200`:
```json
{"token": "...", "session_id": 1, "principal_type": "SUPER_ADMIN",
 "principal_id": 1, "business_id": 0, "username": "owner",
 "app_type": "superadmin"}
```

`400` missing/invalid `app_type` · `401` invalid credentials ·
`403` wrong account type for this app (clear message naming the correct
app) / account suspended / license invalid · `423` account locked
(5 failed attempts → 15 minutes). Sessions are bound to the `app_type`
that created them.

### `POST /api/auth/logout`
Revokes the current session.

### `GET /api/auth/me`
Returns the current principal, business id, bound `app_type` and effective
permissions.

---

## Super Admin

All routes require a `SUPER_ADMIN` token.

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/superadmin/dashboard` | Platform counts (admins, users, businesses, branches, applications, licenses) |
| GET | `/api/superadmin/activity?limit=50` | Activity log |
| GET | `/api/superadmin/businesses` | All businesses |
| GET | `/api/superadmin/settings` | Global settings |
| PUT | `/api/superadmin/settings` | `{"license_enforcement": true}` |
| POST | `/api/superadmin/password` | `{"old_password": "...", "new_password": "..."}` |

---

## Admin Management (Super Admin)

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/admins` | Create Admin + business + Main Branch + default roles |
| GET | `/api/admins?q=` | List / search Admins |
| GET | `/api/admins/{id}` | Admin detail |
| PATCH | `/api/admins/{id}` | `{"display_name", "email", "phone"}` |
| POST | `/api/admins/{id}/status` | `{"status": "ACTIVE" \| "SUSPENDED" \| "DEACTIVATED"}` (revokes sessions) |
| POST | `/api/admins/{id}/reset-password` | `{"password": "..."}` (revokes sessions) |
| PUT | `/api/admins/{id}/permissions` | `{"permissions": ["BILLING_CREATE", ...]}` or `null` = full access |
| POST | `/api/admins/{id}/license` | `{"license_id": 1, "expiry_date": "2027-01-01"}` |
| DELETE | `/api/admins/{id}/license` | Remove license |

Create body:

```json
{
  "username": "admin1", "display_name": "Admin One",
  "email": "admin@example.com", "phone": "0300...",
  "password": "min6chars",
  "business_name": "Shop One",
  "business_address": "Street 1", "business_city": "Lahore"
}
```

---

## Licenses

| Method | Path | Auth | Purpose |
|---|---|---|---|
| POST | `/api/licenses` | Super | Generate key `{"expiry_date","max_devices","notes"}` |
| GET | `/api/licenses` | Super | List with effective status |
| POST | `/api/licenses/{id}/status` | Super | `{"status": "ACTIVE" \| "SUSPENDED" \| "REVOKED" \| "UNUSED"}` |
| POST | `/api/licenses/validate` | Any | `{"license_key", "device_id"}` → `{"valid": true, ...}` |
| POST | `/api/licenses/activate` | License key (pre-login) | Business app first-run activation: verifies key + registers/binds device `{"license_key","device_id","device_name","app_version"}` |

Key format: `STAR-XXXX-XXXX-XXXX-CCCC` where `CCCC` is an HMAC-SHA256
checksum of the first three groups.

---

## Devices

| Method | Path | Auth | Purpose |
|---|---|---|---|
| GET | `/api/devices` | Super | All registered devices |
| PATCH | `/api/devices/{row_id}/status` | Super | `{"status": "ACTIVE" \| "BLOCKED" \| "REVOKED"}` |
| POST | `/api/devices/register` | Business Admin | `{"license_key","device_id","device_name","app_version"}` |

The device limit of the license (`max_devices`) is enforced on
registration. A device bound to another Admin or blocked is rejected.

---

## Business (Admin / Employee with permission)

All data is scoped to the caller's business from the token. A client cannot
choose another business id.

| Method | Path | Permission | Purpose |
|---|---|---|---|
| GET | `/api/business/me` | any business user | Own business, branches, permissions |
| GET | `/api/business/branches` | any business user | Own branches |
| POST | `/api/business/branches` | `BRANCHES_MANAGE` | Add branch |
| PATCH | `/api/business/branches/{id}` | `BRANCHES_MANAGE` | Edit branch |
| DELETE | `/api/business/branches/{id}` | `BRANCHES_MANAGE` | Delete branch |
| GET | `/api/business/users` | `EMPLOYEES_MANAGE` | Own employees |
| POST | `/api/business/users` | `EMPLOYEES_MANAGE` | Add employee |
| PATCH | `/api/business/users/{id}` | `EMPLOYEES_MANAGE` | Edit employee |
| POST | `/api/business/users/{id}/status` | `EMPLOYEES_MANAGE` | ACTIVE / SUSPENDED / DEACTIVATED |
| POST | `/api/business/users/{id}/reset-password` | `EMPLOYEES_MANAGE` | `{"password"}` |
| PUT | `/api/business/users/{id}/roles` | `EMPLOYEES_MANAGE` | `{"role_ids": [1, 2]}` |
| GET | `/api/business/roles` | any business user | Roles with counts |
| POST | `/api/business/roles` | `ROLES_MANAGE` | Create custom role |
| PUT | `/api/business/roles/{id}/permissions` | `ROLES_MANAGE` | `{"permissions": [...]}` |
| DELETE | `/api/business/roles/{id}` | `ROLES_MANAGE` | Delete custom role |
| GET | `/api/business/report` | `REPORTS_VIEW` | Business summary |

---

## Permissions

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/permissions` | Full catalog + the caller's effective permissions |
| GET | `/api/permissions/check?code=BILLING_CREATE` | `{"allowed": true}` |

## Sync

| Method | Path | Permission | Purpose |
|---|---|---|---|
| POST | `/api/sync/push` | `SYNC_MANAGE` | `{"records": [{"entity","entity_id","operation","payload","updated_at"}]}` |
| GET | `/api/sync/pull?since=` | `SYNC_MANAGE` | Records of the caller's business only |

Server keeps the last write per `(entity, entity_id)`; older `updated_at`
is skipped. Records are always stored under the token's business.
