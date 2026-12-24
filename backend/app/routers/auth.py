"""Authentication: Super Admin setup, login with lockout, logout, me."""

import time

from fastapi import APIRouter, Depends, HTTPException

from ..database import get_setting, log_activity, now
from ..deps import (
    _business_license_error,
    _business_status_error,
    _license_error,
    current_principal,
    get_db,
    normalize_role,
    require_super_admin,
    require_admin,
    require_employee,
    require_business,
)
from ..schemas import LoginRequest, SetupRequest, ChangeSuperAdminCredentialsRequest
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


def _register_device(connection, admin, device_id):
    if not device_id:
        return None

    device_id = device_id.strip()
    if not device_id:
        return None

    existing = connection.execute(
        "SELECT * FROM registered_devices WHERE device_id = ?",
        (device_id,),
    ).fetchone()

    if existing:
        status = (existing["status"] or "").upper()
        if status in ("BLOCKED", "REVOKED"):
            return "This device is " + status.lower()
        if existing["admin_id"] not in (None, 0, admin["id"]):
            return "Device registered to another Admin"
        if (existing["license_id"] and admin["license_id"]
                and existing["license_id"] != admin["license_id"]):
            return "Device registered to another license"
        connection.execute(
            "UPDATE registered_devices SET admin_id = ?, license_id = ?, "
            "status = 'ACTIVE', last_seen_at = ? WHERE id = ?",
            (
                admin["id"],
                admin["license_id"] or existing["license_id"],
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
        max_devices = max(1, license_row["max_devices"] or 1) if license_row else 1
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
    cursor = connection.execute(
        "INSERT OR IGNORE INTO super_admin (id, username, password_hash, salt, "
        "created_at, updated_at) VALUES (1, ?, ?, ?, ?, ?)",
        (
            payload.username.strip(),
            hash_password(payload.password, salt),
            salt,
            now(),
            now(),
        ),
    )
    if cursor.rowcount == 0:
        raise HTTPException(
            status_code=409,
            detail="Super Admin already exists. Only one is allowed.",
        )
    log_activity(
        connection, "SUPER_ADMIN", 1, 0,
        "SUPER_ADMIN_CREATED", "super_admin", 1,
        "Owner account initialized",
    )
    connection.commit()
    return {"message": "Super Admin created"}


APP_ROLES = {
    "superadmin": {
        "table": "super_admin",
        "principal_type": "SUPER_ADMIN",
        "role_label": "Super Admin",
        "app_label": "STAR POS SUPER ADMIN",
        "app_type": "superadmin",
    },
    "business": {
        "table": "admins",
        "principal_type": "BUSINESS_ADMIN",
        "role_label": "Business Admin",
        "app_label": "STAR POS BUSINESS",
        "app_type": "business",
    },
    "employee": {
        "table": "users",
        "principal_type": "EMPLOYEE",
        "role_label": "Employee",
        "app_label": "STAR POS EMPLOYEE",
        "app_type": "employee",
    },
}

_TABLE_APP_TYPES = ("superadmin", "business", "employee")


def _account_in_other_apps(connection, username, current_table):
    """Finds an existing username in another account table for a clear error."""
    for app_type in _TABLE_APP_TYPES:
        spec = APP_ROLES[app_type]
        if spec["table"] == current_table:
            continue
        row = connection.execute(
            "SELECT * FROM " + spec["table"] + " WHERE username = ? LIMIT 1",
            (username,),
        ).fetchone()
        if row:
            return spec, row
    return None, None


@router.post("/auth/login")
def login(payload: LoginRequest, connection=Depends(get_db)):
    username = payload.username.strip()
    device_id = payload.device_id
    app_type = (payload.app_type or "").strip().lower()

    # The app_type is mandatory: each app may only authenticate its own role.
    role = APP_ROLES.get(app_type)
    if role is None:
        raise HTTPException(
            status_code=400,
            detail="app_type is required and must be one of: "
                   "superadmin, business, employee",
        )

    table = role["table"]
    principal_type = role["principal_type"]

    account = connection.execute(
        "SELECT * FROM " + table + " WHERE username = ? LIMIT 1",
        (username,),
    ).fetchone()

    if not account:
        other_role, other_account = _account_in_other_apps(
            connection, username, table
        )
        if other_role is not None:
            other_business = (
                other_account["business_id"]
                if "business_id" in other_account.keys()
                and other_account["business_id"]
                else 0
            )
            connection.execute(
                "INSERT INTO login_attempts (username, principal_type, "
                "success, device_id, created_at) VALUES (?, ?, 0, ?, ?)",
                (username, other_role["principal_type"], device_id, now()),
            )
            log_activity(
                connection, other_role["principal_type"],
                other_account["id"], other_business,
                "LOGIN_REJECTED_WRONG_APP", "auth", other_account["id"],
                "username=" + username + " app_type=" + app_type,
            )
            connection.commit()
            raise HTTPException(
                status_code=403,
                detail="This account is a " + other_role["role_label"]
                + " account and cannot sign in to the "
                + role["app_label"] + " app. Use the "
                + other_role["app_label"] + " app instead.",
            )
        raise HTTPException(status_code=401, detail="Invalid username or password")

    if is_locked(account["locked_until"]):
        raise HTTPException(
            status_code=423,
            detail="Account locked. Try again in "
            + str(lock_minutes_left(account["locked_until"]))
            + " minute(s).",
        )

    if table != "super_admin" and (account["status"] or "").upper() != "ACTIVE":
        raise HTTPException(
            status_code=403,
            detail="Account is " + (account["status"] or "").lower(),
        )

    if table == "admins":
        # Server-side role/app_type binding for Business Admin accounts.
        row_keys = account.keys()
        if ("role" in row_keys
                and normalize_role(account["role"] or "BUSINESS_ADMIN")
                != "BUSINESS_ADMIN"):
            raise HTTPException(
                status_code=403,
                detail="This account is not a Business Admin account",
            )
        if ("app_type" in row_keys
                and (account["app_type"] or "business").strip().lower()
                != "business"):
            raise HTTPException(
                status_code=403,
                detail="This account is not allowed in the STAR POS BUSINESS app",
            )

        business_error = _business_status_error(
            connection, account["business_id"] or 0
        )
        if business_error:
            raise HTTPException(status_code=403, detail=business_error)

        error = _license_error(connection, account)
        if error:
            raise HTTPException(status_code=403, detail=error)

    if table == "users":
        business_error = _business_status_error(
            connection, account["business_id"] or 0
        )
        if business_error:
            raise HTTPException(status_code=403, detail=business_error)

        license_error = _business_license_error(
            connection, account["business_id"] or 0
        )
        if license_error:
            raise HTTPException(status_code=403, detail=license_error)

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
            "username=" + username + " app_type=" + app_type,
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
        "business_id, device_id, app_type, created_at, expires_at, revoked) "
        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0)",
        (
            hash_token(token),
            principal_type,
            account["id"],
            business_id,
            device_id,
            app_type,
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
        "LOGIN_SUCCESS", "auth", account["id"],
        "username=" + username + " app_type=" + app_type,
    )
    connection.commit()

    business_name = ""
    if business_id:
        business_row = connection.execute(
            "SELECT name FROM businesses WHERE id = ?", (business_id,)
        ).fetchone()
        if business_row:
            business_name = business_row["name"] or ""

    return {
        "token": token,
        "session_id": cursor.lastrowid,
        "principal_type": principal_type,
        "principal_id": account["id"],
        "business_id": business_id,
        "business_name": business_name,
        "username": username,
        "role": principal_type,
        "app_type": app_type,
    }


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
        "app_type": principal.get("app_type", ""),
        "permissions": sorted(principal["permissions"]),
    }

