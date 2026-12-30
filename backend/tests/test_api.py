"""End-to-end API tests for the STAR POS platform server.

Run from the backend folder:
    python -m pytest tests -q
"""

import os
import tempfile

os.environ.setdefault("STARPOS_SERVER_DB", tempfile.mktemp(suffix=".db"))

from fastapi.testclient import TestClient  # noqa: E402

from app.database import init_db  # noqa: E402
from app.main import app  # noqa: E402

client = TestClient(app)

state = {}


def auth(token):
    return {"Authorization": "Bearer " + token}


def setup_module(module):
    init_db()


# =====================================================
# 1. SUPER ADMIN SETUP
# =====================================================

def test_01_setup_super_admin():
    response = client.post(
        "/api/setup", json={"username": "owner", "password": "owner123"}
    )
    assert response.status_code == 201, response.text

    again = client.post(
        "/api/setup", json={"username": "owner2", "password": "owner123"}
    )
    assert again.status_code == 409


# =====================================================
# 2. LOGIN
# =====================================================

def test_02_login():
    wrong = client.post(
        "/api/auth/login",
        json={"username": "owner", "password": "wrong",
              "app_type": "superadmin"},
    )
    assert wrong.status_code == 401

    ok = client.post(
        "/api/auth/login",
        json={"username": "owner", "password": "owner123",
              "app_type": "superadmin"},
    )
    assert ok.status_code == 200, ok.text
    state["super_token"] = ok.json()["token"]
    assert ok.json()["principal_type"] == "SUPER_ADMIN"
    assert ok.json()["app_type"] == "superadmin"


# =====================================================
# 3. SUPER ADMIN DASHBOARD
# =====================================================

def test_03_dashboard():
    response = client.get(
        "/api/superadmin/dashboard", headers=auth(state["super_token"])
    )
    assert response.status_code == 200
    data = response.json()
    assert data["total_admins"] == 0
    assert data["total_businesses"] == 0

    me = client.get("/api/auth/me", headers=auth(state["super_token"]))
    assert me.status_code == 200
    assert me.json()["principal_type"] == "SUPER_ADMIN"


# =====================================================
# 4. ADMIN CREATION
# =====================================================

def test_04_create_admins():
    first = client.post(
        "/api/admins",
        headers=auth(state["super_token"]),
        json={
            "username": "admin1",
            "display_name": "Admin One",
            "password": "admin123",
            "business_name": "Shop One",
            "business_city": "Lahore",
        },
    )
    assert first.status_code == 201, first.text
    state["admin1_id"] = first.json()["id"]
    state["admin1_business"] = first.json()["business_id"]
    assert first.json()["business_name"] == "Shop One"

    second = client.post(
        "/api/admins",
        headers=auth(state["super_token"]),
        json={
            "username": "admin2",
            "display_name": "Admin Two",
            "password": "admin123",
            "business_name": "Shop Two",
        },
    )
    assert second.status_code == 201, second.text
    state["admin2_id"] = second.json()["id"]

    duplicate = client.post(
        "/api/admins",
        headers=auth(state["super_token"]),
        json={
            "username": "admin1",
            "password": "admin123",
            "business_name": "Other",
        },
    )
    assert duplicate.status_code == 409

    listing = client.get(
        "/api/admins", headers=auth(state["super_token"])
    )
    assert listing.status_code == 200
    assert len(listing.json()) == 2


# =====================================================
# 5. ADMIN LOGIN + DATA ISOLATION
# =====================================================

def test_05_admin_login_and_isolation():
    login1 = client.post(
        "/api/auth/login",
        json={"username": "admin1", "password": "admin123",
              "app_type": "business"},
    )
    assert login1.status_code == 200, login1.text
    state["admin1_token"] = login1.json()["token"]
    assert login1.json()["principal_type"] == "BUSINESS_ADMIN"
    assert login1.json()["app_type"] == "business"

    login2 = client.post(
        "/api/auth/login",
        json={"username": "admin2", "password": "admin123",
              "app_type": "business"},
    )
    assert login2.status_code == 200, login2.text
    state["admin2_token"] = login2.json()["token"]

    branch1 = client.post(
        "/api/business/branches",
        headers=auth(state["admin1_token"]),
        json={"name": "Branch A1"},
    )
    assert branch1.status_code == 201, branch1.text
    state["branch1_id"] = branch1.json()["id"]

    branch2 = client.post(
        "/api/business/branches",
        headers=auth(state["admin2_token"]),
        json={"name": "Branch B1"},
    )
    assert branch2.status_code == 201
    state["branch2_id"] = branch2.json()["id"]

    list1 = client.get(
        "/api/business/branches", headers=auth(state["admin1_token"])
    ).json()
    names1 = {row["name"] for row in list1}
    assert "Branch A1" in names1 and "Branch B1" not in names1

    # Admin1 must not be able to modify Admin2's branch.
    stolen = client.patch(
        "/api/business/branches/%d" % state["branch2_id"],
        headers=auth(state["admin1_token"]),
        json={"name": "Hacked"},
    )
    assert stolen.status_code == 404


