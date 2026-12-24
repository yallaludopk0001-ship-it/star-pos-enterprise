"""Authentication: Super Admin setup, login with lockout, logout, me."""

import time

from fastapi import APIRouter, Depends, HTTPException

from ..database import get_setting, log_activity, now
from ..deps import current_principal, get_db
from ..schemas import LoginRequest, SetupRequest
from ..security import (
    SESSION_HOURS,
    hash_token,
    is_locked,
    lock_minutes_left,
    new_salt,
    new_token,
    next_lock_state,
    hash_password,
    verify_password,
)

router = APIRouter(prefix="/api", tags=["auth"])


def _license_error(connection, admin):
    expiry = admin["expiry_date"] or ""
    if expiry and expiry[:10] < time.strftime("%Y-%m-%d"):
        return "License expired"

    license_id = admin["license_id"]
    if not license_id:
        if get_setting(connection, "license_enforcement", "0") == "1":
            return "No license assigned"
        return None

    row = connection.execute(
        "SELECT status, expiry_date FROM licenses WHERE id = ?",
        (license_id,),
    ).fetchone()

    if not row:
        return "License not found"
    if row["status"] == "REVOKED":
        return "License revoked"
    if row["status"] == "SUSPENDED":
        return "License suspended"
    if row["status"] != "ACTIVE":
        return "License is not active"
    if row["expiry_date"] and row["expiry_date"][:10] < time.strftime("%Y-%m-%d"):
        return "License expired"
    return None


def _register_device(connection, admin, device_id):
    if not device_id:
        return None

    existing = connection.execute(
        "SELECT * FROM registered_devices WHERE device_id = ?",
        (device_id,),
    ).fetchone()

    if existing:
        if existing["status"] in ("BLOCKED", "REVOKED"):
            return "This device is " + existing["status"].lower()
        if existing["admin_id"] and existing["admin_id"] != admin["id"]:
            return "Device registered to another Admin"
        connection.execute(
            "UPDATE registered_devices SET admin_id = ?, license_id = ?, "
            "last_seen_at = ? WHERE id = ?",
            (
                admin["id"],
                admin["license_id"],
                now(),
                existing["id"],
            ),
        )
        return None

    if admin["license_id"]:
        license_row = connection.execute(
            "SELECT max_devices FROM licenses WHERE id = ?",
            (admin["license_id"],),
        ).fetchone()
        max_devices = license_row["max_devices"] if license_row else 1
        active = connection.execute(
            "SELECT COUNT(*) c FROM registered_devices "
            "WHERE license_id = ? AND status = 'ACTIVE'",
            (admin["license_id"],),
        ).fetchone()["c"]
        if active >= max_devices:
            return "Device limit reached"

    connection.execute(
        "INSERT INTO registered_devices (device_id, admin_id, license_id, "
        "status, registered_at, last_seen_at) "
        "VALUES (?, ?, ?, 'ACTIVE', ?, ?)",
        (device_id, admin["id"], admin["license_id"], now(), now()),
    )
    return None


@router.post("/setup", status_code=201)
def setup(payload: SetupRequest, connection=Depends(get_db)):
    existing = connection.execute(
        "SELECT COUNT(*) c FROM super_admin"
    ).fetchone()["c"]

    if existing > 0:
        raise HTTPException(
            status_code=409,
            detail="Super Admin already exists. Only one is allowed.",
        )

    salt = new_salt()
    connection.execute(
        "INSERT INTO super_admin (id, username, password_hash, salt, "
        "created_at, updated_at) VALUES (1, ?, ?, ?, ?, ?)",
        (
            payload.username.strip(),
            hash_password(payload.password, salt),
            salt,
            now(),
            now(),
        ),
    )
    log_activity(
        connection, "SUPER_ADMIN", 1, 0,
        "SUPER_ADMIN_CREATED", "super_admin", 1,
        "Owner account initialized",
    )
    connection.commit()
    return {"message": "Super Admin created"}


