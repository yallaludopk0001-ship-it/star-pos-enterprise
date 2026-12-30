"""Provisioning, central business authentication, isolation and lifecycle tests.

Covers cases A-J requested for Super Admin -> Business Admin provisioning
(server side; Android fresh-login/offline UI behavior is build-verified and
reported separately because no emulator is available).
"""

import os
import sqlite3
import tempfile

import pytest
from fastapi.testclient import TestClient

from app.database import init_db
from app.main import app


def auth(token):
    return {"Authorization": "Bearer " + token}


@pytest.fixture()
def env(monkeypatch):
    path = tempfile.mktemp(suffix=".db")
    monkeypatch.setenv("STARPOS_SERVER_DB", path)
    init_db(path)
    client = TestClient(app)
    state = {"path": path, "client": client}

    setup = client.post(
        "/api/setup", json={"username": "owner", "password": "owner123"}
    )
    assert setup.status_code == 201, setup.text
    login = client.post(
        "/api/auth/login",
        json={
            "username": "owner",
            "password": "owner123",
            "app_type": "superadmin",
        },
    )
    assert login.status_code == 200, login.text
    state["super_token"] = login.json()["token"]
    return state


def provision(client, super_token, username, business, **extra):
    payload = {
        "username": username,
        "display_name": business + " Admin",
        "password": "admin123",
        "business_name": business,
        "business_city": "Lahore",
        "phone": "03001234567",
        "create_license": True,
        "expiry_date": "2099-12-31",
        "max_devices": 2,
    }
    payload.update(extra)
    response = client.post(
        "/api/admins", headers=auth(super_token), json=payload
    )
    assert response.status_code == 201, response.text
    return response.json()


def login_business(client, username, password, device_id="device-A"):
    return client.post(
        "/api/auth/login",
        json={
            "username": username,
            "password": password,
            "device_id": device_id,
            "app_type": "business",
        },
    )


# =====================================================
# A. SUPER ADMIN PROVISIONING
# =====================================================

def test_a_super_admin_creates_business_and_business_admin(env):
    client = env["client"]
    admin = provision(
        client, env["super_token"], "bizadmin1", "Shop One"
    )

    assert admin["role"] == "BUSINESS_ADMIN"
    assert admin["app_type"] == "business"
    assert admin["business_id"] > 0
    assert admin["business_name"] == "Shop One"
    assert admin["license_id"] > 0
    assert admin["license_key"].startswith("STAR-")
    assert admin["expiry_date"] == "2099-12-31"
    assert admin["status"] == "ACTIVE"

    business = client.get(
        "/api/superadmin/businesses/%d" % admin["business_id"],
        headers=auth(env["super_token"]),
    )
    assert business.status_code == 200
    body = business.json()
    assert body["name"] == "Shop One"
    assert body["status"] == "ACTIVE"
    assert body["admin"]["id"] == admin["id"]
    assert body["license"]["id"] == admin["license_id"]
    assert body["license"]["max_devices"] == 2
    assert body["license"]["business_id"] == admin["business_id"]
    assert body["branch_count"] == 1
    assert body["warehouse_count"] == 1

    # Password is never stored in clear text or returned.
    assert "password" not in admin
    assert "password_hash" not in admin
    assert "salt" not in admin
    con = sqlite3.connect(env["path"])
    try:
        row = con.execute(
            "SELECT password_hash, salt, role, app_type FROM admins "
            "WHERE id = ?",
            (admin["id"],),
        ).fetchone()
        assert row[0] != "admin123"
        assert row[1]
        assert row[2] == "BUSINESS_ADMIN"
        assert row[3] == "business"
        # Audit log must not contain the password or full license key.
        logs = " ".join(
            r[0] or ""
            for r in con.execute("SELECT details FROM activity_logs")
        )
        assert "admin123" not in logs
        assert admin["license_key"] not in logs
    finally:
        con.close()

    # Super Admin can edit business and Business Admin account.
    edited = client.patch(
        "/api/superadmin/businesses/%d" % admin["business_id"],
        headers=auth(env["super_token"]),
        json={"name": "Shop One Renamed", "phone": "03009999999"},
    )
    assert edited.status_code == 200
    assert edited.json()["name"] == "Shop One Renamed"

    updated_admin = client.patch(
        "/api/admins/%d" % admin["id"],
        headers=auth(env["super_token"]),
        json={"display_name": "New Admin Name", "phone": "03111111111"},
    )
    assert updated_admin.status_code == 200
    assert updated_admin.json()["display_name"] == "New Admin Name"
    assert updated_admin.json()["phone"] == "03111111111"


