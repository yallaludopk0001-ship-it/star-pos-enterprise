"""Admin/employee business APIs, always scoped to the caller's business."""

from fastapi import APIRouter, Depends, HTTPException

from ..database import log_activity, now, permission_codes
from ..deps import get_db, require_admin, require_business, require_permission
from ..schemas import (
    BranchCreate,
    BranchUpdate,
    RoleCreate,
    RolePermissions,
    RolesRequest,
    UserCreate,
    UserPermissionsRequest,
    UserUpdate,
    WarehouseCreate,
    WarehouseUpdate,
)
from ..security import hash_password, new_salt

router = APIRouter(
    prefix="/api/business",
    tags=["business"],
    dependencies=[Depends(require_admin)],
)


def _business_id(principal):
    return principal["business_id"]


# =====================================================
# MY BUSINESS
# =====================================================

@router.get("/employee-creation")
def employee_creation_setting(principal=Depends(require_business), connection=Depends(get_db)):
    row = connection.execute(
        "SELECT employee_creation_unlocked FROM admins WHERE id = ? AND business_id = ?",
        (principal["id"], _business_id(principal)),
    ).fetchone()
    if not row:
        raise HTTPException(status_code=404, detail="Admin not found")
    return {"unlocked": bool(row["employee_creation_unlocked"])}

@router.get("/me")
def me(principal=Depends(require_business), connection=Depends(get_db)):
    business = connection.execute(
        "SELECT * FROM businesses WHERE id = ?",
        (_business_id(principal),),
    ).fetchone()

    branches = connection.execute(
        "SELECT id, code, name, address, phone, manager FROM branches "
        "WHERE business_id = ? ORDER BY id",
        (_business_id(principal),),
    ).fetchall()

    employees = connection.execute(
        "SELECT COUNT(*) c FROM users WHERE business_id = ?",
        (_business_id(principal),),
    ).fetchone()["c"]

    return {
        "business": dict(business) if business else None,
        "branches": [dict(row) for row in branches],
        "employee_count": employees,
        "principal_type": principal["type"],
        "permissions": sorted(principal["permissions"]),
    }


def _license_for_business(connection, business_id):
    row = connection.execute(
        "SELECT l.id, l.license_key, l.status, l.activation_date, "
        "l.expiry_date, l.max_devices "
        "FROM licenses l JOIN admins a ON a.license_id = l.id "
        "WHERE a.business_id = ? ORDER BY a.id LIMIT 1",
        (business_id,),
    ).fetchone()
    if not row:
        row = connection.execute(
            "SELECT id, license_key, status, activation_date, expiry_date, "
            "max_devices FROM licenses WHERE business_id = ? "
            "ORDER BY id DESC LIMIT 1",
            (business_id,),
        ).fetchone()
    return dict(row) if row else None


