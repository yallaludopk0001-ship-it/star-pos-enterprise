"""FastAPI dependencies: database, authentication and authorization."""

import time
from typing import Optional

from fastapi import Depends, Header, HTTPException

from .database import connect, permission_codes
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
            "SELECT id, username, status, business_id, permissions, "
            "license_id, expiry_date FROM admins WHERE id = ?",
            (principal["id"],),
        ).fetchone()
        if not account or account["status"] != "ACTIVE":
            return None

        principal["username"] = account["username"]
        principal["business_id"] = account["business_id"] or 0
        principal["license_id"] = account["license_id"] or 0

        stored = (account["permissions"] or "").strip()
        if stored:
            principal["permissions"] = {
                code.strip() for code in stored.split(",") if code.strip()
            }
        else:
            principal["permissions"] = set(permission_codes(connection))

        # License must be active and not expired when one is assigned.
        if account["license_id"]:
            license_row = connection.execute(
                "SELECT status, expiry_date FROM licenses WHERE id = ?",
                (account["license_id"],),
            ).fetchone()
            if not license_row or license_row["status"] not in ("ACTIVE",):
                return None
            expiry = license_row["expiry_date"] or ""
            if expiry and expiry[:10] < time.strftime("%Y-%m-%d"):
                return None
        return principal

    if principal["type"] == "EMPLOYEE":
        account = connection.execute(
            "SELECT id, username, status, business_id FROM users WHERE id = ?",
            (principal["id"],),
        ).fetchone()
        if not account or account["status"] != "ACTIVE":
            return None

        principal["username"] = account["username"]
        principal["business_id"] = account["business_id"] or 0

        rows = connection.execute(
            "SELECT DISTINCT p.code FROM user_roles ur "
            "INNER JOIN role_permissions rp ON rp.role_id = ur.role_id "
            "INNER JOIN permissions p ON p.id = rp.permission_id "
            "WHERE ur.user_id = ?",
            (principal["id"],),
        ).fetchall()
        principal["permissions"] = {row["code"] for row in rows}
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