# =====================================================
# B/C/D/E. CENTRAL BUSINESS LOGIN AND APP SEPARATION
# =====================================================

def test_business_login_and_app_isolation(env):
    client = env["client"]
    admin = provision(client, env["super_token"], "bizadmin1", "Shop One")

    # B: new Business Admin login succeeds with the correct business_id.
    ok = login_business(client, "bizadmin1", "admin123", "dev-b")
    assert ok.status_code == 200, ok.text
    data = ok.json()
    assert data["principal_type"] == "BUSINESS_ADMIN"
    assert data["app_type"] == "business"
    assert data["business_id"] == admin["business_id"]
    assert data["business_name"] == "Shop One"
    token = data["token"]

    me = client.get("/api/auth/me", headers=auth(token))
    assert me.status_code == 200
    assert me.json()["business_id"] == admin["business_id"]

    # C: wrong password is rejected.
    wrong = login_business(client, "bizadmin1", "wrong-pass", "dev-b")
    assert wrong.status_code == 401

    # D: Super Admin credentials must not work in the Business app.
    wrong_app = login_business(client, "owner", "owner123", "dev-b")
    assert wrong_app.status_code == 403
    assert "Super Admin" in wrong_app.json()["detail"]

    # E: Business Admin credentials must not work in the Super Admin app.
    wrong_super = client.post(
        "/api/auth/login",
        json={
            "username": "bizadmin1",
            "password": "admin123",
            "app_type": "superadmin",
        },
    )
    assert wrong_super.status_code == 403
    assert "Business Admin" in wrong_super.json()["detail"]

    # Missing/invalid app_type never falls back to a default.
    missing = client.post(
        "/api/auth/login",
        json={"username": "bizadmin1", "password": "admin123"},
    )
    assert missing.status_code == 400

    # Bootstrap returns the business's own data and authorized permissions.
    bootstrap = client.get(
        "/api/business/bootstrap", headers=auth(token)
    )
    assert bootstrap.status_code == 200, bootstrap.text
    snap = bootstrap.json()
    assert snap["business"]["id"] == admin["business_id"]
    assert snap["license"]["license_key"] == admin["license_key"]
    assert len(snap["branches"]) == 1
    assert len(snap["warehouses"]) == 1
    assert len(snap["roles"]) == 6
    assert "BRANCHES_MANAGE" in snap["principal"]["permissions"]


# =====================================================
# F. SUSPENSION: ADMIN AND BUSINESS
# =====================================================

def test_suspend_and_reactivate_admin_and_business(env):
    client = env["client"]
    admin = provision(client, env["super_token"], "bizadmin1", "Shop One")
    first = login_business(client, "bizadmin1", "admin123", "dev-f")
    assert first.status_code == 200
    token = first.json()["token"]

    suspended = client.post(
        "/api/admins/%d/status" % admin["id"],
        headers=auth(env["super_token"]),
        json={"status": "SUSPENDED"},
    )
    assert suspended.status_code == 200
    assert client.get(
        "/api/business/me", headers=auth(token)
    ).status_code == 401
    assert login_business(
        client, "bizadmin1", "admin123", "dev-f"
    ).status_code == 403

    reactivated = client.post(
        "/api/admins/%d/status" % admin["id"],
        headers=auth(env["super_token"]),
        json={"status": "ACTIVE"},
    )
    assert reactivated.status_code == 200
    second = login_business(client, "bizadmin1", "admin123", "dev-f")
    assert second.status_code == 200
    token2 = second.json()["token"]

    # Suspending the business blocks new logins and revokes existing tokens.
    suspended_biz = client.post(
        "/api/superadmin/businesses/%d/status" % admin["business_id"],
        headers=auth(env["super_token"]),
        json={"status": "SUSPENDED"},
    )
    assert suspended_biz.status_code == 200
    assert client.get(
        "/api/business/me", headers=auth(token2)
    ).status_code == 401
    denied = login_business(client, "bizadmin1", "admin123", "dev-f")
    assert denied.status_code == 403
    assert "business" in denied.json()["detail"].lower()

    reactivated_biz = client.post(
        "/api/superadmin/businesses/%d/status" % admin["business_id"],
        headers=auth(env["super_token"]),
        json={"status": "ACTIVE"},
    )
    assert reactivated_biz.status_code == 200
    assert login_business(
        client, "bizadmin1", "admin123", "dev-f"
    ).status_code == 200

    # Password reset revokes sessions and old password fails.
    reset = client.post(
        "/api/admins/%d/reset-password" % admin["id"],
        headers=auth(env["super_token"]),
        json={"password": "newpass123"},
    )
    assert reset.status_code == 200
    assert login_business(
        client, "bizadmin1", "admin123", "dev-f"
    ).status_code == 401
    assert login_business(
        client, "bizadmin1", "newpass123", "dev-f"
    ).status_code == 200


