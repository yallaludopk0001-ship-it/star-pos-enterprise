"""Super Admin management of Admin accounts (create/edit/status/...)."""

from fastapi import APIRouter, Depends, HTTPException

from ..database import (
    create_business,
    log_activity,
    now,
    permission_codes,
)
from ..deps import get_db, require_super_admin
from ..schemas import (
    AdminCreate,
    AdminUpdate,
    LicenseAssign,
    PasswordRequest,
    PermissionsRequest,
    StatusRequest,
)
from ..security import hash_password, new_salt

router = APIRouter(
    prefix="/api/admins",
    tags=["admins"],
    dependencies=[Depends(require_super_admin)],
)

VALID_STATUS = {"ACTIVE", "SUSPENDED", "DEACTIVATED"}


def _username_exists(connection, username):
    for table in ("super_admin", "admins", "users"):
        row = connection.execute(
            "SELECT 1 FROM " + table + " WHERE username = ? LIMIT 1",
            (username,),
        ).fetchone()
        if row:
            return True
    return False


def _admin_dict(connection, admin_id):
    row = connection.execute(
        "SELECT a.*, IFNULL(b.name, '') AS business_name, "
        "IFNULL(l.license_key, '') AS license_key "
        "FROM admins a "
        "LEFT JOIN businesses b ON b.id = a.business_id "
        "LEFT JOIN licenses l ON l.id = a.license_id "
        "WHERE a.id = ?",
        (admin_id,),
    ).fetchone()
    if not row:
        return None
    data = dict(row)
    data.pop("password_hash", None)
    data.pop("salt", None)
    return data


@router.post("", status_code=201)
def create_admin(payload: AdminCreate, connection=Depends(get_db)):
    username = payload.username.strip()

    if _username_exists(connection, username):
        raise HTTPException(status_code=409, detail="Username already exists")

    try:
        with connection:
            business_id = create_business(
                connection,
                payload.business_name,
                payload.business_address,
                payload.business_city,
                payload.phone,
            )

            branch = connection.execute(
                "INSERT INTO branches (code, name, business_id, created_at) "
                "VALUES (?, 'Main Branch', ?, ?)",
                ("BR-%d-001" % business_id, business_id, now()),
            )

            salt = new_salt()
            cursor = connection.execute(
                "INSERT INTO admins (username, display_name, email, phone, "
                "password_hash, salt, status, business_id, created_at, "
                "updated_at) VALUES (?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, ?)",
                (
                    username,
                    payload.display_name,
                    payload.email,
                    payload.phone,
                    hash_password(payload.password, salt),
                    salt,
                    business_id,
                    now(),
                    now(),
                ),
            )
            admin_id = cursor.lastrowid

            connection.execute(
                "UPDATE businesses SET owner_admin_id = ? WHERE id = ?",
                (admin_id, business_id),
            )

            log_activity(
                connection, "SUPER_ADMIN", 1, business_id,
                "ADMIN_CREATED", "admins", admin_id,
                "username=" + username,
            )
    except HTTPException:
        raise
    except Exception as exc:
        raise HTTPException(status_code=400, detail=str(exc))

    return _admin_dict(connection, admin_id)


@router.get("")
def list_admins(q: str = "", connection=Depends(get_db)):
    like = "%" + q.strip() + "%"
    rows = connection.execute(
        "SELECT a.id, a.username, a.display_name, a.email, a.phone, "
        "a.status, a.business_id, a.license_id, a.expiry_date, "
        "a.permissions, a.created_at, a.last_login_at, "
        "IFNULL(b.name, '') AS business_name, "
        "IFNULL(l.license_key, '') AS license_key "
        "FROM admins a "
        "LEFT JOIN businesses b ON b.id = a.business_id "
        "LEFT JOIN licenses l ON l.id = a.license_id "
        "WHERE ? = '' OR a.username LIKE ? OR a.display_name LIKE ? "
        "OR b.name LIKE ? ORDER BY a.id",
        (q.strip(), like, like, like),
    ).fetchall()
    return [dict(row) for row in rows]


@router.get("/{admin_id}")
def get_admin(admin_id: int, connection=Depends(get_db)):
    data = _admin_dict(connection, admin_id)
    if data is None:
        raise HTTPException(status_code=404, detail="Admin not found")
    return data


@router.patch("/{admin_id}")
def update_admin(
    admin_id: int,
    payload: AdminUpdate,
    connection=Depends(get_db),
):
    updated = connection.execute(
        "UPDATE admins SET display_name = ?, email = ?, phone = ?, "
        "updated_at = ? WHERE id = ?",
        (
            payload.display_name,
            payload.email,
            payload.phone,
            now(),
            admin_id,
        ),
    ).rowcount

    if not updated:
        raise HTTPException(status_code=404, detail="Admin not found")

    log_activity(
        connection, "SUPER_ADMIN", 1, 0,
        "ADMIN_UPDATED", "admins", admin_id, None,
    )
    connection.commit()
    return _admin_dict(connection, admin_id)


