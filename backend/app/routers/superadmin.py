"""Super Admin dashboard, platform reports and global settings."""

from fastapi import APIRouter, Depends

from ..database import get_setting, log_activity, now, set_setting
from ..deps import get_db, require_super_admin
from ..schemas import ChangePasswordRequest, SettingsUpdate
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


@router.get("/businesses")
def businesses(connection=Depends(get_db)):
    rows = connection.execute(
        "SELECT b.*, "
        "(SELECT COUNT(*) FROM branches br WHERE br.business_id = b.id) "
        "AS branch_count, "
        "(SELECT COUNT(*) FROM users u WHERE u.business_id = b.id) "
        "AS employee_count "
        "FROM businesses b ORDER BY b.id"
    ).fetchall()
    return [dict(row) for row in rows]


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
    from fastapi import HTTPException

    row = connection.execute(
        "SELECT password_hash, salt FROM super_admin WHERE id = 1"
    ).fetchone()

    if not verify_password(
        payload.old_password, row["salt"], row["password_hash"]
    ):
        raise HTTPException(
            status_code=400, detail="Current password is incorrect"
        )

    salt = new_salt()
    connection.execute(
        "UPDATE super_admin SET password_hash = ?, salt = ?, "
        "updated_at = ? WHERE id = 1",
        (hash_password(payload.new_password, salt), salt, now()),
    )
    connection.execute(
        "UPDATE sessions SET revoked = 1 WHERE principal_type = "
        "'SUPER_ADMIN'"
    )
    log_activity(
        connection, "SUPER_ADMIN", principal["id"], 0,
        "SUPER_ADMIN_PASSWORD_CHANGED", "super_admin", 1, None,
    )
    connection.commit()
    return {"message": "Password changed. Please login again."}
