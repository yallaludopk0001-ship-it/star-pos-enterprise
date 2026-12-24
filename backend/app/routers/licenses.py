"""License keys: generation, status and validation."""

import hashlib
import hmac
import secrets
import time

from fastapi import APIRouter, Depends, HTTPException

from ..database import log_activity, now
from ..deps import current_principal, get_db, require_super_admin
from ..schemas import LicenseActivate, LicenseCreate, LicenseValidate

router = APIRouter(prefix="/api/licenses", tags=["licenses"])

ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
CHECKSUM_SECRET = b"STARPOS-LICENSE-V1-9f2c41d7a8b3e650"


def _checksum(body):
    digest = hmac.new(
        CHECKSUM_SECRET, body.encode("utf-8"), hashlib.sha256
    ).digest()
    return "".join(ALPHABET[byte % len(ALPHABET)] for byte in digest[:4])


def generate_key():
    body = "STAR-" + "-".join(
        "".join(secrets.choice(ALPHABET) for _ in range(4))
        for _ in range(3)
    )
    return body + "-" + _checksum(body)


def is_valid_format(key):
    if not key:
        return False
    value = key.strip().upper()
    parts = value.split("-")
    if len(parts) != 5 or parts[0] != "STAR":
        return False
    if any(len(part) != 4 for part in parts[1:]):
        return False
    if any(ch not in ALPHABET for part in parts[1:] for ch in part):
        return False
    body = value[:-5]
    return _checksum(body) == value[-4:]