# =====================================================
# G. LICENSE EXPIRY, REVOCATION AND DEVICE LIMIT
# =====================================================

def test_expired_revoked_license_and_device_limit(env):
    client = env["client"]
    admin = provision(
        client,
        env["super_token"],
        "bizadmin1",
        "Shop One",
        expiry_date="2000-01-01",
        max_devices=1,
    )

    expired = login_business(client, "bizadmin1", "admin123", "dev-g")
    assert expired.status_code == 403
    assert "expired" in expired.json()["detail"].lower()

    # Assign a valid license, then revoke it.
    new_license = client.post(
        "/api/licenses",
        headers=auth(env["super_token"]),
        json={"expiry_date": "2099-12-31", "max_devices": 1},
    )
    assert new_license.status_code == 201
    lic = new_license.json()
    assigned = client.post(
        "/api/admins/%d/license" % admin["id"],
        headers=auth(env["super_token"]),
        json={
            "license_id": lic["id"],
            "expiry_date": "2099-12-31",
            "max_devices": 1,
        },
    )
    assert assigned.status_code == 200
    ok = login_business(client, "bizadmin1", "admin123", "dev-g")
    assert ok.status_code == 200
    token = ok.json()["token"]

    revoked = client.post(
        "/api/licenses/%d/status" % lic["id"],
        headers=auth(env["super_token"]),
        json={"status": "REVOKED"},
    )
    assert revoked.status_code == 200
    assert client.get(
        "/api/business/me", headers=auth(token)
    ).status_code == 401
    denied = login_business(client, "bizadmin1", "admin123", "dev-g")
    assert denied.status_code == 403
    assert "revoked" in denied.json()["detail"].lower()

    # Reactivate license: one device only.
    client.post(
        "/api/licenses/%d/status" % lic["id"],
        headers=auth(env["super_token"]),
        json={"status": "ACTIVE"},
    )
    assert login_business(
        client, "bizadmin1", "admin123", "dev-g"
    ).status_code == 200
    second_device = login_business(
        client, "bizadmin1", "admin123", "dev-g-2"
    )
    assert second_device.status_code == 403
    assert "Device limit" in second_device.json()["detail"]


# =====================================================
# H. TWO-BUSINESS ISOLATION
# =====================================================

