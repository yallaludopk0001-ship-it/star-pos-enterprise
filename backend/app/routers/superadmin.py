"""Super Admin dashboard, platform reports and global settings."""

from fastapi import APIRouter, Depends, HTTPException

from ..database import get_setting, log_activity, now, set_setting
from ..deps import get_db, require_super_admin
from ..schemas import (
    BusinessCreate,
    BusinessUpdate,
    ChangePasswordRequest,
    ChangeSuperAdminCredentialsRequest,
    SettingsUpdate,
    StatusRequest,
)
from ..security import hash_password, new_salt, verify_password

router = APIRouter(
    prefix="/api/superadmin",
    tags=["superadmin"],
    dependencies=[Depends(require_super_admin)],
)


def _count(connection, sql, args=()):
    return connection.execute(sql, args).fetchone()[0]


@router.get("/dashboard")
def dashboard(connection=Depends(get_db)):
    today = now()[:10]

    return {
        "total_admins": _count(connection, "SELECT COUNT(*) FROM admins"),
        "active_admins": _count(
            connection,
            "SELECT COUNT(*) FROM admins WHERE status = 'ACTIVE'",
        ),
        "suspended_admins": _count(
            connection,
            "SELECT COUNT(*) FROM admins WHERE status = 'SUSPENDED'",
        ),
        "total_users": _count(connection, "SELECT COUNT(*) FROM users"),
        "total_businesses": _count(
            connection, "SELECT COUNT(*) FROM businesses"
        ),
        "total_branches": _count(
            connection, "SELECT COUNT(*) FROM branches"
        ),
        "total_applications": _count(
            connection, "SELECT COUNT(*) FROM registered_devices"
        ),
        "active_licenses": _count(
            connection,
            "SELECT COUNT(*) FROM licenses WHERE status = 'ACTIVE' "
            "AND (expiry_date IS NULL OR expiry_date = '' "
            "OR substr(expiry_date, 1, 10) >= ?)",
            (today,),
        ),
        "expired_licenses": _count(
            connection,
            "SELECT COUNT(*) FROM licenses WHERE status = 'EXPIRED' "
            "OR (expiry_date IS NOT NULL AND expiry_date != '' "
            "AND substr(expiry_date, 1, 10) < ?)",
            (today,),
        ),
    }


@router.get("/activity")
def activity(limit: int = 50, connection=Depends(get_db)):
    limit = max(1, min(limit, 500))
    rows = connection.execute(
        "SELECT al.*, IFNULL(b.name, '') AS business_name "
        "FROM activity_logs al "
        "LEFT JOIN businesses b ON b.id = al.business_id "
        "ORDER BY al.id DESC LIMIT ?",
        (limit,),
    ).fetchall()
    return [dict(row) for row in rows]


def _business_dict(connection, business_id):
    row = connection.execute(
        "SELECT b.*, "
        "(SELECT COUNT(*) FROM branches br WHERE br.business_id = b.id) "
        "AS branch_count, "
        "(SELECT COUNT(*) FROM warehouses w WHERE w.business_id = b.id) "
        "AS warehouse_count, "
        "(SELECT COUNT(*) FROM users u WHERE u.business_id = b.id) "
        "AS employee_count "
        "FROM businesses b WHERE b.id = ?",
        (business_id,),
    ).fetchone()
    if not row:
        return None
    data = dict(row)
    admin = connection.execute(
        "SELECT id, username, display_name, status, license_id, expiry_date, "
        "employee_creation_unlocked "
        "FROM admins WHERE business_id = ? ORDER BY id LIMIT 1",
        (business_id,),
    ).fetchone()
    data["admin"] = dict(admin) if admin else None
    license_row = None
    admin_id = admin["id"] if admin else None
    if admin:
        license_row = connection.execute(
            "SELECT id, business_id, license_key, status, expiry_date, "
            "max_devices FROM licenses WHERE id = ? OR business_id = ? "
            "ORDER BY id LIMIT 1",
            (admin["license_id"] or 0, business_id),
        ).fetchone()
    data["license"] = dict(license_row) if license_row else None
    return data


@router.get("/businesses")
def businesses(connection=Depends(get_db)):
    rows = connection.execute(
        "SELECT b.id FROM businesses b ORDER BY b.id"
    ).fetchall()
    return [_business_dict(connection, row["id"]) for row in rows]


