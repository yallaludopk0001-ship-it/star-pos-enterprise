"""Employee-scoped bootstrap endpoint for the STAR POS Employee app."""

from fastapi import APIRouter, Depends, HTTPException

from ..deps import get_db, require_employee
from .business import _license_for_business

router = APIRouter(prefix="/api/employee", tags=["employee"])


@router.get("/bootstrap")
def bootstrap(
    principal=Depends(require_employee), connection=Depends(get_db)
):
    business_id = principal["business_id"]
    business = connection.execute(
        "SELECT id, business_code, name, address, city, phone, status "
        "FROM businesses WHERE id = ?",
        (business_id,),
    ).fetchone()
    if not business:
        raise HTTPException(status_code=404, detail="Business not found")

    user = connection.execute(
        "SELECT id, employee_id, username, display_name, phone, branch_id, "
        "status, permissions FROM users WHERE id = ? AND business_id = ?",
        (principal["id"], business_id),
    ).fetchone()
    if not user:
        raise HTTPException(status_code=404, detail="Employee not found")

    branches = connection.execute(
        "SELECT id, code, name, address, phone, manager, is_active "
        "FROM branches WHERE business_id = ? ORDER BY id",
        (business_id,),
    ).fetchall()
    warehouses = connection.execute(
        "SELECT id, code, name, branch_id, location, manager, phone, "
        "is_active FROM warehouses WHERE business_id = ? ORDER BY id",
        (business_id,),
    ).fetchall()
    roles = connection.execute(
        "SELECT r.id, r.name FROM roles r "
        "JOIN user_roles ur ON ur.role_id = r.id "
        "WHERE ur.user_id = ? AND r.business_id = ? ORDER BY r.id",
        (principal["id"], business_id),
    ).fetchall()

    return {
        "business": dict(business),
        "employee": dict(user),
        "license": _license_for_business(connection, business_id),
        "permissions": sorted(principal["permissions"]),
        "roles": [dict(row) for row in roles],
        "branches": [dict(row) for row in branches],
        "warehouses": [dict(row) for row in warehouses],
    }
