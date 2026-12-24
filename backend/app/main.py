"""STAR POS Enterprise central server API."""

import os

from fastapi import Depends, FastAPI
from fastapi.middleware.cors import CORSMiddleware

from .database import connect, init_db, permission_codes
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

# CORS: configurable for deployed admin tools. Mobile apps use native HTTP clients.
_cors_origins = [
    o.strip()
    for o in (os.environ.get("CORS_ORIGINS") or "").split(",")
    if o.strip()
]
if _cors_origins:
    app.add_middleware(
        CORSMiddleware,
        allow_origins=_cors_origins,
        allow_credentials=True,
        allow_methods=["*"],
        allow_headers=["*"],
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
    """Readiness/health check. Verifies DB connectivity."""
    try:
        conn = connect()
        try:
            conn.execute("SELECT 1")
        finally:
            conn.close()
        return {"status": "healthy", "database": "ok"}
    except Exception as e:
        from fastapi.responses import JSONResponse
        return JSONResponse(
            status_code=503,
            content={"status": "unhealthy", "database": "error"},
        )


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
