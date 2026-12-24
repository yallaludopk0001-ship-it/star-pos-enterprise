"""FastAPI dependencies: database, authentication and authorization."""

import time
from typing import Optional

from fastapi import Depends, Header, HTTPException

from .database import connect, get_setting, permission_codes
from .security import hash_token, is_locked


def get_db():
    connection = connect()
    try:
        yield connection
    finally:
        connection.close()


# Every app type is bound to exactly one principal role on the server.
APP_TYPE_ROLES = {
    "superadmin": "SUPER_ADMIN",
    "business": "BUSINESS_ADMIN",
    "employee": "EMPLOYEE",
}

# Earlier server versions stored a Business Admin session as "ADMIN".
LEGACY_ROLE_ALIASES = {"ADMIN": "BUSINESS_ADMIN"}


def normalize_role(role):
    return LEGACY_ROLE_ALIASES.get(role, role)


def _license_error(connection, admin):
    """Returns an error string when an assigned license is unusable."""
    expiry = (admin["expiry_date"] or "")[:10]
    if expiry and expiry < time.strftime("%Y-%m-%d"):
        return "License expired"

    license_id = admin["license_id"] or 0
    if not license_id:
        if get_setting(connection, "license_enforcement", "0") == "1":
            return "No license assigned"
        return None

    row = connection.execute(
        "SELECT status, expiry_date, business_id FROM licenses WHERE id = ?",
        (license_id,),
    ).fetchone()
    if not row:
        return "License not found"
    status = (row["status"] or "").upper()
    if status == "REVOKED":
        return "License revoked"
    if status == "SUSPENDED":
        return "License suspended"
    if status == "EXPIRED":
        return "License expired"
    if status != "ACTIVE":
        return "License is not active"
    lic_expiry = (row["expiry_date"] or "")[:10]
    if lic_expiry and lic_expiry < time.strftime("%Y-%m-%d"):
        return "License expired"
    return None


def _business_status_error(connection, business_id):
    if not business_id:
        return "No business assigned"
    row = connection.execute(
        "SELECT status FROM businesses WHERE id = ?", (business_id,)
    ).fetchone()
    if not row:
        return "Business not found"
    status = (row["status"] or "").upper()
    if status != "ACTIVE":
        return "Business is " + status.lower()
    return None


def _business_license_error(connection, business_id):
    """License check for an employee session through the business owner."""
    owner = connection.execute(
        "SELECT id, license_id, expiry_date FROM admins "
        "WHERE business_id = ? ORDER BY CASE WHEN license_id IS NOT NULL "
        "THEN 0 ELSE 1 END, id LIMIT 1",
        (business_id,),
    ).fetchone()
    if owner:
        return _license_error(connection, owner)
    if get_setting(connection, "license_enforcement", "0") == "1":
        return "No license assigned"
    return None


def _device_error(connection, row, admin_id, license_id):
    device_id = row["device_id"] if "device_id" in row.keys() else None
    if not device_id:
        return None
    device = connection.execute(
        "SELECT admin_id, license_id, status FROM registered_devices "
        "WHERE device_id = ?",
        (device_id,),
    ).fetchone()
    if not device:
        return "Device is not registered"
    if (device["status"] or "").upper() != "ACTIVE":
        return "This device is blocked"
    if device["admin_id"] not in (None, 0, admin_id):
        return "Device registered to another Admin"
    if device["license_id"] and license_id and device["license_id"] != license_id:
        return "Device registered to another license"
    return None


