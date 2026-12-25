"""Shared license validation helpers (no FastAPI imports, safe to reuse)."""

from .database import now


def today():
    return now()[:10]


def is_expired(value):
    expiry = (value or "")[:10]
    return bool(expiry and expiry < today())


def parent_business_license_error(connection, license_row):
    """Validates the parent Business License of an Employee license."""
    parent_id = license_row["parent_license_id"]
    if not parent_id:
        return "Employee license is not linked to a Business License"
    parent = connection.execute(
        "SELECT * FROM licenses WHERE id = ?", (parent_id,)
    ).fetchone()
    if not parent:
        return "Parent Business License not found"
    if (parent["license_type"] or "BUSINESS").upper() != "BUSINESS":
        return "Parent license is not a Business License"
    status = (parent["status"] or "").upper()
    if status == "REVOKED":
        return "Parent Business License revoked"
    if status == "SUSPENDED":
        return "Parent Business License suspended"
    if status == "EXPIRED":
        return "Parent Business License expired"
    if status not in ("ACTIVE", "UNUSED"):
        return "Parent Business License is not active"
    if is_expired(parent["expiry_date"]):
        return "Parent Business License expired"
    business_id = license_row["business_id"] or parent["business_id"] or 0
    if not business_id:
        return "Employee license has no Business link"
    if parent["business_id"] and parent["business_id"] != business_id:
        return "Employee license does not match parent Business"
    business = connection.execute(
        "SELECT status FROM businesses WHERE id = ?", (business_id,)
    ).fetchone()
    if not business:
        return "Business not found"
    business_status = (business["status"] or "").upper()
    if business_status != "ACTIVE":
        return "Business is " + business_status.lower()
    return None


def employee_license_error(connection, license_row):
    """Returns an error string when an Employee license is unusable."""
    if (license_row["license_type"] or "BUSINESS").upper() != "EMPLOYEE":
        return "License is not an Employee license"
    status = (license_row["status"] or "").upper()
    if status == "REVOKED":
        return "Employee License revoked"
    if status == "SUSPENDED":
        return "Employee License suspended"
    if status == "EXPIRED":
        return "Employee License expired"
    if status not in ("ACTIVE", "UNUSED"):
        return "Employee License is not active"
    if is_expired(license_row["expiry_date"]):
        return "Employee License expired"
    return parent_business_license_error(connection, license_row)


def employee_license_for_user(connection, user_id, business_id):
    return connection.execute(
        "SELECT * FROM licenses WHERE license_type = 'EMPLOYEE' "
        "AND employee_user_id = ? AND business_id = ? "
        "ORDER BY id DESC LIMIT 1",
        (user_id, business_id),
    ).fetchone()


def validate_employee_license_key(connection, key):
    """Returns (row, error_detail, http_status) for an Employee license key."""
    from .routers.licenses import is_valid_format

    cleaned = (key or "").strip().upper()
    if not is_valid_format(cleaned):
        return None, "Invalid license key format", 400
    row = connection.execute(
        "SELECT * FROM licenses WHERE license_key = ?", (cleaned,)
    ).fetchone()
    if not row:
        return None, "Employee License not found", 404
    if (row["license_type"] or "BUSINESS").upper() != "EMPLOYEE":
        return row, "License is not an Employee license", 403
    error = employee_license_error(connection, row)
    if error:
        return row, error, 403
    return row, None, 200


# ---------------------------------------------------------------------------
# Device registration helper shared by login, activation and replacement.
# ---------------------------------------------------------------------------

BLOCKED_DEVICE_STATUSES = ("BLOCKED", "REVOKED")


def register_license_device(
    connection,
    *,
    license_id,
    device_id,
    app_type,
    admin_id=None,
    device_name=None,
    app_version=None,
    old_device_id=None,
    revoke_old=False,
):
    """Registers/updates a device against a license.

    Returns ``(device_row_id, error_message, http_status)``.  Device binding,
    status checks and the license device limit are enforced on the server for
    every app type, never only in the client.
    """
    cleaned = (device_id or "").strip()
    if not cleaned:
        return None, "device_id is required", 400

    license_row = connection.execute(
        "SELECT * FROM licenses WHERE id = ?", (license_id,)
    ).fetchone()
    if not license_row:
        return None, "License not found", 404

    license_admin_id = license_row["admin_id"] or None
    expected_admin = admin_id if admin_id is not None else license_admin_id

    existing = connection.execute(
        "SELECT * FROM registered_devices WHERE device_id = ?", (cleaned,)
    ).fetchone()

    if existing:
        status = (existing["status"] or "").upper()
        if status in BLOCKED_DEVICE_STATUSES:
            return None, "This device is " + status.lower(), 403
        if existing["license_id"] and existing["license_id"] != license_id:
            return None, "Device is registered to another license", 409
        if (existing["app_type"] or "business").lower() != (app_type or "business").lower():
            return None, "Device is registered to another app", 409
        if (existing["admin_id"] and expected_admin
                and existing["admin_id"] != expected_admin):
            return None, "Device is registered to another account", 409
        connection.execute(
            "UPDATE registered_devices SET admin_id = ?, license_id = ?, "
            "device_name = COALESCE(?, device_name), "
            "app_version = COALESCE(?, app_version), app_type = ?, "
            "status = 'ACTIVE', last_seen_at = ? WHERE id = ?",
            (
                existing["admin_id"] or expected_admin,
                license_id,
                (device_name or "").strip() or None,
                (app_version or "").strip() or None,
                app_type,
                now(),
                existing["id"],
            ),
        )
        if revoke_old and old_device_id:
            _revoke_other_devices(
                connection, license_id, app_type, cleaned, old_device_id
            )
        return existing["id"], None, 200

    if revoke_old and old_device_id:
        _revoke_other_devices(
            connection, license_id, app_type, cleaned, old_device_id
        )

    max_devices = max(1, license_row["max_devices"] or 1)
    active = connection.execute(
        "SELECT COUNT(*) c FROM registered_devices "
        "WHERE license_id = ? AND status = 'ACTIVE'",
        (license_id,),
    ).fetchone()["c"]
    if active >= max_devices:
        return None, "Device limit reached for this license", 403

    cursor = connection.execute(
        "INSERT INTO registered_devices (device_id, admin_id, license_id, "
        "device_name, app_version, status, app_type, registered_at, "
        "last_seen_at) VALUES (?, ?, ?, ?, ?, 'ACTIVE', ?, ?, ?)",
        (
            cleaned,
            expected_admin,
            license_id,
            (device_name or "").strip() or None,
            (app_version or "").strip() or None,
            app_type,
            now(),
            now(),
        ),
    )
    return cursor.lastrowid, None, 201


def _revoke_other_devices(connection, license_id, app_type, new_device_id,
                          old_device_id=None):
    rows = connection.execute(
        "SELECT id, device_id FROM registered_devices "
        "WHERE license_id = ? AND status = 'ACTIVE' AND device_id != ?",
        (license_id, new_device_id),
    ).fetchall()
    for row in rows:
        if old_device_id and row["device_id"] != (old_device_id or "").strip():
            # Only revoke explicitly identified old devices; never silently
            # evict unrelated active devices when max_devices > 1.
            continue
        connection.execute(
            "UPDATE registered_devices SET status = 'REVOKED', last_seen_at = ? "
            "WHERE id = ?",
            (now(), row["id"]),
        )
