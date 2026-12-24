"""STAR POS Enterprise central server API."""

from fastapi import Depends, FastAPI

from .database import init_db, permission_codes
from .deps import current_principal, get_db
from .routers import (
    admins,
    auth,
    business,
    devices,
    employee,
    licenses,
    superadmin,
    sync,
)

app = FastAPI(
    title="STAR POS Enterprise",
    description="Enterprise POS and Smart Distribution System - "
                "Super Admin / Multi-Admin platform API",
    version="2.0.0",
)


@app.on_event("startup")
def startup():
    init_db()


@app.get("/")
def home():
    return {
        "company": "STAR POS",
        "system": "Enterprise POS",
        "status": "Running",
        "version": "2.0.0",
    }


@app.get("/health")
def health():
    return {"status": "healthy"}


@app.get("/api/permissions")
def permissions(
    principal=Depends(current_principal),
    connection=Depends(get_db),
):
    rows = connection.execute(
        "SELECT code, name, category FROM permissions "
        "ORDER BY category, code"
    ).fetchall()

    return {
        "catalog": [dict(row) for row in rows],
        "mine": sorted(principal["permissions"]),
    }


@app.get("/api/permissions/check")
def check_permission(
    code: str,
    principal=Depends(current_principal),
):
    return {
        "code": code,
        "allowed": code in principal["permissions"],
    }


app.include_router(auth.router)
app.include_router(superadmin.router)
app.include_router(admins.router)
app.include_router(licenses.router)
app.include_router(devices.router)
app.include_router(business.router)
app.include_router(employee.router)
app.include_router(sync.router)