# =====================================================
# 6. EMPLOYEES, ROLES AND PERMISSIONS
# =====================================================

def test_06_employees_and_roles():
    roles = client.get(
        "/api/business/roles", headers=auth(state["admin1_token"])
    ).json()
    role_names = {role["name"] for role in roles}
    assert {"Manager", "Cashier", "Accountant",
            "Inventory Manager", "Salesperson", "Custom Role"} <= role_names

    cashier = next(r for r in roles if r["name"] == "Cashier")

    # Employee creation is intentionally locked until Super Admin unlocks it.
    unlocked = client.put(
        "/api/superadmin/admins/%d/employee-creation" % state["admin1_id"],
        headers=auth(state["super_token"]),
        json={"status": "UNLOCKED"},
    )
    assert unlocked.status_code == 200, unlocked.text
    assert unlocked.json()["unlocked"] is True

    employee = client.post(
        "/api/business/users",
        headers=auth(state["admin1_token"]),
        json={"username": "cashier1", "password": "cashier123",
              "display_name": "Cashier One"},
    )
    assert employee.status_code == 201, employee.text
    state["employee_id"] = employee.json()["id"]

    assigned = client.put(
        "/api/business/users/%d/roles" % state["employee_id"],
        headers=auth(state["admin1_token"]),
        json={"role_ids": [cashier["id"]]},
    )
    assert assigned.status_code == 200

    employee_login = client.post(
        "/api/auth/login",
        json={"username": "cashier1", "password": "cashier123",
              "app_type": "employee"},
    )
    assert employee_login.status_code == 200, employee_login.text
    state["employee_token"] = employee_login.json()["token"]
    assert employee_login.json()["principal_type"] == "EMPLOYEE"
    assert employee_login.json()["app_type"] == "employee"

    check = client.get(
        "/api/permissions/check?code=BILLING_CREATE",
        headers=auth(state["employee_token"]),
    )
    assert check.json()["allowed"] is True

    denied = client.get(
        "/api/permissions/check?code=BRANCHES_MANAGE",
        headers=auth(state["employee_token"]),
    )
    assert denied.json()["allowed"] is False

    # Cashier cannot create branches.
    forbidden = client.post(
        "/api/business/branches",
        headers=auth(state["employee_token"]),
        json={"name": "Nope"},
    )
    assert forbidden.status_code == 403


# =====================================================
# 7. LICENSES AND DEVICES
# =====================================================

def test_07_licenses_and_devices():
    created = client.post(
        "/api/licenses",
        headers=auth(state["super_token"]),
        json={"expiry_date": "2099-12-31", "max_devices": 1},
    )
    assert created.status_code == 201, created.text
    license_id = created.json()["id"]
    license_key = created.json()["license_key"]

    assert license_key.startswith("STAR-")

    assigned = client.post(
        "/api/admins/%d/license" % state["admin1_id"],
        headers=auth(state["super_token"]),
        json={"license_id": license_id},
    )
    assert assigned.status_code == 200, assigned.text

    validated = client.post(
        "/api/licenses/validate",
        headers=auth(state["admin1_token"]),
        json={"license_key": license_key},
    )
    assert validated.status_code == 200
    assert validated.json()["valid"] is True

    invalid = client.post(
        "/api/licenses/validate",
        headers=auth(state["admin1_token"]),
        json={"license_key": "STAR-AAAA-BBBB-CCCC-DDDD"},
    )
    assert invalid.json()["valid"] is False

    device = client.post(
        "/api/devices/register",
        headers=auth(state["admin1_token"]),
        json={
            "license_key": license_key,
            "device_id": "device-1",
            "device_name": "Test Phone",
        },
    )
    assert device.status_code == 200, device.text

    second_device = client.post(
        "/api/devices/register",
        headers=auth(state["admin1_token"]),
        json={"license_key": license_key, "device_id": "device-2"},
    )
    assert second_device.status_code == 403

    devices = client.get(
        "/api/devices", headers=auth(state["super_token"])
    ).json()
    assert len(devices) == 1

    blocked = client.patch(
        "/api/devices/%d/status" % devices[0]["id"],
        headers=auth(state["super_token"]),
        json={"status": "BLOCKED"},
    )
    assert blocked.status_code == 200


