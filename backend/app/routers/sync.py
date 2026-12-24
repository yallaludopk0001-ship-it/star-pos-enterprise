"""Multi-device / multi-branch synchronization endpoints."""

from fastapi import APIRouter, Depends

from ..database import log_activity, now
from ..deps import get_db, require_permission
from ..schemas import SyncPush

router = APIRouter(prefix="/api/sync", tags=["sync"])


@router.post("/push")
def push(
    payload: SyncPush,
    principal=Depends(require_permission("SYNC_MANAGE")),
    connection=Depends(get_db),
):
    business_id = principal["business_id"]
    accepted = 0
    skipped = 0

    with connection:
        for record in payload.records:
            if not record.entity or not record.entity_id:
                skipped += 1
                continue

            existing = connection.execute(
                "SELECT id, updated_at FROM sync_records "
                "WHERE business_id = ? AND entity = ? AND entity_id = ?",
                (business_id, record.entity, record.entity_id),
            ).fetchone()

            incoming_time = record.updated_at or now()

            # Server-side authorization: records are always stored inside
            # the caller's business. Last write wins on updated_at.
            if existing:
                if (existing["updated_at"] or "") > incoming_time:
                    skipped += 1
                    continue
                connection.execute(
                    "UPDATE sync_records SET business_id = ?, operation = ?, "
                    "payload = ?, updated_at = ? WHERE id = ?",
                    (
                        business_id,
                        record.operation,
                        record.payload,
                        incoming_time,
                        existing["id"],
                    ),
                )
            else:
                connection.execute(
                    "INSERT INTO sync_records (business_id, entity, entity_id, "
                    "operation, payload, updated_at) VALUES (?, ?, ?, ?, ?, ?)",
                    (
                        business_id,
                        record.entity,
                        record.entity_id,
                        record.operation,
                        record.payload,
                        incoming_time,
                    ),
                )
            accepted += 1

        log_activity(
            connection, principal["type"], principal["id"], business_id,
            "SYNC_PUSH", "sync", None,
            "accepted=%d skipped=%d" % (accepted, skipped),
        )

    return {"accepted": accepted, "skipped": skipped}


@router.get("/pull")
def pull(
    since: str = "",
    principal=Depends(require_permission("SYNC_MANAGE")),
    connection=Depends(get_db),
):
    rows = connection.execute(
        "SELECT entity, entity_id, operation, payload, updated_at "
        "FROM sync_records WHERE business_id = ? AND updated_at > ? "
        "ORDER BY updated_at LIMIT 1000",
        (principal["business_id"], since),
    ).fetchall()

    return {
        "server_time": now(),
        "records": [dict(row) for row in rows],
    }