@router.post("/businesses", status_code=201)
def create_business_endpoint(
    payload: BusinessCreate,
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    from ..database import create_business

    status = (payload.status or "ACTIVE").strip().upper()
    if status not in ("ACTIVE", "SUSPENDED", "DEACTIVATED"):
        raise HTTPException(status_code=400, detail="Invalid business status")
    with connection:
        business_id = create_business(
            connection,
            payload.name.strip(),
            payload.address,
            payload.city,
            payload.phone,
        )
        connection.execute(
            "UPDATE businesses SET status = ? WHERE id = ?",
            (status, business_id),
        )
        log_activity(
            connection, "SUPER_ADMIN", principal["id"], business_id,
            "BUSINESS_CREATED", "businesses", business_id,
            payload.name.strip(),
        )
    return _business_dict(connection, business_id)


@router.get("/businesses/{business_id}")
def get_business(
    business_id: int,
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    data = _business_dict(connection, business_id)
    if data is None:
        raise HTTPException(status_code=404, detail="Business not found")
    return data


@router.patch("/businesses/{business_id}")
def update_business(
    business_id: int,
    payload: BusinessUpdate,
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    business = connection.execute(
        "SELECT * FROM businesses WHERE id = ?", (business_id,)
    ).fetchone()
    if not business:
        raise HTTPException(status_code=404, detail="Business not found")

    data = payload.dict(exclude_unset=True)
    sets = []
    values = []
    for field in ("name", "address", "city", "phone"):
        if field in data:
            value = data[field]
            if field == "name" and (value is None or not str(value).strip()):
                raise HTTPException(
                    status_code=400, detail="Business name is required"
                )
            sets.append(field + " = ?")
            values.append(value.strip() if isinstance(value, str) else value)

    if "status" in data and data["status"] is not None:
        status = str(data["status"]).strip().upper()
        if status not in ("ACTIVE", "SUSPENDED", "DEACTIVATED"):
            raise HTTPException(
                status_code=400, detail="Invalid business status"
            )
        sets.append("status = ?")
        values.append(status)
        if status != "ACTIVE":
            connection.execute(
                "UPDATE sessions SET revoked = 1 WHERE business_id = ? "
                "AND principal_type IN ('BUSINESS_ADMIN', 'ADMIN', 'EMPLOYEE')",
                (business_id,),
            )

    if sets:
        values.append(business_id)
        connection.execute(
            "UPDATE businesses SET " + ", ".join(sets) + " WHERE id = ?",
            tuple(values),
        )
        log_activity(
            connection, "SUPER_ADMIN", principal["id"], business_id,
            "BUSINESS_UPDATED", "businesses", business_id, None,
        )
        connection.commit()
    return _business_dict(connection, business_id)


@router.post("/businesses/{business_id}/status")
def set_business_status(
    business_id: int,
    payload: StatusRequest,
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    status = payload.status.strip().upper()
    if status not in ("ACTIVE", "SUSPENDED", "DEACTIVATED"):
        raise HTTPException(status_code=400, detail="Invalid status")

    business = connection.execute(
        "SELECT id FROM businesses WHERE id = ?", (business_id,)
    ).fetchone()
    if not business:
        raise HTTPException(status_code=404, detail="Business not found")

    with connection:
        connection.execute(
            "UPDATE businesses SET status = ? WHERE id = ?",
            (status, business_id),
        )
        if status != "ACTIVE":
            connection.execute(
                "UPDATE sessions SET revoked = 1 WHERE business_id = ? "
                "AND principal_type IN ('BUSINESS_ADMIN', 'ADMIN', 'EMPLOYEE')",
                (business_id,),
            )
        log_activity(
            connection, "SUPER_ADMIN", principal["id"], business_id,
            "BUSINESS_" + status, "businesses", business_id, None,
        )
    return {"message": "Business " + status}


@router.get("/admins/{admin_id}/employee-creation")
def get_employee_creation_setting(
    admin_id: int, principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    row = connection.execute(
        "SELECT id, username, business_id, employee_creation_unlocked FROM admins WHERE id = ?",
        (admin_id,),
    ).fetchone()
    if not row:
        raise HTTPException(status_code=404, detail="Admin not found")
    return {"admin_id": row["id"], "username": row["username"],
            "business_id": row["business_id"],
            "unlocked": bool(row["employee_creation_unlocked"])}


@router.put("/admins/{admin_id}/employee-creation")
def set_employee_creation_setting(
    admin_id: int, payload: StatusRequest,
    principal=Depends(require_super_admin), connection=Depends(get_db),
):
    status = payload.status.strip().upper()
    if status not in ("LOCKED", "UNLOCKED"):
        raise HTTPException(status_code=400, detail="Status must be LOCKED or UNLOCKED")
    row = connection.execute(
        "SELECT id, username, business_id FROM admins WHERE id = ?", (admin_id,)
    ).fetchone()
    if not row:
        raise HTTPException(status_code=404, detail="Admin not found")
    unlocked = 1 if status == "UNLOCKED" else 0
    with connection:
        connection.execute(
            "UPDATE admins SET employee_creation_unlocked = ?, updated_at = ? WHERE id = ?",
            (unlocked, now(), admin_id),
        )
        log_activity(
            connection, "SUPER_ADMIN", principal["id"], row["business_id"],
            "EMPLOYEE_CREATION_" + status, "admins", admin_id, row["username"],
        )
    return {"admin_id": admin_id, "username": row["username"],
            "unlocked": bool(unlocked), "status": status}


@router.get("/settings")
def settings(connection=Depends(get_db)):
    return {
        "license_enforcement": get_setting(
            connection, "license_enforcement", "0"
        ) == "1",
    }


@router.put("/settings")
def update_settings(
    payload: SettingsUpdate,
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    if payload.license_enforcement is not None:
        set_setting(
            connection,
            "license_enforcement",
            "1" if payload.license_enforcement else "0",
        )
        log_activity(
            connection, "SUPER_ADMIN", principal["id"], 0,
            "SETTING_CHANGED", "platform_settings", None,
            "license_enforcement=" + str(payload.license_enforcement),
        )
        connection.commit()
    return settings(connection)


@router.post("/password")
def change_password(
    payload: ChangePasswordRequest,
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    row = connection.execute(
        "SELECT username, password_hash, salt FROM super_admin WHERE id = 1"
    ).fetchone()
    if not row:
        raise HTTPException(
            status_code=404, detail="Super Admin account not found"
        )

    if not verify_password(
        payload.old_password, row["salt"], row["password_hash"]
    ):
        raise HTTPException(
            status_code=400, detail="Current password is incorrect"
        )

    new_username = (
        payload.new_username.strip()
        if payload.new_username is not None
        and payload.new_username.strip()
        else None
    )
    new_password = payload.new_password
    if new_username is None and not new_password:
        raise HTTPException(
            status_code=400,
            detail="Provide a new username or new password",
        )
    if new_username is not None and len(new_username) < 3:
        raise HTTPException(
            status_code=400,
            detail="Username must be at least 3 characters",
        )
    if new_username is not None and new_username != row["username"]:
        conflict = connection.execute(
            "SELECT id FROM admins WHERE username = ? "
            "UNION SELECT id FROM users WHERE username = ? LIMIT 1",
            (new_username, new_username),
        ).fetchone()
        if conflict:
            raise HTTPException(
                status_code=409,
                detail="Username is already used by another account",
            )

    sets = ["updated_at = ?"]
    values = [now()]
    if new_password:
        salt = new_salt()
        sets.extend(["password_hash = ?", "salt = ?"])
        values.extend([hash_password(new_password, salt), salt])
    if new_username is not None:
        sets.append("username = ?")
        values.append(new_username)
    values.append(1)

    connection.execute(
        "UPDATE super_admin SET " + ", ".join(sets) + " WHERE id = ?",
        tuple(values),
    )
    connection.execute(
        "UPDATE sessions SET revoked = 1 WHERE principal_type = "
        "'SUPER_ADMIN'"
    )
    log_activity(
        connection, "SUPER_ADMIN", principal["id"], 0,
        "SUPER_ADMIN_CREDENTIALS_CHANGED", "super_admin", 1, None,
    )
    connection.commit()
    return {
        "message": "Super Admin credentials updated successfully",
        "username": new_username or row["username"],
    }


@router.post("/credentials")
def change_super_admin_credentials(
    payload: ChangeSuperAdminCredentialsRequest,
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    row = connection.execute(
        "SELECT username, password_hash, salt FROM super_admin "
        "WHERE id = 1 LIMIT 1"
    ).fetchone()
    if not row:
        raise HTTPException(
            status_code=404, detail="Super Admin account not found"
        )
    if not verify_password(
        payload.current_password, row["salt"], row["password_hash"]
    ):
        raise HTTPException(
            status_code=400, detail="Current password is incorrect"
        )

    new_username = payload.new_username.strip()
    conflict = connection.execute(
        "SELECT id FROM admins WHERE username = ? "
        "UNION SELECT id FROM users WHERE username = ? LIMIT 1",
        (new_username, new_username),
    ).fetchone()
    if conflict:
        raise HTTPException(
            status_code=409,
            detail="Username is already used by another account",
        )

    salt = new_salt()
    connection.execute(
        "UPDATE super_admin SET username = ?, password_hash = ?, "
        "salt = ?, updated_at = ? WHERE id = 1",
        (
            new_username,
            hash_password(payload.new_password, salt),
            salt,
            now(),
        ),
    )
    connection.execute(
        "UPDATE sessions SET revoked = 1 WHERE principal_type = "
        "'SUPER_ADMIN'"
    )
    log_activity(
        connection, "SUPER_ADMIN", principal["id"], 0,
        "SUPER_ADMIN_CREDENTIALS_CHANGED", "super_admin", 1, None,
    )
    connection.commit()
    return {"message": "Super Admin credentials updated successfully"}