# =====================================================
# 8. ADMIN SUSPENSION
# =====================================================

def test_08_admin_suspension():
    suspended = client.post(
        "/api/admins/%d/status" % state["admin1_id"],
        headers=auth(state["super_token"]),
        json={"status": "SUSPENDED"},
    )
    assert suspended.status_code == 200

    # Existing session revoked
    revoked = client.get(
        "/api/business/me", headers=auth(state["admin1_token"])
    )
    assert revoked.status_code == 401

    # Login blocked
    blocked = client.post(
        "/api/auth/login",
        json={"username": "admin1", "password": "admin123",
              "app_type": "business"},
    )
    assert blocked.status_code == 403

    reactivated = client.post(
        "/api/admins/%d/status" % state["admin1_id"],
        headers=auth(state["super_token"]),
        json={"status": "ACTIVE"},
    )
    assert reactivated.status_code == 200


# =====================================================
# 9. SYNC
# =====================================================

def test_09_sync():
    pushed = client.post(
        "/api/sync/push",
        headers=auth(state["admin2_token"]),
        json={"records": [
            {"entity": "product", "entity_id": "P-1",
             "operation": "UPSERT", "payload": "{\"name\":\"Tea\"}"},
            {"entity": "sale", "entity_id": "S-1",
             "operation": "UPSERT", "payload": "{\"total\":100}"},
        ]},
    )
    assert pushed.status_code == 200, pushed.text
    assert pushed.json()["accepted"] == 2

    pulled = client.get(
        "/api/sync/pull", headers=auth(state["admin2_token"])
    )
    assert pulled.status_code == 200
    assert len(pulled.json()["records"]) == 2

    # Other business sees nothing.
    relogin = client.post(
        "/api/auth/login",
        json={"username": "admin1", "password": "admin123",
              "app_type": "business"},
    )
    assert relogin.status_code == 200, relogin.text
    other = client.get(
        "/api/sync/pull", headers=auth(relogin.json()["token"])
    )
    assert other.status_code == 200
    assert other.json()["records"] == []


# =====================================================
# 10. AUTHORIZATION EDGE CASES
# =====================================================

def test_10_authorization():
    no_token = client.get("/api/superadmin/dashboard")
    assert no_token.status_code == 401

    admin_cannot_super = client.get(
        "/api/superadmin/dashboard", headers=auth(state["admin2_token"])
    )
    assert admin_cannot_super.status_code == 403

    employee_cannot_admin = client.get(
        "/api/business/users", headers=auth(state["employee_token"])
    )
    assert employee_cannot_admin.status_code == 403


# =====================================================
# 11. STRICT APP-TYPE / ROLE SEPARATION
# =====================================================

def test_11_missing_or_invalid_app_type():
    missing = client.post(
        "/api/auth/login",
        json={"username": "owner", "password": "owner123"},
    )
    assert missing.status_code == 400
    assert "app_type" in missing.json()["detail"]

    invalid = client.post(
        "/api/auth/login",
        json={"username": "owner", "password": "owner123",
              "app_type": "unknown"},
    )
    assert invalid.status_code == 400
    assert "app_type" in invalid.json()["detail"]


def test_12_super_admin_only_in_superadmin_app():
    # Case A: Super Admin credentials in Super Admin app succeed.
    ok = client.post(
        "/api/auth/login",
        json={"username": "owner", "password": "owner123",
              "app_type": "superadmin"},
    )
    assert ok.status_code == 200, ok.text
    assert ok.json()["principal_type"] == "SUPER_ADMIN"

    # Case D: Super Admin credentials in Business app are rejected.
    wrong_business = client.post(
        "/api/auth/login",
        json={"username": "owner", "password": "owner123",
              "app_type": "business"},
    )
    assert wrong_business.status_code == 403
    detail = wrong_business.json()["detail"]
    assert "Super Admin" in detail
    assert "STAR POS SUPER ADMIN" in detail

    # Case D2: Super Admin credentials in Employee app are rejected.
    wrong_employee = client.post(
        "/api/auth/login",
        json={"username": "owner", "password": "owner123",
              "app_type": "employee"},
    )
    assert wrong_employee.status_code == 403
    assert "Super Admin" in wrong_employee.json()["detail"]