def _business_snapshot(connection, principal):
    business_id = _business_id(principal)
    business = connection.execute(
        "SELECT id, business_code, name, address, city, phone, status, "
        "created_at FROM businesses WHERE id = ?",
        (business_id,),
    ).fetchone()
    if not business:
        raise HTTPException(status_code=404, detail="Business not found")

    branches = connection.execute(
        "SELECT id, code, name, address, phone, manager, is_active, "
        "created_at FROM branches WHERE business_id = ? ORDER BY id",
        (business_id,),
    ).fetchall()

    warehouses = connection.execute(
        "SELECT id, code, name, business_id, branch_id, location, manager, "
        "phone, is_active, created_at FROM warehouses "
        "WHERE business_id = ? ORDER BY id",
        (business_id,),
    ).fetchall()
    branch_names = {row["id"]: row["name"] for row in branches}
    warehouse_list = []
    for row in warehouses:
        item = dict(row)
        item["branch_name"] = branch_names.get(row["branch_id"], "")
        warehouse_list.append(item)

    role_rows = connection.execute(
        "SELECT id, name, description, is_system, created_at FROM roles "
        "WHERE business_id = ? ORDER BY id",
        (business_id,),
    ).fetchall()
    roles = []
    for row in role_rows:
        perms = connection.execute(
            "SELECT p.code FROM role_permissions rp "
            "JOIN permissions p ON p.id = rp.permission_id "
            "WHERE rp.role_id = ? ORDER BY p.code",
            (row["id"],),
        ).fetchall()
        item = dict(row)
        item["permissions"] = [p["code"] for p in perms]
        roles.append(item)

    employee_rows = connection.execute(
        "SELECT u.id, u.employee_id, u.branch_id, u.username, "
        "u.display_name, u.phone, u.status, u.permissions, u.created_at, "
        "u.last_login_at, IFNULL(br.name, '') AS branch_name, "
        "IFNULL((SELECT GROUP_CONCAT(r.id) FROM user_roles ur "
        "JOIN roles r ON r.id = ur.role_id WHERE ur.user_id = u.id), '') "
        "AS role_ids, "
        "IFNULL((SELECT GROUP_CONCAT(r.name, ', ') FROM user_roles ur "
        "JOIN roles r ON r.id = ur.role_id WHERE ur.user_id = u.id), '') "
        "AS role_names "
        "FROM users u LEFT JOIN branches br ON br.id = u.branch_id "
        "WHERE u.business_id = ? ORDER BY u.id",
        (business_id,),
    ).fetchall()
    employees = []
    for row in employee_rows:
        item = dict(row)
        raw_ids = item.pop("role_ids") or ""
        item["role_ids"] = [
            int(value) for value in raw_ids.split(",") if value.strip()
        ]
        direct = (item.get("permissions") or "").strip()
        item["permissions"] = (
            [value.strip() for value in direct.split(",") if value.strip()]
            if direct else []
        )
        items_perms = set(item["permissions"])
        if item["role_ids"]:
            placeholders = ",".join("?" for _ in item["role_ids"])
            p_rows = connection.execute(
                "SELECT DISTINCT p.code FROM permissions p "
                "JOIN role_permissions rp ON rp.permission_id = p.id "
                "WHERE rp.role_id IN (" + placeholders + ")",
                tuple(item["role_ids"]),
            ).fetchall()
            items_perms |= {p["code"] for p in p_rows}
        item["effective_permissions"] = sorted(items_perms)
        employees.append(item)

    return {
        "business": dict(business),
        "license": _license_for_business(connection, business_id),
        "principal": {
            "id": principal["id"],
            "username": principal["username"],
            "display_name": principal.get("display_name", ""),
            "email": principal.get("email", ""),
            "phone": principal.get("phone", ""),
            "type": principal["type"],
            "permissions": sorted(principal["permissions"]),
        },
        "branches": [dict(row) for row in branches],
        "warehouses": warehouse_list,
        "roles": roles,
        "employees": employees,
    }


@router.get("/bootstrap")
def bootstrap(
    principal=Depends(require_business), connection=Depends(get_db)
):
    return _business_snapshot(connection, principal)


# =====================================================
# WAREHOUSES
# =====================================================

@router.get("/warehouses")
def list_warehouses(
    principal=Depends(require_business), connection=Depends(get_db)
):
    rows = connection.execute(
        "SELECT w.*, IFNULL(b.name, '') AS branch_name "
        "FROM warehouses w LEFT JOIN branches b ON b.id = w.branch_id "
        "WHERE w.business_id = ? ORDER BY w.id",
        (_business_id(principal),),
    ).fetchall()
    return [dict(row) for row in rows]


@router.post("/warehouses", status_code=201)
def add_warehouse(
    payload: WarehouseCreate,
    principal=Depends(require_permission("WAREHOUSE_MANAGE")),
    connection=Depends(get_db),
):
    business_id = _business_id(principal)
    if payload.branch_id:
        branch = connection.execute(
            "SELECT 1 FROM branches WHERE id = ? AND business_id = ?",
            (payload.branch_id, business_id),
        ).fetchone()
        if not branch:
            raise HTTPException(
                status_code=400, detail="Branch not in your business"
            )
    next_number = connection.execute(
        "SELECT IFNULL(MAX(id), 0) + 1 FROM warehouses"
    ).fetchone()[0]
    code = "WH-%d-%03d" % (business_id, next_number)
    while connection.execute(
        "SELECT 1 FROM warehouses WHERE code = ?", (code,)
    ).fetchone():
        next_number += 1
        code = "WH-%d-%03d" % (business_id, next_number)

    cursor = connection.execute(
        "INSERT INTO warehouses (code, name, business_id, branch_id, "
        "location, manager, phone, is_active, created_at) "
        "VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?)",
        (
            code,
            payload.name.strip(),
            business_id,
            payload.branch_id,
            payload.location,
            payload.manager,
            payload.phone,
            now(),
        ),
    )
    log_activity(
        connection, principal["type"], principal["id"], business_id,
        "WAREHOUSE_CREATED", "warehouses", cursor.lastrowid, code,
    )
    connection.commit()
    return {"id": cursor.lastrowid, "code": code, "business_id": business_id}


