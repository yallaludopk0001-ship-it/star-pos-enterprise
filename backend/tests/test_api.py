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
        json={"username": "owner", "password": "wrong"},
    )
    assert wrong.status_code == 401

    ok = client.post(
        "/api/auth/login",
        json={"username": "owner", "password": "owner123"},
    )
    assert ok.status_code == 200, ok.text
    state["super_token"] = ok.json()["token"]
    assert ok.json()["principal_type"] == "SUPER_ADMIN"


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
        json={"username": "admin1", "password": "admin123"},
    )
    assert login1.status_code == 200, login1.text
    state["admin1_token"] = login1.json()["token"]

    login2 = client.post(
        "/api/auth/login",
        json={"username": "admin2", "password": "admin123"},
    )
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
        json={"username": "cashier1", "password": "cashier123"},
    )
    assert employee_login.status_code == 200, employee_login.text
    state["employee_token"] = employee_login.json()["token"]
    assert employee_login.json()["principal_type"] == "EMPLOYEE"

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
        json={"username": "admin1", "password": "admin123"},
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
        json={"username": "admin1", "password": "admin123"},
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