def test_13_business_admin_only_in_business_app():
    # Case B: Business Admin credentials in Business app succeed.
    ok = client.post(
        "/api/auth/login",
        json={"username": "admin2", "password": "admin123",
              "app_type": "business"},
    )
    assert ok.status_code == 200, ok.text
    assert ok.json()["principal_type"] == "BUSINESS_ADMIN"
    me = client.get("/api/auth/me", headers=auth(ok.json()["token"]))
    assert me.status_code == 200
    assert me.json()["principal_type"] == "BUSINESS_ADMIN"
    assert me.json()["app_type"] == "business"

    # Case C: Business Admin credentials in Super Admin app rejected.
    wrong_super = client.post(
        "/api/auth/login",
        json={"username": "admin2", "password": "admin123",
              "app_type": "superadmin"},
    )
    assert wrong_super.status_code == 403
    detail = wrong_super.json()["detail"]
    assert "Business Admin" in detail
    assert "STAR POS BUSINESS" in detail

    # Business Admin cannot use the Employee app either.
    wrong_employee = client.post(
        "/api/auth/login",
        json={"username": "admin2", "password": "admin123",
              "app_type": "employee"},
    )
    assert wrong_employee.status_code == 403
    assert "Business Admin" in wrong_employee.json()["detail"]


def test_14_employee_rejected_in_both_admin_apps():
    # Case E: Employee credentials rejected in Super Admin and Business apps.
    for app_type in ("superadmin", "business"):
        rejected = client.post(
            "/api/auth/login",
            json={"username": "cashier1", "password": "cashier123",
                  "app_type": app_type},
        )
        assert rejected.status_code == 403, app_type
        detail = rejected.json()["detail"]
        assert "Employee" in detail
        assert "STAR POS EMPLOYEE" in detail

    # Employee app remains the only accepted employee app.
    allowed = client.post(
        "/api/auth/login",
        json={"username": "cashier1", "password": "cashier123",
              "app_type": "employee"},
    )
    assert allowed.status_code == 200, allowed.text
    assert allowed.json()["principal_type"] == "EMPLOYEE"


def test_15_sessions_and_protected_routes_are_role_and_app_bound():
    # Each login issues a distinct session token (no shared persistent token).
    first = client.post(
        "/api/auth/login",
        json={"username": "admin2", "password": "admin123",
              "app_type": "business"},
    )
    second = client.post(
        "/api/auth/login",
        json={"username": "admin2", "password": "admin123",
              "app_type": "business"},
    )
    assert first.status_code == 200 and second.status_code == 200
    assert first.json()["token"] != second.json()["token"]
    assert first.json()["session_id"] != second.json()["session_id"]

    # Super Admin APIs reject Business Admin and Employee tokens.
    for token in (state["admin2_token"], state["employee_token"]):
        assert client.get(
            "/api/superadmin/dashboard", headers=auth(token)
        ).status_code == 403
        assert client.get(
            "/api/admins", headers=auth(token)
        ).status_code == 403
        assert client.get(
            "/api/licenses", headers=auth(token)
        ).status_code == 403
        assert client.get(
            "/api/devices", headers=auth(token)
        ).status_code == 403

    # License and device listings are not public.
    assert client.get("/api/licenses").status_code == 401
    assert client.get("/api/devices").status_code == 401

    # Super Admin token cannot use business-scoped APIs.
    assert client.get(
        "/api/business/me", headers=auth(state["super_token"])
    ).status_code == 403

    # Logout revokes the token immediately.
    token = first.json()["token"]
    assert client.post(
        "/api/auth/logout", headers=auth(token)
    ).status_code == 200
    assert client.get(
        "/api/auth/me", headers=auth(token)
    ).status_code == 401


# =====================================================
# 16. BUSINESS APP LICENSE ACTIVATION (CENTRAL SERVER)
# =====================================================