@router.patch("/warehouses/{warehouse_id}")
def update_warehouse(
    warehouse_id: int,
    payload: WarehouseUpdate,
    principal=Depends(require_permission("WAREHOUSE_MANAGE")),
    connection=Depends(get_db),
):
    business_id = _business_id(principal)
    existing = connection.execute(
        "SELECT * FROM warehouses WHERE id = ? AND business_id = ?",
        (warehouse_id, business_id),
    ).fetchone()
    if not existing:
        raise HTTPException(status_code=404, detail="Warehouse not found")

    data = payload.dict(exclude_unset=True)
    if data.get("branch_id"):
        branch = connection.execute(
            "SELECT 1 FROM branches WHERE id = ? AND business_id = ?",
            (data["branch_id"], business_id),
        ).fetchone()
        if not branch:
            raise HTTPException(
                status_code=400, detail="Branch not in your business"
            )

    sets = []
    values = []
    for field in ("name", "branch_id", "location", "manager", "phone"):
        if field in data:
            sets.append(field + " = ?")
            values.append(data[field])
    if "is_active" in data and data["is_active"] is not None:
        sets.append("is_active = ?")
        values.append(1 if data["is_active"] else 0)
    if sets:
        values.extend([warehouse_id, business_id])
        connection.execute(
            "UPDATE warehouses SET " + ", ".join(sets) +
            " WHERE id = ? AND business_id = ?",
            tuple(values),
        )
        connection.commit()
    return {"message": "Warehouse updated"}


# =====================================================
# BRANCHES
# =====================================================

@router.get("/branches")
def list_branches(
    principal=Depends(require_business), connection=Depends(get_db)
):
    rows = connection.execute(
        "SELECT b.*, "
        "(SELECT COUNT(*) FROM users u WHERE u.branch_id = b.id) "
        "AS employee_count "
        "FROM branches b WHERE b.business_id = ? ORDER BY b.id",
        (_business_id(principal),),
    ).fetchall()
    return [dict(row) for row in rows]


@router.post("/branches", status_code=201)
def add_branch(
    payload: BranchCreate,
    principal=Depends(require_permission("BRANCHES_MANAGE")),
    connection=Depends(get_db),
):
    business_id = _business_id(principal)
    next_number = connection.execute(
        "SELECT IFNULL(MAX(id), 0) + 1 FROM branches"
    ).fetchone()[0]

    code = "BR-%d-%03d" % (business_id, next_number)
    while connection.execute(
        "SELECT 1 FROM branches WHERE code = ?", (code,)
    ).fetchone():
        next_number += 1
        code = "BR-%d-%03d" % (business_id, next_number)

    cursor = connection.execute(
        "INSERT INTO branches (code, name, business_id, address, phone, "
        "manager, is_active, created_at) VALUES (?, ?, ?, ?, ?, ?, 1, ?)",
        (
            code,
            payload.name,
            business_id,
            payload.address,
            payload.phone,
            payload.manager,
            now(),
        ),
    )
    log_activity(
        connection, principal["type"], principal["id"], business_id,
        "BRANCH_CREATED", "branches", cursor.lastrowid, payload.name,
    )
    connection.commit()
    return {"id": cursor.lastrowid, "code": code}


@router.patch("/branches/{branch_id}")
def update_branch(
    branch_id: int,
    payload: BranchUpdate,
    principal=Depends(require_permission("BRANCHES_MANAGE")),
    connection=Depends(get_db),
):
    updated = connection.execute(
        "UPDATE branches SET name = ?, address = ?, phone = ?, manager = ? "
        "WHERE id = ? AND business_id = ?",
        (
            payload.name,
            payload.address,
            payload.phone,
            payload.manager,
            branch_id,
            _business_id(principal),
        ),
    ).rowcount

    if not updated:
        raise HTTPException(status_code=404, detail="Branch not found")

    connection.commit()
    return {"message": "Branch updated"}