def _principal_dict(connection, row):
    principal_type = normalize_role(row["principal_type"])
    session_app_type = (
        row["app_type"] if "app_type" in row.keys() else None
    )

    # A session token is only valid for the app that requested it.
    if session_app_type:
        expected_role = APP_TYPE_ROLES.get(session_app_type)
        if expected_role != principal_type:
            return None
    else:
        # Sessions created before app_type existed cannot be replayed in a
        # different app; require the app type for new sessions.
        return None

    principal = {
        "type": principal_type,
        "id": row["principal_id"],
        "business_id": row["business_id"] or 0,
        "username": "",
        "permissions": set(),
        "license_id": 0,
        "session_id": row["id"],
        "app_type": session_app_type or "",
    }

    if principal["type"] == "SUPER_ADMIN":
        account = connection.execute(
            "SELECT id, username FROM super_admin WHERE id = ?",
            (principal["id"],),
        ).fetchone()
        if not account:
            return None
        principal["username"] = account["username"]
        principal["permissions"] = set(permission_codes(connection))
        return principal

    if principal["type"] == "BUSINESS_ADMIN":
        account = connection.execute(
            "SELECT id, username, display_name, email, phone, status, "
            "business_id, permissions, license_id, expiry_date, role, "
            "app_type FROM admins WHERE id = ?",
            (principal["id"],),
        ).fetchone()
        if not account or (account["status"] or "").upper() != "ACTIVE":
            return None
        if normalize_role(account["role"] or "BUSINESS_ADMIN") != "BUSINESS_ADMIN":
            return None
        if (account["app_type"] or "business").strip().lower() != "business":
            return None

        business_id = account["business_id"] or 0
        if _business_status_error(connection, business_id) is not None:
            return None
        if _license_error(connection, account) is not None:
            return None
        if _device_error(
            connection, row, account["id"], account["license_id"] or 0
        ) is not None:
            return None

        principal["username"] = account["username"]
        principal["display_name"] = account["display_name"] or ""
        principal["email"] = account["email"] or ""
        principal["phone"] = account["phone"] or ""
        principal["business_id"] = business_id
        principal["license_id"] = account["license_id"] or 0

        stored = (account["permissions"] or "").strip()
        if stored:
            principal["permissions"] = {
                code.strip() for code in stored.split(",") if code.strip()
            }
        else:
            principal["permissions"] = set(permission_codes(connection))
        return principal

    if principal["type"] == "EMPLOYEE":
        account = connection.execute(
            "SELECT id, username, display_name, employee_id, status, "
            "business_id, permissions FROM users WHERE id = ?",
            (principal["id"],),
        ).fetchone()
        if not account or (account["status"] or "").upper() != "ACTIVE":
            return None

        business_id = account["business_id"] or 0
        if _business_status_error(connection, business_id) is not None:
            return None
        if _business_license_error(connection, business_id) is not None:
            return None

        principal["username"] = account["username"]
        principal["display_name"] = account["display_name"] or ""
        principal["employee_id"] = account["employee_id"] or ""
        principal["business_id"] = business_id

        rows = connection.execute(
            "SELECT DISTINCT p.code FROM user_roles ur "
            "INNER JOIN role_permissions rp ON rp.role_id = ur.role_id "
            "INNER JOIN permissions p ON p.id = rp.permission_id "
            "WHERE ur.user_id = ?",
            (principal["id"],),
        ).fetchall()
        permissions = {row["code"] for row in rows}
        direct = (account["permissions"] or "").strip()
        if direct:
            permissions |= {
                code.strip() for code in direct.split(",") if code.strip()
            }
        principal["permissions"] = permissions
        return principal

    return None


def current_principal(
    authorization: Optional[str] = Header(None),
    connection=Depends(get_db),
):
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(status_code=401, detail="Missing bearer token")

    token = authorization.split(" ", 1)[1].strip()

    row = connection.execute(
        "SELECT * FROM sessions WHERE token_hash = ? AND revoked = 0 "
        "LIMIT 1",
        (hash_token(token),),
    ).fetchone()

    if not row or int(row["expires_at"]) < int(time.time()):
        raise HTTPException(status_code=401, detail="Invalid or expired token")

    principal = _principal_dict(connection, row)
    if principal is None:
        raise HTTPException(
            status_code=401,
            detail="Session is not valid for this app or account/license inactive",
        )

    return principal


def require_super_admin(principal=Depends(current_principal)):
    if principal["type"] != "SUPER_ADMIN":
        raise HTTPException(status_code=403, detail="Super Admin only")
    return principal


def require_admin(principal=Depends(current_principal)):
    if principal["type"] != "BUSINESS_ADMIN":
        raise HTTPException(
            status_code=403, detail="Business Admin only"
        )
    return principal


def require_employee(principal=Depends(current_principal)):
    if principal["type"] != "EMPLOYEE":
        raise HTTPException(status_code=403, detail="Employee only")
    return principal


def require_business(principal=Depends(current_principal)):
    if principal["business_id"] <= 0:
        raise HTTPException(status_code=403, detail="No business context")
    return principal


def require_permission(code):
    def dependency(principal=Depends(current_principal)):
        if code not in principal["permissions"]:
            raise HTTPException(
                status_code=403,
                detail="Permission required: " + code,
            )
        if principal["business_id"] <= 0:
            raise HTTPException(status_code=403, detail="No business context")
        return principal

    return dependency