def test_two_business_isolation(env):
    client = env["client"]
    one = provision(client, env["super_token"], "adminone", "Alpha Shop")
    two = provision(client, env["super_token"], "admintwo", "Beta Shop")
    assert one["business_id"] != two["business_id"]

    tok1 = login_business(client, "adminone", "admin123", "dev-1").json()["token"]
    tok2 = login_business(client, "admintwo", "admin123", "dev-2").json()["token"]

    # Unlock only Alpha's employee creation; the foreign-role check must then
    # reach role/business validation rather than fail at the security gate.
    unlocked = client.put(
        "/api/superadmin/admins/%d/employee-creation" % one["id"],
        headers=auth(env["super_token"]),
        json={"status": "UNLOCKED"},
    )
    assert unlocked.status_code == 200, unlocked.text

    branch1 = client.post(
        "/api/business/branches",
        headers=auth(tok1),
        json={"name": "Alpha Branch"},
    ).json()
    warehouse1 = client.post(
        "/api/business/warehouses",
        headers=auth(tok1),
        json={"name": "Alpha Warehouse", "branch_id": branch1["id"]},
    )
    assert warehouse1.status_code == 201
    wh1 = warehouse1.json()

    branch2 = client.post(
        "/api/business/branches",
        headers=auth(tok2),
        json={"name": "Beta Branch"},
    ).json()

    snap1 = client.get("/api/business/bootstrap", headers=auth(tok1)).json()
    snap2 = client.get("/api/business/bootstrap", headers=auth(tok2)).json()
    assert snap1["business"]["id"] == one["business_id"]
    assert snap2["business"]["id"] == two["business_id"]
    assert "Alpha Branch" in {b["name"] for b in snap1["branches"]}
    assert "Beta Branch" not in {b["name"] for b in snap1["branches"]}
    assert "Beta Branch" in {b["name"] for b in snap2["branches"]}
    assert "Alpha Warehouse" not in {w["name"] for w in snap2["warehouses"]}
    assert snap1["license"]["license_key"] == one["license_key"]
    assert snap2["license"]["license_key"] == two["license_key"]

    # Cross-business writes are rejected/not found.
    assert client.patch(
        "/api/business/branches/%d" % branch2["id"],
        headers=auth(tok1),
        json={"name": "Hijacked"},
    ).status_code == 404
    assert client.patch(
        "/api/business/warehouses/%d" % wh1["id"],
        headers=auth(tok2),
        json={"name": "Hijacked"},
    ).status_code == 404

    # Roles and employees are scoped to each business.
    roles2 = client.get("/api/business/roles", headers=auth(tok2)).json()
    cashier2 = next(r for r in roles2 if r["name"] == "Cashier")
    employee1 = client.post(
        "/api/business/users",
        headers=auth(tok1),
        json={
            "username": "empalpha",
            "employee_id": "EMP-001",
            "display_name": "Emp Alpha",
            "password": "emp12345",
            "role_ids": [cashier2["id"]],
        },
    )
    assert employee1.status_code == 400  # role belongs to another business

    roles1 = client.get("/api/business/roles", headers=auth(tok1)).json()
    cashier1 = next(r for r in roles1 if r["name"] == "Cashier")
    created1 = client.post(
        "/api/business/users",
        headers=auth(tok1),
        json={
            "username": "empalpha",
            "employee_id": "EMP-001",
            "display_name": "Emp Alpha",
            "password": "emp12345",
            "role_ids": [cashier1["id"]],
            "permissions": ["REPORTS_VIEW"],
        },
    )
    assert created1.status_code == 201, created1.text
    assert created1.json()["business_id"] == one["business_id"]

    users1 = client.get("/api/business/users", headers=auth(tok1)).json()
    users2 = client.get("/api/business/users", headers=auth(tok2)).json()
    assert [u["username"] for u in users1] == ["empalpha"]
    assert users2 == []

    # Employee login is business-scoped and sees only Alpha data.
    emp_login = client.post(
        "/api/auth/login",
        json={
            "username": "empalpha",
            "password": "emp12345",
            "app_type": "employee",
        },
    )
    assert emp_login.status_code == 200, emp_login.text
    emp_token = emp_login.json()["token"]
    assert emp_login.json()["business_id"] == one["business_id"]
    emp_snap = client.get(
        "/api/employee/bootstrap", headers=auth(emp_token)
    )
    assert emp_snap.status_code == 200
    assert emp_snap.json()["business"]["id"] == one["business_id"]
    assert all(
        b["name"] != "Beta Branch" for b in emp_snap.json()["branches"]
    )

    # Cross-business employee operations are not found.
    assert client.post(
        "/api/business/users/%d/status" % created1.json()["id"],
        headers=auth(tok2),
        json={"status": "SUSPENDED"},
    ).status_code == 404

    # Sync uses the same entity id in both businesses without overwriting.
    p1 = client.post(
        "/api/sync/push",
        headers=auth(tok1),
        json={"records": [{
            "entity": "product",
            "entity_id": "1",
            "operation": "UPSERT",
            "payload": "{\"name\":\"Alpha Product\"}",
            "updated_at": "2030-01-01 00:00:00",
        }]},
    )
    p2 = client.post(
        "/api/sync/push",
        headers=auth(tok2),
        json={"records": [{
            "entity": "product",
            "entity_id": "1",
            "operation": "UPSERT",
            "payload": "{\"name\":\"Beta Product\"}",
            "updated_at": "2030-01-01 00:00:00",
        }]},
    )
    assert p1.json()["accepted"] == 1 and p2.json()["accepted"] == 1
    pull1 = client.get("/api/sync/pull", headers=auth(tok1)).json()
    pull2 = client.get("/api/sync/pull", headers=auth(tok2)).json()
    assert len(pull1["records"]) == 1
    assert len(pull2["records"]) == 1
    assert "Alpha Product" in pull1["records"][0]["payload"]
    assert "Beta Product" in pull2["records"][0]["payload"]