@router.delete("/branches/{branch_id}")
def delete_branch(
    branch_id: int,
    principal=Depends(require_permission("BRANCHES_MANAGE")),
    connection=Depends(get_db),
):
    business_id = _business_id(principal)

    employees = connection.execute(
        "SELECT COUNT(*) c FROM users WHERE branch_id = ?",
        (branch_id,),
    ).fetchone()["c"]

    if employees:
        raise HTTPException(
            status_code=409, detail="Branch has employees assigned"
        )

    deleted = connection.execute(
        "DELETE FROM branches WHERE id = ? AND business_id = ?",
        (branch_id, business_id),
    ).rowcount

    if not deleted:
        raise HTTPException(status_code=404, detail="Branch not found")

    connection.commit()
    return {"message": "Branch deleted"}


# =====================================================
# EMPLOYEES
# =====================================================

@router.get("/users")
def list_users(
    q: str = "",
    principal=Depends(require_permission("EMPLOYEES_MANAGE")),
    connection=Depends(get_db),
):
    like = "%" + q.strip() + "%"
    rows = connection.execute(
        "SELECT u.id, u.business_id, u.branch_id, u.employee_id, "
        "u.username, u.display_name, u.phone, u.status, u.permissions, "
        "u.created_at, u.last_login_at, "
        "IFNULL(br.name, '') AS branch_name, "
        "IFNULL((SELECT GROUP_CONCAT(r.id) FROM user_roles ur "
        "JOIN roles r ON r.id = ur.role_id WHERE ur.user_id = u.id), '') "
        "AS role_ids, "
        "IFNULL((SELECT GROUP_CONCAT(r.name, ', ') FROM user_roles ur "
        "JOIN roles r ON r.id = ur.role_id WHERE ur.user_id = u.id), '') "
        "AS role_names "
        "FROM users u LEFT JOIN branches br ON br.id = u.branch_id "
        "WHERE u.business_id = ? AND (? = '' OR u.username LIKE ? "
        "OR u.display_name LIKE ? OR u.employee_id LIKE ?) ORDER BY u.id",
        (
            _business_id(principal),
            q.strip(),
            like,
            like,
            like,
        ),
    ).fetchall()
    result = []
    for row in rows:
        item = dict(row)
        raw_ids = item.get("role_ids") or ""
        item["role_ids"] = [
            int(value) for value in raw_ids.split(",") if value.strip()
        ]
        direct = (item.get("permissions") or "").strip()
        item["permissions"] = (
            [value.strip() for value in direct.split(",") if value.strip()]
            if direct else []
        )
        result.append(item)
    return result


@router.post("/users", status_code=201)
def add_user(
    payload: UserCreate,
    principal=Depends(require_permission("EMPLOYEES_MANAGE")),
    connection=Depends(get_db),
):
    business_id = _business_id(principal)
    admin = connection.execute(
        "SELECT employee_creation_unlocked FROM admins WHERE id = ? AND business_id = ?",
        (principal["id"], business_id),
    ).fetchone()
    if not admin or int(admin["employee_creation_unlocked"] or 0) != 1:
        raise HTTPException(
            status_code=403,
            detail="Employee ID creation is locked by Super Admin",
        )
    username = payload.username.strip()
    employee_id = (payload.employee_id or "").strip() or None

    for table in ("super_admin", "admins", "users"):
        if connection.execute(
            "SELECT 1 FROM " + table + " WHERE username = ?",
            (username,),
        ).fetchone():
            raise HTTPException(
                status_code=409, detail="Username already exists"
            )

    if employee_id and connection.execute(
        "SELECT 1 FROM users WHERE business_id = ? AND employee_id = ?",
        (business_id, employee_id),
    ).fetchone():
        raise HTTPException(
            status_code=409, detail="Employee ID already exists"
        )

    if payload.branch_id:
        branch = connection.execute(
            "SELECT 1 FROM branches WHERE id = ? AND business_id = ?",
            (payload.branch_id, business_id),
        ).fetchone()
        if not branch:
            raise HTTPException(
                status_code=400, detail="Branch not in your business"
            )

    valid_permissions = set(permission_codes(connection))
    requested_permissions = {
        code.strip() for code in (payload.permissions or [])
        if code.strip()
    }
    invalid = sorted(requested_permissions - valid_permissions)
    if invalid:
        raise HTTPException(
            status_code=400,
            detail="Unknown permissions: " + ", ".join(invalid),
        )

    role_ids = []
    for role_id in payload.role_ids or []:
        role = connection.execute(
            "SELECT 1 FROM roles WHERE id = ? AND business_id = ?",
            (role_id, business_id),
        ).fetchone()
        if not role:
            raise HTTPException(
                status_code=400,
                detail="Role %d is not in your business" % role_id,
            )
        if role_id not in role_ids:
            role_ids.append(role_id)

    salt = new_salt()
    stored_permissions = (
        ",".join(sorted(requested_permissions))
        if requested_permissions else None
    )
    with connection:
        cursor = connection.execute(
            "INSERT INTO users (business_id, branch_id, employee_id, "
            "username, display_name, phone, password_hash, salt, status, "
            "permissions, created_at, updated_at) "
            "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?, ?)",
            (
                business_id,
                payload.branch_id,
                employee_id,
                username,
                payload.display_name,
                payload.phone,
                hash_password(payload.password, salt),
                salt,
                stored_permissions,
                now(),
                now(),
            ),
        )
        user_id = cursor.lastrowid
        for role_id in role_ids:
            connection.execute(
                "INSERT OR IGNORE INTO user_roles (user_id, role_id) "
                "VALUES (?, ?)",
                (user_id, role_id),
            )
        log_activity(
            connection, principal["type"], principal["id"], business_id,
            "EMPLOYEE_CREATED", "users", user_id, username,
        )
    return {
        "id": user_id,
        "business_id": business_id,
        "employee_id": employee_id,
        "role_ids": role_ids,
        "permissions": sorted(requested_permissions),
    }


