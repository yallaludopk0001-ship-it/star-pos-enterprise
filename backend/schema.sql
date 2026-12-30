-- STAR POS Enterprise - Central Server schema (SQLite)
-- Server-side database only. The Android app keeps its own local SQLite.

CREATE TABLE IF NOT EXISTS super_admin (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    username TEXT UNIQUE NOT NULL,
    password_hash TEXT NOT NULL,
    salt TEXT NOT NULL,
    failed_attempts INTEGER DEFAULT 0,
    locked_until INTEGER DEFAULT 0,
    created_at TEXT,
    updated_at TEXT
);

CREATE TABLE IF NOT EXISTS businesses (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    business_code TEXT UNIQUE,
    name TEXT NOT NULL,
    owner_admin_id INTEGER,
    address TEXT,
    city TEXT,
    phone TEXT,
    status TEXT DEFAULT 'ACTIVE',
    created_at TEXT
);

CREATE TABLE IF NOT EXISTS admins (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT UNIQUE NOT NULL,
    display_name TEXT,
    email TEXT,
    phone TEXT,
    password_hash TEXT NOT NULL,
    salt TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'ACTIVE',
    -- The server always assigns BUSINESS_ADMIN + app_type business.
    role TEXT NOT NULL DEFAULT 'BUSINESS_ADMIN',
    app_type TEXT NOT NULL DEFAULT 'business',
    employee_creation_unlocked INTEGER NOT NULL DEFAULT 0,
    business_id INTEGER,
    license_id INTEGER,
    expiry_date TEXT,
    permissions TEXT,
    failed_attempts INTEGER DEFAULT 0,
    locked_until INTEGER DEFAULT 0,
    created_at TEXT,
    updated_at TEXT,
    last_login_at TEXT
);

CREATE TABLE IF NOT EXISTS branches (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    code TEXT UNIQUE,
    name TEXT NOT NULL,
    business_id INTEGER,
    address TEXT,
    phone TEXT,
    manager TEXT,
    is_active INTEGER DEFAULT 1,
    created_at TEXT
);

CREATE TABLE IF NOT EXISTS warehouses (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    code TEXT UNIQUE,
    name TEXT NOT NULL,
    business_id INTEGER NOT NULL,
    branch_id INTEGER,
    location TEXT,
    manager TEXT,
    phone TEXT,
    is_active INTEGER DEFAULT 1,
    created_at TEXT
);

CREATE TABLE IF NOT EXISTS users (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    business_id INTEGER NOT NULL,
    branch_id INTEGER,
    employee_id TEXT,
    username TEXT UNIQUE NOT NULL,
    display_name TEXT,
    phone TEXT,
    password_hash TEXT NOT NULL,
    salt TEXT NOT NULL,
    status TEXT NOT NULL DEFAULT 'ACTIVE',
    permissions TEXT,
    failed_attempts INTEGER DEFAULT 0,
    locked_until INTEGER DEFAULT 0,
    created_at TEXT,
    updated_at TEXT,
    last_login_at TEXT
);

CREATE TABLE IF NOT EXISTS roles (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    business_id INTEGER,
    name TEXT NOT NULL,
    description TEXT,
    is_system INTEGER DEFAULT 0,
    created_at TEXT
);

CREATE TABLE IF NOT EXISTS permissions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    code TEXT UNIQUE NOT NULL,
    name TEXT,
    category TEXT
);

CREATE TABLE IF NOT EXISTS role_permissions (
    role_id INTEGER NOT NULL,
    permission_id INTEGER NOT NULL,
    PRIMARY KEY (role_id, permission_id)
);

CREATE TABLE IF NOT EXISTS user_roles (
    user_id INTEGER NOT NULL,
    role_id INTEGER NOT NULL,
    PRIMARY KEY (user_id, role_id)
);

CREATE TABLE IF NOT EXISTS licenses (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    license_key TEXT UNIQUE NOT NULL,
    admin_id INTEGER,
    business_id INTEGER,
    status TEXT DEFAULT 'UNUSED',
    activation_date TEXT,
    expiry_date TEXT,
    max_devices INTEGER DEFAULT 1,
    notes TEXT,
    created_at TEXT,
    updated_at TEXT
);

CREATE TABLE IF NOT EXISTS registered_devices (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    device_id TEXT UNIQUE NOT NULL,
    admin_id INTEGER,
    license_id INTEGER,
    device_name TEXT,
    app_version TEXT,
    status TEXT DEFAULT 'ACTIVE',
    registered_at TEXT,
    last_seen_at TEXT
);

CREATE TABLE IF NOT EXISTS activity_logs (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    actor_type TEXT,
    actor_id INTEGER,
    business_id INTEGER,
    action TEXT NOT NULL,
    entity TEXT,
    entity_id INTEGER,
    details TEXT,
    created_at TEXT
);

CREATE TABLE IF NOT EXISTS sessions (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    token_hash TEXT UNIQUE NOT NULL,
    principal_type TEXT NOT NULL,
    principal_id INTEGER NOT NULL,
    business_id INTEGER,
    device_id TEXT,
    app_type TEXT,
    created_at INTEGER,
    expires_at INTEGER,
    revoked INTEGER DEFAULT 0
);

CREATE TABLE IF NOT EXISTS login_attempts (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT,
    principal_type TEXT,
    success INTEGER,
    device_id TEXT,
    created_at TEXT
);

CREATE TABLE IF NOT EXISTS platform_settings (
    setting_key TEXT PRIMARY KEY,
    setting_value TEXT
);

-- Sync records are unique inside one business. Two businesses may use the
-- same local entity id without overwriting each other.
CREATE TABLE IF NOT EXISTS sync_records (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    business_id INTEGER NOT NULL,
    entity TEXT NOT NULL,
    entity_id TEXT NOT NULL,
    operation TEXT,
    payload TEXT,
    updated_at TEXT,
    UNIQUE (business_id, entity, entity_id)
);

CREATE INDEX IF NOT EXISTS idx_admins_business ON admins(business_id);
CREATE INDEX IF NOT EXISTS idx_users_business ON users(business_id);
CREATE INDEX IF NOT EXISTS idx_branches_business ON branches(business_id);
CREATE INDEX IF NOT EXISTS idx_warehouses_business ON warehouses(business_id);
CREATE INDEX IF NOT EXISTS idx_warehouses_branch ON warehouses(branch_id);
CREATE INDEX IF NOT EXISTS idx_roles_business ON roles(business_id);
CREATE INDEX IF NOT EXISTS idx_licenses_admin ON licenses(admin_id);
CREATE INDEX IF NOT EXISTS idx_devices_admin ON registered_devices(admin_id);
CREATE INDEX IF NOT EXISTS idx_sessions_token ON sessions(token_hash);
CREATE INDEX IF NOT EXISTS idx_sync_business ON sync_records(business_id);
