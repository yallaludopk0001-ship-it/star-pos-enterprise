"""License keys: generation, status and validation."""

import hashlib
import hmac
import secrets
import time

from fastapi import APIRouter, Depends, HTTPException

from ..database import log_activity, now
from ..deps import current_principal, get_db, require_super_admin
from ..schemas import LicenseCreate, LicenseValidate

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
        "LICENSE_GENERATED", "licenses", cursor.lastrowid, key,
    )
    connection.commit()
    return {"id": cursor.lastrowid, "license_key": key}


@router.get("")
def list_licenses(connection=Depends(get_db)):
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

    updated = connection.execute(
        "UPDATE licenses SET status = ?, updated_at = ? WHERE id = ?",
        (status, now(), license_id),
    ).rowcount

    if not updated:
        raise HTTPException(status_code=404, detail="License not found")

    log_activity(
        connection, "SUPER_ADMIN", principal["id"], 0,
        "LICENSE_" + status, "licenses", license_id, None,
    )
    connection.commit()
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
