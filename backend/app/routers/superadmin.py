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
from ..schemas import ChangePasswordRequest, ChangeSuperAdminCredentialsRequest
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

router = APIRouter(prefix="/api/superadmin", tags=["superadmin"])


def _register_device(connection, admin, device_id):
    if not device_id:
        return None


def _account_in_other_apps(connection, username, current_table):
    """Finds an existing username in another account table for a clear error."""
    for app_type in ("superadmin", "business", "employee"):
        spec = {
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
                "app_type": "employee",
            },
        }[app_type]

        row = connection.execute(
            "SELECT * FROM " + spec["table"] + " WHERE username = ? LIMIT 1",
            (username,),
        ).fetchone()
        if row:
            return spec, row
    return None, None


@router.post("/password", status_code=201)
def change_password(
    payload: ChangePasswordRequest,
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    """Change Super Admin username and/or password.
    
    Requires authentication as Super Admin.
    Verifies the current password before allowing changes.
    Updates the existing super_admin record (id=1).
    Revokes all existing sessions after successful change.
    
    Parameters:
    - old_password: Current password
    - new_password: New password (6+ characters)
    - new_username: New username (3+ characters, optional)
    
    Returns success or error message.
    """
    # The current super_admin record (id=1)
    row = connection.execute(
        "SELECT password_hash, salt, username FROM super_admin WHERE id = 1 LIMIT 1"
    ).fetchone()

    if not row:
        raise HTTPException(
            status_code=404, detail="Super Admin account not found"
        )

    # Verify current password
    if not verify_password(
        payload.old_password, row["salt"], row["password_hash"]
    ):
        raise HTTPException(
            status_code=400, detail="Current password is incorrect"
        )

    new_username = payload.new_username
    new_salt = new_salt()
    new_hash = hash_password(payload.new_password, new_salt)

    # Build the UPDATE query dynamically
    update_parts = ["password_hash = ?, salt = ?, updated_at = ?"]
    update_values = [new_hash, new_salt, now()]

    if new_username is not None and new_username.strip() != "":
        update_parts.append("username = ?")
        update_values.append(new_username.strip())

    connection.execute(
        f"UPDATE super_admin SET {', '.join(update_parts)} WHERE id = 1",
        tuple(update_values),
    )

    # Revoke all existing Super Admin sessions
    connection.execute(
        "UPDATE sessions SET revoked = 1 WHERE principal_type = 'SUPER_ADMIN'"
    )
    connection.commit()

    # Log the credential change
    log_activity(
        connection, "SUPER_ADMIN", principal["id"], 0,
        "SUPER_ADMIN_CREDENTIALS_CHANGED", "super_admin", 1, None,
    )

    return {"message": "Super Admin credentials updated successfully"}


@router.post("/credentials")
def change_super_admin_credentials(
    payload: ChangeSuperAdminCredentialsRequest,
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
    # The current super_admin record (id=1)
    row = connection.execute(
        "SELECT password_hash, salt FROM super_admin WHERE id = 1 LIMIT 1"
    ).fetchone()

    if not row:
        raise HTTPException(
            status_code=404, detail="Super Admin account not found"
        )

    # Verify current password
    if not verify_password(
        payload.current_password, row["salt"], row["password_hash"]
    ):
        raise HTTPException(
            status_code=400, detail="Current password is incorrect"
        )

    # Generate new salt and hash the new password
    new_salt = new_salt()
    new_hash = hash_password(payload.new_password, new_salt)

    # Update the existing Super Admin record (id=1 only)
    connection.execute(
        "UPDATE super_admin SET username = ?, password_hash = ?, salt = ?, updated_at = ? WHERE id = 1",
        (
            payload.new_username.strip(),
            new_hash,
            new_salt,
            now(),
        ),
    )
    connection.commit()

    # Revoke all existing Super Admin sessions
    connection.execute(
        "UPDATE sessions SET revoked = 1 WHERE principal_type = 'SUPER_ADMIN'"
    )
    connection.commit()

    return {"message": "Super Admin credentials updated successfully"}