# =====================================================
# I/J. FRESH LOGIN, LICENSE PERSISTENCE, FAILED SYNC SAFETY
# =====================================================

def test_logout_and_failed_requests_do_not_destroy_data(env):
    client = env["client"]
    admin = provision(client, env["super_token"], "bizadmin1", "Shop One")

    first = login_business(client, "bizadmin1", "admin123", "dev-i")
    second = login_business(client, "bizadmin1", "admin123", "dev-i")
    assert first.status_code == 200 and second.status_code == 200
    assert first.json()["token"] != second.json()["token"]

    tok1 = first.json()["token"]
    tok2 = second.json()["token"]
    assert client.post(
        "/api/auth/logout", headers=auth(tok1)
    ).status_code == 200
    assert client.get("/api/auth/me", headers=auth(tok1)).status_code == 401

    # License remains linked and active after logout; a fresh login works.
    business = client.get(
        "/api/superadmin/businesses/%d" % admin["business_id"],
        headers=auth(env["super_token"]),
    ).json()
    assert business["license"]["status"] == "ACTIVE"
    assert business["license"]["id"] == admin["license_id"]
    assert login_business(
        client, "bizadmin1", "admin123", "dev-i"
    ).status_code == 200

    # A failed/unauthorized sync (e.g. server unreachable or token invalid)
    # must not mutate or delete business data.
    before = client.get("/api/sync/pull", headers=auth(tok2)).json()
    failed = client.post(
        "/api/sync/push",
        headers=auth("invalid-token"),
        json={"records": [{
            "entity": "sale", "entity_id": "999",
            "operation": "UPSERT", "payload": "{}",
        }]},
    )
    assert failed.status_code == 401
    after = client.get("/api/sync/pull", headers=auth(tok2)).json()
    assert before["records"] == after["records"] == []

    # Unauthorized business requests cannot create employees or branches.
    assert client.post(
        "/api/business/users",
        headers=auth(tok1),
        json={"username": "ghost", "password": "ghost123"},
    ).status_code == 401
    users = client.get(
        "/api/business/users", headers=auth(tok2)
    ).json()
    assert users == []


# =====================================================
# EMPLOYEE LIFECYCLE (CREATE / SUSPEND / RESET / ROLES)
# =====================================================