def test_16_license_activation_verifies_and_registers_device():
    created = client.post(
        "/api/licenses",
        headers=auth(state["super_token"]),
        json={"expiry_date": "2099-12-31", "max_devices": 1},
    )
    assert created.status_code == 201, created.text
    license_id = created.json()["id"]
    license_key = created.json()["license_key"]

    assigned = client.post(
        "/api/admins/%d/license" % state["admin2_id"],
        headers=auth(state["super_token"]),
        json={"license_id": license_id},
    )
    assert assigned.status_code == 200, assigned.text

    invalid = client.post(
        "/api/licenses/activate",
        json={"license_key": "STAR-AAAA-BBBB-CCCC-DDDD",
              "device_id": "activate-dev-1"},
    )
    assert invalid.status_code == 400

    activated = client.post(
        "/api/licenses/activate",
        json={"license_key": license_key,
              "device_id": "activate-dev-1",
              "device_name": "Counter Tablet",
              "app_version": "1.3.0"},
    )
    assert activated.status_code == 200, activated.text
    assert activated.json()["activated"] is True

    # Same device can re-activate (idempotent), a second device hits limit.
    again = client.post(
        "/api/licenses/activate",
        json={"license_key": license_key,
              "device_id": "activate-dev-1"},
    )
    assert again.status_code == 200
    second = client.post(
        "/api/licenses/activate",
        json={"license_key": license_key,
              "device_id": "activate-dev-2"},
    )
    assert second.status_code == 403
    assert "Device limit" in second.json()["detail"]

    # Activated device is bound to the assigned Business Admin and can login.
    login = client.post(
        "/api/auth/login",
        json={"username": "admin2", "password": "admin123",
              "device_id": "activate-dev-1",
              "app_type": "business"},
    )
    assert login.status_code == 200, login.text

    # Revoked license cannot be activated.
    revoked_license = client.post(
        "/api/licenses",
        headers=auth(state["super_token"]),
        json={"expiry_date": "2099-12-31", "max_devices": 2},
    ).json()
    revoke = client.post(
        "/api/licenses/%d/status" % revoked_license["id"],
        headers=auth(state["super_token"]),
        json={"status": "REVOKED"},
    )
    assert revoke.status_code == 200
    denied = client.post(
        "/api/licenses/activate",
        json={"license_key": revoked_license["license_key"],
              "device_id": "activate-dev-3"},
    )
    assert denied.status_code == 403
    assert "revoked" in denied.json()["detail"].lower()


def test_16b_license_activation_rejects_unknown_suspended_expired():
    from app.routers.licenses import generate_key

    # Well-formed key that was never issued by the central server.
    unknown = client.post(
        "/api/licenses/activate",
        json={"license_key": generate_key(),
              "device_id": "activate-dev-unknown"},
    )
    assert unknown.status_code == 404
    assert unknown.json()["detail"] == "License not found"

    # Missing device id is rejected by schema validation.
    missing_device = client.post(
        "/api/licenses/activate",
        json={"license_key": generate_key()},
    )
    assert missing_device.status_code == 422

    # Suspended license cannot be activated.
    suspended = client.post(
        "/api/licenses",
        headers=auth(state["super_token"]),
        json={"expiry_date": "2099-12-31", "max_devices": 1},
    ).json()
    assert client.post(
        "/api/licenses/%d/status" % suspended["id"],
        headers=auth(state["super_token"]),
        json={"status": "SUSPENDED"},
    ).status_code == 200
    suspended_result = client.post(
        "/api/licenses/activate",
        json={"license_key": suspended["license_key"],
              "device_id": "activate-dev-suspended"},
    )
    assert suspended_result.status_code == 403
    assert "suspended" in suspended_result.json()["detail"].lower()

    # Expired license cannot be activated.
    expired = client.post(
        "/api/licenses",
        headers=auth(state["super_token"]),
        json={"expiry_date": "2000-01-01", "max_devices": 1},
    ).json()
    expired_result = client.post(
        "/api/licenses/activate",
        json={"license_key": expired["license_key"],
              "device_id": "activate-dev-expired"},
    )
    assert expired_result.status_code == 403
    assert "expired" in expired_result.json()["detail"].lower()


# =====================================================
# 17. EXISTING DATABASE MIGRATION (app_type column)
# =====================================================

def test_17_existing_sessions_table_gets_app_type_column():
    import sqlite3
    from app.database import init_db

    legacy_path = tempfile.mktemp(suffix=".db")
    legacy = sqlite3.connect(legacy_path)
    legacy.execute(
        "CREATE TABLE sessions ("
        "id INTEGER PRIMARY KEY AUTOINCREMENT, "
        "token_hash TEXT UNIQUE NOT NULL, "
        "principal_type TEXT NOT NULL, "
        "principal_id INTEGER NOT NULL, "
        "business_id INTEGER, device_id TEXT, "
        "created_at INTEGER, expires_at INTEGER, "
        "revoked INTEGER DEFAULT 0)"
    )
    legacy.commit()
    legacy.close()

    init_db(legacy_path)

    migrated = sqlite3.connect(legacy_path)
    try:
        columns = {
            row[1] for row in migrated.execute("PRAGMA table_info(sessions)")
        }
    finally:
        migrated.close()
    assert "app_type" in columns