@router.post("/auth/login")
def login(payload: LoginRequest, connection=Depends(get_db)):
    username = payload.username.strip()
    device_id = payload.device_id
    app_type = (payload.app_type or "").strip().lower()

    # App-type based login restrictions
    allowed_tables = []
    if app_type == "superadmin":
        allowed_tables = [("super_admin", "SUPER_ADMIN")]
    elif app_type == "business":
        allowed_tables = [("admins", "ADMIN")]
    elif app_type == "employee":
        allowed_tables = [("users", "EMPLOYEE")]
    else:
        # No app_type specified: allow all (backward compatibility)
        allowed_tables = [
            ("super_admin", "SUPER_ADMIN"),
            ("admins", "ADMIN"),
            ("users", "EMPLOYEE"),
        ]

    for table, principal_type in allowed_tables:
        account = connection.execute(
            "SELECT * FROM " + table + " WHERE username = ? LIMIT 1",
            (username,),
        ).fetchone()

        if not account:
            continue

        if is_locked(account["locked_until"]):
            raise HTTPException(
                status_code=423,
                detail="Account locked. Try again in "
                + str(lock_minutes_left(account["locked_until"]))
                + " minute(s).",
            )

        if table != "super_admin" and account["status"] != "ACTIVE":
            raise HTTPException(
                status_code=403,
                detail="Account is " + account["status"].lower(),
            )

        if table == "admins":
            error = _license_error(connection, account)
            if error:
                raise HTTPException(status_code=403, detail=error)

        if not verify_password(
            payload.password, account["salt"], account["password_hash"]
        ):
            attempts, locked_until = next_lock_state(
                account["failed_attempts"]
            )
            connection.execute(
                "UPDATE " + table + " SET failed_attempts = ?, "
                "locked_until = ? WHERE id = ?",
                (attempts, locked_until, account["id"]),
            )
            connection.execute(
                "INSERT INTO login_attempts (username, principal_type, "
                "success, device_id, created_at) VALUES (?, ?, 0, ?, ?)",
                (username, principal_type, device_id, now()),
            )
            log_activity(
                connection, principal_type, account["id"],
                account["business_id"] if "business_id" in account.keys() else 0,
                "LOGIN_FAILED", "auth", account["id"],
                "username=" + username,
            )
            connection.commit()
            raise HTTPException(
                status_code=401, detail="Invalid username or password"
            )

        if table == "admins":
            error = _register_device(connection, account, device_id)
            if error:
                raise HTTPException(status_code=403, detail=error)

        connection.execute(
            "UPDATE " + table + " SET failed_attempts = 0, "
            "locked_until = 0"
            + ("" if table == "super_admin" else ", last_login_at = ?")
            + " WHERE id = ?",
            ((account["id"],) if table == "super_admin"
             else (now(), account["id"])),
        )

        token = new_token()
        created = int(time.time())
        business_id = (
            account["business_id"]
            if "business_id" in account.keys() and account["business_id"]
            else 0
        )

        cursor = connection.execute(
            "INSERT INTO sessions (token_hash, principal_type, principal_id, "
            "business_id, device_id, created_at, expires_at, revoked) "
            "VALUES (?, ?, ?, ?, ?, ?, ?, 0)",
            (
                hash_token(token),
                principal_type,
                account["id"],
                business_id,
                device_id,
                created,
                created + SESSION_HOURS * 3600,
            ),
        )

        connection.execute(
            "INSERT INTO login_attempts (username, principal_type, success, "
            "device_id, created_at) VALUES (?, ?, 1, ?, ?)",
            (username, principal_type, device_id, now()),
        )
        log_activity(
            connection, principal_type, account["id"], business_id,
            "LOGIN_SUCCESS", "auth", account["id"], "username=" + username,
        )
        connection.commit()

        return {
            "token": token,
            "session_id": cursor.lastrowid,
            "principal_type": principal_type,
            "principal_id": account["id"],
            "business_id": business_id,
            "username": username,
            "app_type": app_type,
        }

    raise HTTPException(status_code=401, detail="Invalid username or password")


@router.post("/auth/logout")
def logout(principal=Depends(current_principal), connection=Depends(get_db)):
    connection.execute(
        "UPDATE sessions SET revoked = 1 WHERE id = ?",
        (principal["session_id"],),
    )
    log_activity(
        connection, principal["type"], principal["id"],
        principal["business_id"], "LOGOUT", "auth", principal["id"], None,
    )
    connection.commit()
    return {"message": "Logged out"}


@router.get("/auth/me")
def me(principal=Depends(current_principal)):
    return {
        "principal_type": principal["type"],
        "principal_id": principal["id"],
        "username": principal["username"],
        "business_id": principal["business_id"],
        "permissions": sorted(principal["permissions"]),
    }