@router.patch("/users/{user_id}")
def update_user(
    user_id: int,
    payload: UserUpdate,
    principal=Depends(require_permission("EMPLOYEES_MANAGE")),
    connection=Depends(get_db),
):
    business_id = _business_id(principal)
    existing = connection.execute(
        "SELECT * FROM users WHERE id = ? AND business_id = ?",
        (user_id, business_id),
    ).fetchone()
    if not existing:
        raise HTTPException(status_code=404, detail="Employee not found")

    data = payload.dict(exclude_unset=True)
    if data.get("branch_id"):
        branch = connection.execute(
            "SELECT 1 FROM branches WHERE id = ? AND business_id = ?",
            (data["branch_id"], business_id),
        ).fetchone()
        if not branch:
            raise HTTPException(
                status_code=400, detail="Branch not in your business"
            )
    if "employee_id" in data:
        employee_id = (data["employee_id"] or "").strip() or None
        if employee_id and connection.execute(
            "SELECT 1 FROM users WHERE business_id = ? AND employee_id = ? "
            "AND id != ?",
            (business_id, employee_id, user_id),
        ).fetchone():
            raise HTTPException(
                status_code=409, detail="Employee ID already exists"
            )
        data["employee_id"] = employee_id

    sets = []
    values = []
    for field in ("display_name", "phone", "branch_id", "employee_id"):
        if field in data:
            sets.append(field + " = ?")
            values.append(data[field])
    if sets:
        sets.append("updated_at = ?")
        values.append(now())
        values.extend([user_id, business_id])
        connection.execute(
            "UPDATE users SET " + ", ".join(sets) +
            " WHERE id = ? AND business_id = ?",
            tuple(values),
        )
        connection.commit()
    return {"message": "Employee updated"}


@router.post("/users/{user_id}/status")
def set_user_status(
    user_id: int,
    payload: dict,
    principal=Depends(require_permission("EMPLOYEES_MANAGE")),
    connection=Depends(get_db),
):
    status = str(payload.get("status", "")).upper()
    if status not in ("ACTIVE", "SUSPENDED", "DEACTIVATED"):
        raise HTTPException(status_code=400, detail="Invalid status")

    updated = connection.execute(
        "UPDATE users SET status = ?, updated_at = ? "
        "WHERE id = ? AND business_id = ?",
        (status, now(), user_id, _business_id(principal)),
    ).rowcount

    if not updated:
        raise HTTPException(status_code=404, detail="Employee not found")

    if status != "ACTIVE":
        connection.execute(
            "UPDATE sessions SET revoked = 1 "
            "WHERE principal_type = 'EMPLOYEE' AND principal_id = ?",
            (user_id,),
        )

    connection.commit()
    return {"message": "Employee " + status}


