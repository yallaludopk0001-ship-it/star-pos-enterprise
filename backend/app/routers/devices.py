"""Registered devices: list, block/revoke, register."""

from fastapi import APIRouter, Depends, HTTPException

from ..database import log_activity, now
from ..deps import current_principal, get_db, require_super_admin
from ..schemas import DeviceRegister

router = APIRouter(prefix="/api/devices", tags=["devices"])
VALID_STATUS = {"ACTIVE", "BLOCKED", "REVOKED"}


@router.get("")
def list_devices(
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    rows = connection.execute(
        "SELECT d.*, IFNULL(a.display_name, '') AS admin_name, "
        "IFNULL(l.license_key, '') AS license_key "
        "FROM registered_devices d "
        "LEFT JOIN admins a ON a.id = d.admin_id "
        "LEFT JOIN licenses l ON l.id = d.license_id "
        "ORDER BY d.id DESC"
    ).fetchall()
    return [dict(row) for row in rows]


@router.patch("/{device_row_id}/status")
def set_status(
    device_row_id: int,
    payload: dict,
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    status = str(payload.get("status", "")).upper()
    if status not in VALID_STATUS:
        raise HTTPException(status_code=400, detail="Invalid status")

    updated = connection.execute(
        "UPDATE registered_devices SET status = ?, last_seen_at = ? "
        "WHERE id = ?",
        (status, now(), device_row_id),
    ).rowcount

    if not updated:
        raise HTTPException(status_code=404, detail="Device not found")

    log_activity(
        connection, "SUPER_ADMIN", principal["id"], 0,
        "DEVICE_" + status, "registered_devices", device_row_id, None,
    )
    connection.commit()
    return {"message": "Device " + status}


@router.post("/register")
def register(
    payload: DeviceRegister,
    principal=Depends(current_principal),
    connection=Depends(get_db),
):
    if principal["type"] != "BUSINESS_ADMIN":
        raise HTTPException(
            status_code=403, detail="Business Admin device registration only"
        )

    license_row = connection.execute(
        "SELECT * FROM licenses WHERE license_key = ?",
        (payload.license_key.strip().upper(),),
    ).fetchone()

    if not license_row:
        raise HTTPException(status_code=404, detail="License not found")

    if license_row["admin_id"] not in (None, 0, principal["id"]):
        raise HTTPException(
            status_code=409, detail="License belongs to another Admin"
        )

    if license_row["status"] not in ("ACTIVE", "UNUSED"):
        raise HTTPException(status_code=403, detail="License not active")

    existing = connection.execute(
        "SELECT * FROM registered_devices WHERE device_id = ?",
        (payload.device_id,),
    ).fetchone()

    if existing:
        if existing["status"] in ("BLOCKED", "REVOKED"):
            raise HTTPException(
                status_code=403,
                detail="Device is " + existing["status"].lower(),
            )
        if existing["admin_id"] and existing["admin_id"] != principal["id"]:
            raise HTTPException(
                status_code=409,
                detail="Device registered to another Admin",
            )
        connection.execute(
            "UPDATE registered_devices SET admin_id = ?, license_id = ?, "
            "device_name = ?, app_version = ?, last_seen_at = ? WHERE id = ?",
            (
                principal["id"],
                license_row["id"],
                payload.device_name,
                payload.app_version,
                now(),
                existing["id"],
            ),
        )
        connection.commit()
        return {"message": "Device updated", "device_row_id": existing["id"]}

    active = connection.execute(
        "SELECT COUNT(*) c FROM registered_devices "
        "WHERE license_id = ? AND status = 'ACTIVE'",
        (license_row["id"],),
    ).fetchone()["c"]

    if active >= license_row["max_devices"]:
        raise HTTPException(
            status_code=403,
            detail="Device limit reached for this license",
        )

    cursor = connection.execute(
        "INSERT INTO registered_devices (device_id, admin_id, license_id, "
        "device_name, app_version, status, registered_at, last_seen_at) "
        "VALUES (?, ?, ?, ?, ?, 'ACTIVE', ?, ?)",
        (
            payload.device_id,
            principal["id"],
            license_row["id"],
            payload.device_name,
            payload.app_version,
            now(),
            now(),
        ),
    )
    log_activity(
        connection, "BUSINESS_ADMIN", principal["id"],
        principal["business_id"],
        "DEVICE_REGISTERED", "registered_devices", cursor.lastrowid,
        payload.device_id,
    )
    connection.commit()
    return {"message": "Device registered", "device_row_id": cursor.lastrowid}