@router.post("", status_code=201)
def create_license(
    payload: LicenseCreate,
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    key = generate_key()
    cursor = connection.execute(
        "INSERT INTO licenses (license_key, status, expiry_date, "
        "max_devices, notes, created_at, updated_at) "
        "VALUES (?, 'UNUSED', ?, ?, ?, ?, ?)",
        (
            key,
            payload.expiry_date,
            max(1, payload.max_devices),
            payload.notes,
            now(),
            now(),
        ),
    )
    log_activity(
        connection, "SUPER_ADMIN", principal["id"], 0,
        "LICENSE_GENERATED", "licenses", cursor.lastrowid,
        "max_devices=%d" % max(1, payload.max_devices),
    )
    connection.commit()
    return {"id": cursor.lastrowid, "license_key": key}


@router.get("")
def list_licenses(
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    today = now()[:10]
    rows = connection.execute(
        "SELECT l.id, l.license_key, l.status, l.activation_date, "
        "l.expiry_date, l.max_devices, l.admin_id, l.business_id, "
        "IFNULL(a.display_name, '') AS admin_name, "
        "IFNULL(b.name, '') AS business_name, "
        "(SELECT COUNT(*) FROM registered_devices d "
        "WHERE d.license_id = l.id AND d.status = 'ACTIVE') AS active_devices "
        "FROM licenses l "
        "LEFT JOIN admins a ON a.id = l.admin_id "
        "LEFT JOIN businesses b ON b.id = l.business_id "
        "ORDER BY l.id DESC"
    ).fetchall()

    result = []
    for row in rows:
        data = dict(row)
        expiry = (data.get("expiry_date") or "")[:10]
        if data["status"] == "ACTIVE" and expiry and expiry < today:
            data["status"] = "EXPIRED"
        result.append(data)
    return result


@router.post("/activate")
def activate_license(
    payload: LicenseActivate,
    connection=Depends(get_db),
):
    """First-run activation from the Business app (before Admin login).

    Verifies the license key on the central server and registers/binds this
    device against the license and its assigned Admin.
    """
    key = (payload.license_key or "").strip().upper()
    device_id = (payload.device_id or "").strip()

    if not is_valid_format(key):
        raise HTTPException(status_code=400, detail="Invalid license key format")
    if not device_id:
        raise HTTPException(status_code=400, detail="device_id is required")

    row = connection.execute(
        "SELECT * FROM licenses WHERE license_key = ?", (key,)
    ).fetchone()
    if not row:
        raise HTTPException(status_code=404, detail="License not found")
    if row["status"] == "REVOKED":
        raise HTTPException(status_code=403, detail="License revoked")
    if row["status"] == "SUSPENDED":
        raise HTTPException(status_code=403, detail="License suspended")
    if row["status"] not in ("ACTIVE", "UNUSED"):
        raise HTTPException(status_code=403, detail="License is not active")

    expiry = (row["expiry_date"] or "")[:10]
    if expiry and expiry < now()[:10]:
        raise HTTPException(status_code=403, detail="License expired")

    existing = connection.execute(
        "SELECT * FROM registered_devices WHERE device_id = ?", (device_id,)
    ).fetchone()

    license_admin_id = row["admin_id"] or None
    business_id = row["business_id"] or 0
    max_devices = max(1, row["max_devices"] or 1)

    with connection:
        if existing:
            if existing["status"] in ("BLOCKED", "REVOKED"):
                raise HTTPException(
                    status_code=403,
                    detail="This device is " + existing["status"].lower(),
                )
            if existing["license_id"] and existing["license_id"] != row["id"]:
                raise HTTPException(
                    status_code=409,
                    detail="Device is registered to another license",
                )
            if (existing["admin_id"] and license_admin_id
                    and existing["admin_id"] != license_admin_id):
                raise HTTPException(
                    status_code=409,
                    detail="Device is registered to another Admin",
                )
            connection.execute(
                "UPDATE registered_devices SET admin_id = ?, license_id = ?, "
                "device_name = ?, app_version = ?, status = 'ACTIVE', "
                "last_seen_at = ? WHERE id = ?",
                (
                    license_admin_id or existing["admin_id"],
                    row["id"],
                    payload.device_name or existing["device_name"],
                    payload.app_version or existing["app_version"],
                    now(),
                    existing["id"],
                ),
            )
            device_row_id = existing["id"]
        else:
            active = connection.execute(
                "SELECT COUNT(*) c FROM registered_devices "
                "WHERE license_id = ? AND status = 'ACTIVE'",
                (row["id"],),
            ).fetchone()["c"]
            if active >= max_devices:
                raise HTTPException(
                    status_code=403,
                    detail="Device limit reached for this license",
                )
            cursor = connection.execute(
                "INSERT INTO registered_devices (device_id, admin_id, "
                "license_id, device_name, app_version, status, "
                "registered_at, last_seen_at) "
                "VALUES (?, ?, ?, ?, ?, 'ACTIVE', ?, ?)",
                (
                    device_id,
                    license_admin_id,
                    row["id"],
                    payload.device_name,
                    payload.app_version,
                    now(),
                    now(),
                ),
            )
            device_row_id = cursor.lastrowid

        log_activity(
            connection, "SYSTEM", 0, business_id,
            "LICENSE_ACTIVATED", "registered_devices", device_row_id,
            "license_id=%d device_id=%s" % (row["id"], device_id),
        )

    return {
        "activated": True,
        "message": "License verified and device registered",
        "license_status": row["status"],
        "expiry_date": row["expiry_date"],
        "max_devices": max_devices,
    }


@router.post("/{license_id}/status")
def update_status(
    license_id: int,
    payload: dict,
    principal=Depends(require_super_admin),
    connection=Depends(get_db),
):
    status = str(payload.get("status", "")).upper()
    if status not in ("ACTIVE", "SUSPENDED", "REVOKED", "UNUSED", "EXPIRED"):
        raise HTTPException(status_code=400, detail="Invalid status")

    license_row = connection.execute(
        "SELECT admin_id, business_id FROM licenses WHERE id = ?",
        (license_id,),
    ).fetchone()
    if not license_row:
        raise HTTPException(status_code=404, detail="License not found")

    with connection:
        connection.execute(
            "UPDATE licenses SET status = ?, updated_at = ? WHERE id = ?",
            (status, now(), license_id),
        )
        if status != "ACTIVE":
            if license_row["admin_id"]:
                connection.execute(
                    "UPDATE sessions SET revoked = 1 WHERE "
                    "(principal_type IN ('BUSINESS_ADMIN', 'ADMIN') "
                    "AND principal_id = ?) OR (principal_type = 'EMPLOYEE' "
                    "AND business_id = ?)",
                    (
                        license_row["admin_id"],
                        license_row["business_id"] or 0,
                    ),
                )
        log_activity(
            connection, "SUPER_ADMIN", principal["id"],
            license_row["business_id"] or 0,
            "LICENSE_" + status, "licenses", license_id, None,
        )
    return {"message": "License " + status}


@router.post("/validate")
def validate(
    payload: LicenseValidate,
    principal=Depends(current_principal),
    connection=Depends(get_db),
):
    key = payload.license_key.strip().upper()

    if not is_valid_format(key):
        return {"valid": False, "reason": "Invalid license key format"}

    row = connection.execute(
        "SELECT l.*, IFNULL(b.name, '') AS business_name "
        "FROM licenses l LEFT JOIN businesses b ON b.id = l.business_id "
        "WHERE l.license_key = ?",
        (key,),
    ).fetchone()

    if not row:
        return {"valid": False, "reason": "License not found"}

    if row["status"] == "REVOKED":
        return {"valid": False, "reason": "License revoked"}
    if row["status"] == "SUSPENDED":
        return {"valid": False, "reason": "License suspended"}

    expiry = (row["expiry_date"] or "")[:10]
    if expiry and expiry < now()[:10]:
        return {"valid": False, "reason": "License expired"}

    device_registered = False
    if payload.device_id:
        device = connection.execute(
            "SELECT status FROM registered_devices WHERE device_id = ?",
            (payload.device_id,),
        ).fetchone()
        device_registered = bool(
            device and device["status"] == "ACTIVE"
        )

    return {
        "valid": True,
        "status": row["status"],
        "business_name": row["business_name"],
        "expiry_date": row["expiry_date"],
        "max_devices": row["max_devices"],
        "device_registered": device_registered,
    }