@router.post("/users/{user_id}/reset-password")
def reset_user_password(
    user_id: int,
    payload: dict,
    principal=Depends(require_permission("EMPLOYEES_MANAGE")),
    connection=Depends(get_db),
):
    password = str(payload.get("password", ""))
    if len(password) < 6:
        raise HTTPException(
            status_code=400, detail="Password must be at least 6 characters"
        )

    salt = new_salt()
    updated = connection.execute(
        "UPDATE users SET password_hash = ?, salt = ?, failed_attempts = 0, "
        "locked_until = 0, updated_at = ? WHERE id = ? AND business_id = ?",
        (
            hash_password(password, salt),
            salt,
            now(),
            user_id,
            _business_id(principal),
        ),
    ).rowcount

    if not updated:
        raise HTTPException(status_code=404, detail="Employee not found")

    connection.execute(
        "UPDATE sessions SET revoked = 1 "
        "WHERE principal_type = 'EMPLOYEE' AND principal_id = ?",
        (user_id,),
    )
    connection.commit()
    return {"message": "Password reset"}


@router.put("/users/{user_id}/permissions")
def set_user_permissions(
    user_id: int,
    payload: UserPermissionsRequest,
    principal=Depends(require_permission("EMPLOYEES_MANAGE")),
    connection=Depends(get_db),
):
    business_id = _business_id(principal)
    employee = connection.execute(
        "SELECT 1 FROM users WHERE id = ? AND business_id = ?",
        (user_id, business_id),
    ).fetchone()
    if not employee:
        raise HTTPException(status_code=404, detail="Employee not found")

    valid = set(permission_codes(connection))
    requested = sorted(
        {code.strip() for code in payload.permissions if code.strip()}
    )
    invalid = [code for code in requested if code not in valid]
    if invalid:
        raise HTTPException(
            status_code=400,
            detail="Unknown permissions: " + ", ".join(invalid),
        )
    stored = ",".join(requested) if requested else None
    with connection:
        connection.execute(
            "UPDATE users SET permissions = ?, updated_at = ? "
            "WHERE id = ? AND business_id = ?",
            (stored, now(), user_id, business_id),
        )
        log_activity(
            connection, principal["type"], principal["id"], business_id,
            "EMPLOYEE_PERMISSIONS_CHANGED", "users", user_id, None,
        )
    return {"message": "Permissions saved", "permissions": requested}


@router.put("/users/{user_id}/roles")
def set_user_roles(
    user_id: int,
    payload: RolesRequest,
    principal=Depends(require_permission("EMPLOYEES_MANAGE")),
    connection=Depends(get_db),
):
    business_id = _business_id(principal)

    employee = connection.execute(
        "SELECT 1 FROM users WHERE id = ? AND business_id = ?",
        (user_id, business_id),
    ).fetchone()

    if not employee:
        raise HTTPException(status_code=404, detail="Employee not found")

    with connection:
        connection.execute(
            "DELETE FROM user_roles WHERE user_id = ?", (user_id,)
        )
        for role_id in payload.role_ids:
            role = connection.execute(
                "SELECT 1 FROM roles WHERE id = ? AND business_id = ?",
                (role_id, business_id),
            ).fetchone()
            if not role:
                raise HTTPException(
                    status_code=400,
                    detail="Role %d is not in your business" % role_id,
                )
            connection.execute(
                "INSERT OR IGNORE INTO user_roles (user_id, role_id) "
                "VALUES (?, ?)",
                (user_id, role_id),
            )
        log_activity(
            connection, principal["type"], principal["id"], business_id,
            "EMPLOYEE_ROLES_CHANGED", "users", user_id, None,
        )

    return {"message": "Roles assigned"}


# =====================================================
# ROLES
# =====================================================

@router.get("/roles")
def list_roles(
    principal=Depends(require_business), connection=Depends(get_db)
):
    rows = connection.execute(
        "SELECT r.*, "
        "(SELECT COUNT(*) FROM user_roles ur WHERE ur.role_id = r.id) "
        "AS user_count, "
        "(SELECT COUNT(*) FROM role_permissions rp WHERE rp.role_id = r.id) "
        "AS permission_count "
        "FROM roles r WHERE r.business_id = ? ORDER BY r.id",
        (_business_id(principal),),
    ).fetchall()
    return [dict(row) for row in rows]


