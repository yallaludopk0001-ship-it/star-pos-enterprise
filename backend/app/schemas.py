"""Request/response models (pydantic v1, compatible with FastAPI 0.99)."""

from typing import List, Optional

from pydantic import BaseModel, Field


class SetupRequest(BaseModel):
    username: str = Field(..., min_length=3, max_length=50)
    password: str = Field(..., min_length=6)


class LoginRequest(BaseModel):
    username: str
    password: str
    device_id: Optional[str] = None
    app_type: Optional[str] = None  # "superadmin", "business", "employee"


class AdminCreate(BaseModel):
    username: str = Field(..., min_length=3, max_length=50)
    display_name: Optional[str] = None
    email: Optional[str] = None
    phone: Optional[str] = None
    password: str = Field(..., min_length=6)
    business_name: str
    business_address: Optional[str] = None
    business_city: Optional[str] = None


class AdminUpdate(BaseModel):
    display_name: Optional[str] = None
    email: Optional[str] = None
    phone: Optional[str] = None


class StatusRequest(BaseModel):
    status: str


class PasswordRequest(BaseModel):
    password: str = Field(..., min_length=6)


class ChangePasswordRequest(BaseModel):
    old_password: str
    new_password: str = Field(..., min_length=6)


class PermissionsRequest(BaseModel):
    # None / empty = full access for an Admin.
    permissions: Optional[List[str]] = None


class LicenseCreate(BaseModel):
    expiry_date: Optional[str] = None
    max_devices: int = 1
    notes: Optional[str] = None


class LicenseAssign(BaseModel):
    license_id: int
    expiry_date: Optional[str] = None


class LicenseValidate(BaseModel):
    license_key: str
    device_id: Optional[str] = None


class DeviceRegister(BaseModel):
    license_key: str
    device_id: str
    device_name: Optional[str] = None
    app_version: Optional[str] = None


class LicenseActivate(BaseModel):
    license_key: str
    device_id: str
    device_name: Optional[str] = None
    app_version: Optional[str] = None


class BranchCreate(BaseModel):
    name: str = Field(..., min_length=1)
    address: Optional[str] = None
    phone: Optional[str] = None
    manager: Optional[str] = None


class BranchUpdate(BaseModel):
    name: str = Field(..., min_length=1)
    address: Optional[str] = None
    phone: Optional[str] = None
    manager: Optional[str] = None


class UserCreate(BaseModel):
    username: str = Field(..., min_length=3, max_length=50)
    display_name: Optional[str] = None
    phone: Optional[str] = None
    password: str = Field(..., min_length=6)
    branch_id: Optional[int] = None


class UserUpdate(BaseModel):
    display_name: Optional[str] = None
    phone: Optional[str] = None
    branch_id: Optional[int] = None


class RolesRequest(BaseModel):
    role_ids: List[int] = []


class RoleCreate(BaseModel):
    name: str = Field(..., min_length=1)
    description: Optional[str] = None


class RolePermissions(BaseModel):
    permissions: List[str] = []


class SyncRecord(BaseModel):
    entity: str
    entity_id: str
    operation: str = "UPSERT"
    payload: Optional[str] = None
    updated_at: Optional[str] = None


class SyncPush(BaseModel):
    records: List[SyncRecord] = []


class SettingsUpdate(BaseModel):
    license_enforcement: Optional[bool] = None