@router.post("/{admin_id}/status")
def set_status(
    admin_id: int,
    payload: StatusRequest,
    connection=Depends(get_db),
):
    status = payload.status.upper()
    if status not in VALID_STATUS:
        raise HTTPException(status_code=400, detail="Invalid status")

    updated = connection.execute(
        "UPDATE admins SET status = ?, updated_at = ? WHERE id = ?",
        (status, now(), admin_id),
    ).rowcount

    if not updated:
        raise HTTPException(status_code=404, detail="Admin not found")

    if status != "ACTIVE":
        connection.execute(
            "UPDATE sessions SET revoked = 1 "
            "WHERE principal_type IN ('BUSINESS_ADMIN', 'ADMIN') AND principal_id = ?",
            (admin_id,),
        )

    log_activity(
        connection, "SUPER_ADMIN", 1, 0,
        "ADMIN_" + status, "admins", admin_id, None,
    )
    connection.commit()
    return {"message": "Admin " + status}


@router.post("/{admin_id}/reset-password")
def reset_password(
    admin_id: int,
    payload: PasswordRequest,
    connection=Depends(get_db),
):
    salt = new_salt()
    updated = connection.execute(
        "UPDATE admins SET password_hash = ?, salt = ?, "
        "failed_attempts = 0, locked_until = 0, updated_at = ? WHERE id = ?",
        (hash_password(payload.password, salt), salt, now(), admin_id),
    ).rowcount

    if not updated:
        raise HTTPException(status_code=404, detail="Admin not found")

    connection.execute(
        "UPDATE sessions SET revoked = 1 "
        "WHERE principal_type IN ('BUSINESS_ADMIN', 'ADMIN') AND principal_id = ?",
        (admin_id,),
    )
    log_activity(
        connection, "SUPER_ADMIN", 1, 0,
        "ADMIN_PASSWORD_RESET", "admins", admin_id, None,
    )
    connection.commit()
    return {"message": "Password reset"}


@router.put("/{admin_id}/permissions")
def set_permissions(
    admin_id: int,
    payload: PermissionsRequest,
    connection=Depends(get_db),
):
    valid = set(permission_codes(connection))
    requested = payload.permissions or []

    invalid = [code for code in requested if code not in valid]
    if invalid:
        raise HTTPException(
            status_code=400,
            detail="Unknown permissions: " + ", ".join(invalid),
        )

    stored = None
    if requested and set(requested) != valid:
        stored = ",".join(sorted(set(requested)))

    updated = connection.execute(
        "UPDATE admins SET permissions = ?, updated_at = ? WHERE id = ?",
        (stored, now(), admin_id),
    ).rowcount

    if not updated:
        raise HTTPException(status_code=404, detail="Admin not found")

    log_activity(
        connection, "SUPER_ADMIN", 1, 0,
        "ADMIN_PERMISSIONS_CHANGED", "admins", admin_id,
        "full" if stored is None else stored,
    )
    connection.commit()
    return {"message": "Permissions saved", "full_access": stored is None}


@router.post("/{admin_id}/license")
def assign_license(
    admin_id: int,
    payload: LicenseAssign,
    connection=Depends(get_db),
):
    admin = connection.execute(
        "SELECT business_id FROM admins WHERE id = ?", (admin_id,)
    ).fetchone()

    if not admin:
        raise HTTPException(status_code=404, detail="Admin not found")

    license_row = connection.execute(
        "SELECT * FROM licenses WHERE id = ?", (payload.license_id,)
    ).fetchone()

    if not license_row:
        raise HTTPException(status_code=404, detail="License not found")

    if license_row["admin_id"] not in (None, 0, admin_id):
        raise HTTPException(
            status_code=409, detail="License assigned to another Admin"
        )

    with connection:
        connection.execute(
            "UPDATE licenses SET admin_id = ?, business_id = ?, "
            "status = 'ACTIVE', activation_date = COALESCE(activation_date, ?), "
            "expiry_date = COALESCE(?, expiry_date), updated_at = ? "
            "WHERE id = ?",
            (
                admin_id,
                admin["business_id"],
                now(),
                payload.expiry_date or None,
                now(),
                payload.license_id,
            ),
        )
        connection.execute(
            "UPDATE admins SET license_id = ?, expiry_date = "
            "COALESCE(?, expiry_date), updated_at = ? WHERE id = ?",
            (payload.license_id, payload.expiry_date or None,
             now(), admin_id),
        )
        log_activity(
            connection, "SUPER_ADMIN", 1, admin["business_id"],
            "LICENSE_ASSIGNED", "licenses", payload.license_id,
            "admin_id=" + str(admin_id),
        )

    return {"message": "License assigned"}


@router.delete("/{admin_id}/license")
def remove_license(admin_id: int, connection=Depends(get_db)):
    admin = connection.execute(
        "SELECT license_id FROM admins WHERE id = ?", (admin_id,)
    ).fetchone()

    if not admin:
        raise HTTPException(status_code=404, detail="Admin not found")

    with connection:
        if admin["license_id"]:
            connection.execute(
                "UPDATE licenses SET admin_id = NULL, business_id = NULL, "
                "status = 'UNUSED', updated_at = ? WHERE id = ?",
                (now(), admin["license_id"]),
            )
        connection.execute(
            "UPDATE admins SET license_id = NULL, expiry_date = NULL, "
            "updated_at = ? WHERE id = ?",
            (now(), admin_id),
        )
        log_activity(
            connection, "SUPER_ADMIN", 1, 0,
            "LICENSE_REMOVED", "admins", admin_id, None,
        )

    return {"message": "License removed"}