@router.post("/roles", status_code=201)
def add_role(
    payload: RoleCreate,
    principal=Depends(require_permission("ROLES_MANAGE")),
    connection=Depends(get_db),
):
    business_id = _business_id(principal)

    if connection.execute(
        "SELECT 1 FROM roles WHERE business_id = ? AND name = ?",
        (business_id, payload.name.strip()),
    ).fetchone():
        raise HTTPException(status_code=409, detail="Role name already exists")

    cursor = connection.execute(
        "INSERT INTO roles (business_id, name, description, is_system, "
        "created_at) VALUES (?, ?, ?, 0, ?)",
        (business_id, payload.name.strip(), payload.description, now()),
    )
    log_activity(
        connection, principal["type"], principal["id"], business_id,
        "ROLE_CREATED", "roles", cursor.lastrowid, payload.name,
    )
    connection.commit()
    return {"id": cursor.lastrowid}


@router.put("/roles/{role_id}/permissions")
def set_role_permissions(
    role_id: int,
    payload: RolePermissions,
    principal=Depends(require_permission("ROLES_MANAGE")),
    connection=Depends(get_db),
):
    business_id = _business_id(principal)

    role = connection.execute(
        "SELECT 1 FROM roles WHERE id = ? AND business_id = ?",
        (role_id, business_id),
    ).fetchone()

    if not role:
        raise HTTPException(status_code=404, detail="Role not found")

    valid = set(permission_codes(connection))
    invalid = [code for code in payload.permissions if code not in valid]
    if invalid:
        raise HTTPException(
            status_code=400,
            detail="Unknown permissions: " + ", ".join(invalid),
        )

    with connection:
        connection.execute(
            "DELETE FROM role_permissions WHERE role_id = ?", (role_id,)
        )
        for code in payload.permissions:
            connection.execute(
                "INSERT OR IGNORE INTO role_permissions "
                "(role_id, permission_id) "
                "SELECT ?, id FROM permissions WHERE code = ?",
                (role_id, code),
            )
        log_activity(
            connection, principal["type"], principal["id"], business_id,
            "ROLE_PERMISSIONS_CHANGED", "roles", role_id, None,
        )

    return {"message": "Permissions saved"}


@router.delete("/roles/{role_id}")
def delete_role(
    role_id: int,
    principal=Depends(require_permission("ROLES_MANAGE")),
    connection=Depends(get_db),
):
    business_id = _business_id(principal)

    role = connection.execute(
        "SELECT is_system FROM roles WHERE id = ? AND business_id = ?",
        (role_id, business_id),
    ).fetchone()

    if not role:
        raise HTTPException(status_code=404, detail="Role not found")

    if role["is_system"]:
        raise HTTPException(
            status_code=409, detail="Default roles cannot be deleted"
        )

    assigned = connection.execute(
        "SELECT COUNT(*) c FROM user_roles WHERE role_id = ?", (role_id,)
    ).fetchone()["c"]

    if assigned:
        raise HTTPException(
            status_code=409, detail="Role is assigned to employees"
        )

    with connection:
        connection.execute(
            "DELETE FROM role_permissions WHERE role_id = ?", (role_id,)
        )
        connection.execute(
            "DELETE FROM roles WHERE id = ? AND business_id = ?",
            (role_id, business_id),
        )

    return {"message": "Role deleted"}


# =====================================================
# REPORT
# =====================================================

@router.get("/report")
def report(
    principal=Depends(require_permission("REPORTS_VIEW")),
    connection=Depends(get_db),
):
    business_id = _business_id(principal)

    def count(sql, args=()):
        return connection.execute(sql, args).fetchone()[0]

    return {
        "business_id": business_id,
        "branches": count(
            "SELECT COUNT(*) FROM branches WHERE business_id = ?",
            (business_id,),
        ),
        "employees": count(
            "SELECT COUNT(*) FROM users WHERE business_id = ?",
            (business_id,),
        ),
        "roles": count(
            "SELECT COUNT(*) FROM roles WHERE business_id = ?",
            (business_id,),
        ),
        "devices": count(
            "SELECT COUNT(*) FROM registered_devices d "
            "JOIN admins a ON a.id = d.admin_id WHERE a.business_id = ?",
            (business_id,),
        ),
        "activity_events": count(
            "SELECT COUNT(*) FROM activity_logs WHERE business_id = ?",
            (business_id,),
        ),
    }