def test_employee_lifecycle_business_scoped(env):
    client = env["client"]
    admin = provision(client, env["super_token"], "bizadmin1", "Shop One")
    tok = login_business(client, "bizadmin1", "admin123", "dev-e").json()["token"]
    unlocked = client.put(
        "/api/superadmin/admins/%d/employee-creation" % admin["id"],
        headers=auth(env["super_token"]),
        json={"status": "UNLOCKED"},
    )
    assert unlocked.status_code == 200, unlocked.text
    roles = client.get("/api/business/roles", headers=auth(tok)).json()
    cashier = next(r for r in roles if r["name"] == "Cashier")

    created = client.post(
        "/api/business/users",
        headers=auth(tok),
        json={
            "username": "cashier1",
            "employee_id": "EMP-100",
            "display_name": "Cashier One",
            "password": "cashier123",
            "role_ids": [cashier["id"]],
        },
    )
    assert created.status_code == 201, created.text
    user_id = created.json()["id"]

    listing = client.get("/api/business/users", headers=auth(tok)).json()
    row = next(u for u in listing if u["id"] == user_id)
    assert row["employee_id"] == "EMP-100"
    assert row["role_ids"] == [cashier["id"]]
    assert "BILLING_CREATE" in row["role_names"] or "Cashier" in row["role_names"]

    login = client.post(
        "/api/auth/login",
        json={"username": "cashier1", "password": "cashier123",
              "app_type": "employee"},
    )
    assert login.status_code == 200, login.text
    emp_token = login.json()["token"]
    assert client.get(
        "/api/permissions/check?code=BILLING_CREATE",
        headers=auth(emp_token),
    ).json()["allowed"] is True
    assert client.get(
        "/api/permissions/check?code=BRANCHES_MANAGE",
        headers=auth(emp_token),
    ).json()["allowed"] is False

    suspended = client.post(
        "/api/business/users/%d/status" % user_id,
        headers=auth(tok),
        json={"status": "SUSPENDED"},
    )
    assert suspended.status_code == 200
    assert client.get(
        "/api/auth/me", headers=auth(emp_token)
    ).status_code == 401
    assert client.post(
        "/api/auth/login",
        json={"username": "cashier1", "password": "cashier123",
              "app_type": "employee"},
    ).status_code == 403

    client.post(
        "/api/business/users/%d/status" % user_id,
        headers=auth(tok),
        json={"status": "ACTIVE"},
    )
    reset = client.post(
        "/api/business/users/%d/reset-password" % user_id,
        headers=auth(tok),
        json={"password": "newpass123"},
    )
    assert reset.status_code == 200
    assert client.post(
        "/api/auth/login",
        json={"username": "cashier1", "password": "cashier123",
              "app_type": "employee"},
    ).status_code == 401
    assert client.post(
        "/api/auth/login",
        json={"username": "cashier1", "password": "newpass123",
              "app_type": "employee"},
    ).status_code == 200

    # Direct permission update is persisted and scoped.
    updated = client.put(
        "/api/business/users/%d/permissions" % user_id,
        headers=auth(tok),
        json={"permissions": ["REPORTS_VIEW"]},
    )
    assert updated.status_code == 200
    emp_login = client.post(
        "/api/auth/login",
        json={"username": "cashier1", "password": "newpass123",
              "app_type": "employee"},
    ).json()
    assert client.get(
        "/api/permissions/check?code=REPORTS_VIEW",
        headers=auth(emp_login["token"]),
    ).json()["allowed"] is True


# =====================================================
# LEGACY DATABASE MIGRATION (admins/users/sync)
# =====================================================

def test_legacy_database_migration_for_provisioning_columns():
    legacy_path = tempfile.mktemp(suffix=".db")
    con = sqlite3.connect(legacy_path)
    con.executescript(
        """
        CREATE TABLE admins (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            username TEXT UNIQUE NOT NULL,
            display_name TEXT, email TEXT, phone TEXT,
            password_hash TEXT NOT NULL, salt TEXT NOT NULL,
            status TEXT NOT NULL DEFAULT 'ACTIVE',
            business_id INTEGER, license_id INTEGER, expiry_date TEXT,
            permissions TEXT,
            failed_attempts INTEGER DEFAULT 0,
            locked_until INTEGER DEFAULT 0,
            created_at TEXT, updated_at TEXT, last_login_at TEXT
        );
        CREATE TABLE users (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            business_id INTEGER NOT NULL,
            branch_id INTEGER,
            username TEXT UNIQUE NOT NULL,
            display_name TEXT, phone TEXT,
            password_hash TEXT NOT NULL, salt TEXT NOT NULL,
            status TEXT NOT NULL DEFAULT 'ACTIVE',
            failed_attempts INTEGER DEFAULT 0,
            locked_until INTEGER DEFAULT 0,
            created_at TEXT, updated_at TEXT, last_login_at TEXT
        );
        CREATE TABLE sync_records (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            business_id INTEGER,
            entity TEXT NOT NULL,
            entity_id TEXT NOT NULL,
            operation TEXT,
            payload TEXT,
            updated_at TEXT,
            UNIQUE (entity, entity_id)
        );
        INSERT INTO sync_records (business_id, entity, entity_id, updated_at)
            VALUES (1, 'product', '1', '2020-01-01');
        """
    )
    con.commit()
    con.close()

    init_db(legacy_path)

    con = sqlite3.connect(legacy_path)
    try:
        admin_cols = {r[1] for r in con.execute("PRAGMA table_info(admins)")}
        user_cols = {r[1] for r in con.execute("PRAGMA table_info(users)")}
        assert {"role", "app_type"} <= admin_cols
        assert {"employee_id", "permissions"} <= user_cols
        # Two businesses can now store the same entity id.
        con.execute(
            "INSERT INTO sync_records (business_id, entity, entity_id) "
            "VALUES (2, 'product', '1')"
        )
        assert con.execute(
            "SELECT COUNT(*) FROM sync_records"
        ).fetchone()[0] == 2
        con.commit()
    finally:
        con.close()