@router.post("/superadmin/change-credentials")
def change_super_admin_credentials(
    request: ChangeSuperAdminCredentialsRequest,
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    """
    Change the Super Admin username and password.
    
    Requires authentication as Super Admin.
    Verifies the current password before allowing changes.
    Updates the existing super_admin record (id=1).
    Revokes all existing sessions after successful change.
    
    Returns success or error message.
    """
    import hashlib
    import secrets
    
    # The current super_admin record (id=1)
    admin_row = connection.execute(
        "SELECT id, username, password_hash, salt FROM super_admin WHERE id = 1 LIMIT 1"
    ).fetchone()
    
    if not admin_row:
        raise HTTPException(
            status_code=404,
            detail="Super Admin account not found",
        )
    
    # Verify current password using the existing verify_password function
    from ..security import verify_password
    
    if not verify_password(
        request.current_password,
        admin_row["salt"],
        admin_row["password_hash"]
    ):
        raise HTTPException(
            status_code=401,
            detail="Current password is incorrect",
        )
    
    # Generate new salt and hash the new password
    # Use the same PBKDF2 implementation as the backend
    salt = new_salt()
    password_hash = hash_password(request.new_password, salt)
    
    # Update the existing Super Admin record (id=1 only)
    connection.execute(
        "UPDATE super_admin SET username = ?, password_hash = ?, salt = ?, updated_at = ? WHERE id = 1",
        (
            request.new_username.strip(),
            password_hash,
            salt,
            int(time.time()),
        ),
    )
    connection.commit()
    
    # Revoke all existing Super Admin sessions
    connection.execute(
        "UPDATE sessions SET revoked = 1 WHERE principal_type = 'SUPER_ADMIN'",
    )
    connection.commit()
    
    # Also revoke all tokens by hashing and checking (optional, but ensure clean state)
    # We'll just mark sessions as revoked
    
    return {"message": "Super Admin credentials updated successfully"}
