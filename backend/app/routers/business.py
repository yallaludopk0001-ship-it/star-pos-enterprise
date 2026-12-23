"""Admin/employee business APIs, always scoped to the caller's business."""

from fastapi import APIRouter, Depends, HTTPException

from ..database import log_activity, now, permission_codes
from ..deps import get_db, require_business, require_permission
from ..schemas import (
    BranchCreate,
    BranchUpdate,
    RoleCreate,
    RolePermissions,
    RolesRequest,
    UserCreate,
    UserUpdate,
)
from ..security import hash_password, new_salt

router = APIRouter(prefix="/api/business", tags=["business"])


def _business_id(principal):
    return principal["business_id"]


# =====================================================
# MY BUSINESS
# =====================================================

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
        "SELECT u.id, u.business_id, u.branch_id, u.username, "
        "u.display_name, u.phone, u.status, u.created_at, u.last_login_at, "
        "IFNULL(br.name, '') AS branch_name, "
        "IFNULL((SELECT GROUP_CONCAT(r.name, ', ') FROM user_roles ur "
        "JOIN roles r ON r.id = ur.role_id WHERE ur.user_id = u.id), '') "
        "AS role_names "
        "FROM users u LEFT JOIN branches br ON br.id = u.branch_id "
        "WHERE u.business_id = ? AND (? = '' OR u.username LIKE ? "
        "OR u.display_name LIKE ?) ORDER BY u.id",
        (_business_id(principal), q.strip(), like, like),
    ).fetchall()
    return [dict(row) for row in rows]


@router.post("/users", status_code=201)
def add_user(
    payload: UserCreate,
    principal=Depends(require_permission("EMPLOYEES_MANAGE")),
    connection=Depends(get_db),
):
    business_id = _business_id(principal)

    for table in ("super_admin", "admins", "users"):
        if connection.execute(
            "SELECT 1 FROM " + table + " WHERE username = ?",
            (payload.username.strip(),),
        ).fetchone():
            raise HTTPException(
                status_code=409, detail="Username already exists"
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

    salt = new_salt()
    cursor = connection.execute(
        "INSERT INTO users (business_id, branch_id, username, display_name, "
        "phone, password_hash, salt, status, created_at, updated_at) "
        "VALUES (?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?, ?)",
        (
            business_id,
            payload.branch_id,
            payload.username.strip(),
            payload.display_name,
            payload.phone,
            hash_password(payload.password, salt),
            salt,
            now(),
            now(),
        ),
    )
    log_activity(
        connection, principal["type"], principal["id"], business_id,
        "EMPLOYEE_CREATED", "users", cursor.lastrowid, payload.username,
    )
    connection.commit()
    return {"id": cursor.lastrowid}


@router.patch("/users/{user_id}")
def update_user(
    user_id: int,
    payload: UserUpdate,
    principal=Depends(require_permission("EMPLOYEES_MANAGE")),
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

    updated = connection.execute(
        "UPDATE users SET display_name = ?, phone = ?, branch_id = ?, "
        "updated_at = ? WHERE id = ? AND business_id = ?",
        (
            payload.display_name,
            payload.phone,
            payload.branch_id,
            now(),
            user_id,
            business_id,
        ),
    ).rowcount

    if not updated:
        raise HTTPException(status_code=404, detail="Employee not found")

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
