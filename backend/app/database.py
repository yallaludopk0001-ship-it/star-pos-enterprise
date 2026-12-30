"""Server database layer.

Supports:
- SQLite (default / local / tests): STARPOS_SERVER_DB or local file.
- PostgreSQL (Render production): DATABASE_URL=postgres://... or postgresql://...

The rest of the codebase uses sqlite-style '?' placeholders and a small subset
of SQL. This module provides a lightweight compatibility wrapper for Postgres
so existing queries keep working.
"""

import os
import sqlite3
from datetime import datetime
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent
DEFAULT_DB_PATH = BASE_DIR / "starpos_server.db"
SCHEMA_PATH = BASE_DIR / "schema.sql"

PERMISSIONS = [
    ("DASHBOARD_VIEW", "View dashboard", "General"),
    ("PRODUCTS_VIEW", "View products", "Products"),
    ("PRODUCTS_MANAGE", "Manage products", "Products"),
    ("INVENTORY_VIEW", "View inventory", "Inventory"),
    ("INVENTORY_MANAGE", "Manage inventory", "Inventory"),
    ("BILLING_CREATE", "Create sales bills", "Billing"),
    ("SALES_VIEW", "View sales history", "Sales"),
    ("PURCHASES_VIEW", "View purchases", "Purchases"),
    ("PURCHASES_MANAGE", "Manage purchases", "Purchases"),
    ("SUPPLIERS_MANAGE", "Manage suppliers", "Suppliers"),
    ("CUSTOMERS_MANAGE", "Manage customers", "Customers"),
    ("WAREHOUSE_MANAGE", "Manage branches & warehouses", "Warehouse"),
    ("REPORTS_VIEW", "View reports", "Reports"),
    ("BACKUP_MANAGE", "Manage backups", "Backup"),
    ("BRANCHES_MANAGE", "Manage branches", "Administration"),
    ("EMPLOYEES_MANAGE", "Manage employees", "Administration"),
    ("ROLES_MANAGE", "Manage roles & permissions", "Administration"),
    ("SETTINGS_MANAGE", "Manage settings", "Administration"),
    ("LICENSE_VIEW", "View license info", "Administration"),
    ("SYNC_MANAGE", "Manage sync", "Administration"),
]

DEFAULT_ROLES = [
    ("Manager", "Full business management", "ALL"),
    ("Cashier", "Billing and sales counter",
     "DASHBOARD_VIEW,PRODUCTS_VIEW,BILLING_CREATE,SALES_VIEW"),
    ("Accountant", "Accounts and reports",
     "DASHBOARD_VIEW,SALES_VIEW,PURCHASES_VIEW,REPORTS_VIEW"),
    ("Inventory Manager", "Stock and warehouse control",
     "DASHBOARD_VIEW,PRODUCTS_VIEW,PRODUCTS_MANAGE,INVENTORY_VIEW,"
     "INVENTORY_MANAGE,WAREHOUSE_MANAGE"),
    ("Salesperson", "Sales and billing",
     "DASHBOARD_VIEW,PRODUCTS_VIEW,BILLING_CREATE,SALES_VIEW"),
    ("Custom Role", "Empty role for custom permissions", ""),
]


def database_url():
    return (os.environ.get("DATABASE_URL") or "").strip()


def is_postgres(url=None):
    value = (url or database_url()).lower()
    return value.startswith("postgres://") or value.startswith("postgresql://")


def db_path():
    return os.environ.get("STARPOS_SERVER_DB", str(DEFAULT_DB_PATH))


def now():
    return datetime.now().strftime("%Y-%m-%d %H:%M:%S")


# ---------------- Postgres compat ----------------

def _pg_translate(sql):
    s = sql
    if "INSERT OR REPLACE INTO platform_settings" in s:
        s = s.replace(
            "INSERT OR REPLACE INTO platform_settings (setting_key, setting_value)",
            "INSERT INTO platform_settings (setting_key, setting_value)",
        )
        if "ON CONFLICT" not in s.upper():
            s = s.rstrip().rstrip(";") + " ON CONFLICT (setting_key) DO UPDATE SET setting_value=EXCLUDED.setting_value"
    if "INSERT OR IGNORE INTO" in s:
        s = s.replace("INSERT OR IGNORE INTO", "INSERT INTO")
        upper = s.upper()
        if "ON CONFLICT" not in upper:
            if "INTO PERMISSIONS" in upper:
                s = s.rstrip().rstrip(";") + " ON CONFLICT (code) DO NOTHING"
            elif "INTO ROLE_PERMISSIONS" in upper:
                s = s.rstrip().rstrip(";") + " ON CONFLICT (role_id, permission_id) DO NOTHING"
            elif "INTO USER_ROLES" in upper:
                s = s.rstrip().rstrip(";") + " ON CONFLICT (user_id, role_id) DO NOTHING"
            elif "INTO SYNC_RECORDS" in upper:
                s = s.rstrip().rstrip(";") + " ON CONFLICT (business_id, entity, entity_id) DO NOTHING"
            elif "INTO REGISTERED_DEVICES" in upper:
                s = s.rstrip().rstrip(";") + " ON CONFLICT (device_id) DO NOTHING"
            elif "INTO BUSINESSES" in upper:
                s = s.rstrip().rstrip(";") + " ON CONFLICT (id) DO NOTHING"
            elif "INTO ADMINS" in upper:
                s = s.rstrip().rstrip(";") + " ON CONFLICT (username) DO NOTHING"
            else:
                s = s.rstrip().rstrip(";") + " ON CONFLICT DO NOTHING"
    out = []
    in_single = False
    for ch in s:
        if ch == "'":
            in_single = not in_single
            out.append(ch)
        elif ch == "?" and not in_single:
            out.append("%s")
        else:
            out.append(ch)
    return "".join(out)


class _PgCursor:
    def __init__(self, cursor, rowcount=0, lastrowid=None):
        self._cursor = cursor
        self.rowcount = rowcount
        self.lastrowid = lastrowid

    def fetchone(self):
        return self._cursor.fetchone()

    def fetchall(self):
        return self._cursor.fetchall()


class _PgConnection:
    def __init__(self, conn):
        self._conn = conn

    def execute(self, sql, args=()):
        translated = _pg_translate(sql)
        wants_id = False
        upper = translated.lstrip().upper()
        if upper.startswith("INSERT") and "RETURNING" not in upper:
            no_id_tables = (
                "INTO ROLE_PERMISSIONS", "INTO USER_ROLES",
                "INTO PLATFORM_SETTINGS", "INTO LOGIN_ATTEMPTS",
                "INTO ACTIVITY_LOGS",
            )
            if not any(t in upper for t in no_id_tables):
                translated = translated.rstrip().rstrip(";") + " RETURNING id"
                wants_id = True
        cur = self._conn.cursor()
        cur.execute(translated, args)
        lastrowid = None
        if wants_id:
            row = cur.fetchone()
            if row:
                try:
                    lastrowid = row["id"]
                except Exception:
                    lastrowid = row[0]
        return _PgCursor(cur, rowcount=cur.rowcount, lastrowid=lastrowid)

    def executescript(self, sql):
        cur = self._conn.cursor()
        for stmt in _split_sql(sql):
            stmt = stmt.strip()
            if stmt:
                cur.execute(stmt)
        return _PgCursor(cur)

    def commit(self):
        self._conn.commit()

    def rollback(self):
        self._conn.rollback()

    def close(self):
        self._conn.close()

    def __enter__(self):
        return self

    def __exit__(self, exc_type, exc, tb):
        if exc_type:
            self.rollback()
        else:
            self.commit()
        return False


def _split_sql(sql):
    stmts = []
    buf = []
    in_single = False
    for ch in sql:
        if ch == "'":
            in_single = not in_single
        if ch == ';' and not in_single:
            stmts.append(''.join(buf))
            buf = []
        else:
            buf.append(ch)
    tail = ''.join(buf).strip()
    if tail:
        stmts.append(tail)
    return stmts


# ---------------- Public API ----------------

def connect(path=None):
    if is_postgres():
        return _connect_postgres(database_url())
    return _connect_sqlite(path)


def _connect_sqlite(path=None):
    connection = sqlite3.connect(path or db_path(), check_same_thread=False)
    connection.row_factory = sqlite3.Row
    connection.execute("PRAGMA foreign_keys = ON")
    return connection


def _connect_postgres(url):
    try:
        import psycopg
        from psycopg.rows import dict_row
    except Exception as e:
        raise RuntimeError(
            "PostgreSQL support requires psycopg. Install with: pip install 'psycopg[binary]>=3.1'"
        ) from e
    normalized = url
    if normalized.startswith("postgres://"):
        normalized = "postgresql://" + normalized[len("postgres://"):]
    conn = psycopg.connect(normalized, row_factory=dict_row, autocommit=False)
    return _PgConnection(conn)


def _columns(connection, table):
    if is_postgres():
        rows = connection.execute(
            "SELECT column_name AS name FROM information_schema.columns WHERE table_schema='public' AND table_name=?",
            (table,),
        ).fetchall()
        return {row["name"] for row in rows}
    return {row["name"] for row in connection.execute("PRAGMA table_info(" + table + ")").fetchall()}


def ensure_migrations(connection):
    if is_postgres():
        _ensure_postgres_schema(connection)
        _ensure_postgres_migrations(connection)
        connection.commit()
        return
    if "app_type" not in _columns(connection, "sessions"):
        connection.execute("ALTER TABLE sessions ADD COLUMN app_type TEXT")
    if "role" not in _columns(connection, "admins"):
        connection.execute("ALTER TABLE admins ADD COLUMN role TEXT NOT NULL DEFAULT 'BUSINESS_ADMIN'")
    if "app_type" not in _columns(connection, "admins"):
        connection.execute("ALTER TABLE admins ADD COLUMN app_type TEXT NOT NULL DEFAULT 'business'")
    if "employee_creation_unlocked" not in _columns(connection, "admins"):
        connection.execute("ALTER TABLE admins ADD COLUMN employee_creation_unlocked INTEGER NOT NULL DEFAULT 0")
    connection.execute("UPDATE admins SET role = 'BUSINESS_ADMIN' WHERE role IS NULL OR trim(role) = '' OR role = 'ADMIN'")
    connection.execute("UPDATE admins SET app_type = 'business' WHERE app_type IS NULL OR trim(app_type) = ''")
    if "employee_id" not in _columns(connection, "users"):
        connection.execute("ALTER TABLE users ADD COLUMN employee_id TEXT")
    if "permissions" not in _columns(connection, "users"):
        connection.execute("ALTER TABLE users ADD COLUMN permissions TEXT")
    connection.execute("CREATE INDEX IF NOT EXISTS idx_users_employee_id ON users(employee_id)")
    sync_sql = connection.execute("SELECT sql FROM sqlite_master WHERE type='table' AND name='sync_records'").fetchone()
    if sync_sql and sync_sql["sql"]:
        normalized = "".join(sync_sql["sql"].split()).lower()
        if "unique(entity,entity_id)" in normalized:
            connection.executescript("""
                CREATE TABLE IF NOT EXISTS sync_records_v2 (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    business_id INTEGER NOT NULL,
                    entity TEXT NOT NULL,
                    entity_id TEXT NOT NULL,
                    operation TEXT,
                    payload TEXT,
                    updated_at TEXT,
                    UNIQUE (business_id, entity, entity_id)
                );
                INSERT OR IGNORE INTO sync_records_v2
                    (id, business_id, entity, entity_id, operation, payload, updated_at)
                SELECT id, IFNULL(business_id, 0), entity, entity_id, operation, payload, updated_at FROM sync_records;
                DROP TABLE sync_records;
                ALTER TABLE sync_records_v2 RENAME TO sync_records;
                CREATE INDEX IF NOT EXISTS idx_sync_business ON sync_records(business_id);
            """)
    connection.commit()


def _ensure_postgres_schema(connection):
    statements = [
        """CREATE TABLE IF NOT EXISTS super_admin (id INTEGER PRIMARY KEY CHECK (id = 1), username TEXT UNIQUE NOT NULL, password_hash TEXT NOT NULL, salt TEXT NOT NULL, failed_attempts INTEGER DEFAULT 0, locked_until BIGINT DEFAULT 0, created_at TEXT, updated_at TEXT)""",
        """CREATE TABLE IF NOT EXISTS businesses (id BIGSERIAL PRIMARY KEY, business_code TEXT UNIQUE, name TEXT NOT NULL, owner_admin_id BIGINT, address TEXT, city TEXT, phone TEXT, status TEXT DEFAULT 'ACTIVE', created_at TEXT)""",
        """CREATE TABLE IF NOT EXISTS admins (id BIGSERIAL PRIMARY KEY, username TEXT UNIQUE NOT NULL, display_name TEXT, email TEXT, phone TEXT, password_hash TEXT NOT NULL, salt TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'ACTIVE', role TEXT NOT NULL DEFAULT 'BUSINESS_ADMIN', app_type TEXT NOT NULL DEFAULT 'business', employee_creation_unlocked INTEGER NOT NULL DEFAULT 0, business_id BIGINT, license_id BIGINT, expiry_date TEXT, permissions TEXT, failed_attempts INTEGER DEFAULT 0, locked_until BIGINT DEFAULT 0, created_at TEXT, updated_at TEXT, last_login_at TEXT)""",
        """CREATE TABLE IF NOT EXISTS branches (id BIGSERIAL PRIMARY KEY, code TEXT UNIQUE, name TEXT NOT NULL, business_id BIGINT, address TEXT, phone TEXT, manager TEXT, is_active INTEGER DEFAULT 1, created_at TEXT)""",
        """CREATE TABLE IF NOT EXISTS warehouses (id BIGSERIAL PRIMARY KEY, code TEXT UNIQUE, name TEXT NOT NULL, business_id BIGINT NOT NULL, branch_id BIGINT, location TEXT, manager TEXT, phone TEXT, is_active INTEGER DEFAULT 1, created_at TEXT)""",
        """CREATE TABLE IF NOT EXISTS users (id BIGSERIAL PRIMARY KEY, business_id BIGINT NOT NULL, branch_id BIGINT, employee_id TEXT, username TEXT UNIQUE NOT NULL, display_name TEXT, phone TEXT, password_hash TEXT NOT NULL, salt TEXT NOT NULL, status TEXT NOT NULL DEFAULT 'ACTIVE', permissions TEXT, failed_attempts INTEGER DEFAULT 0, locked_until BIGINT DEFAULT 0, created_at TEXT, updated_at TEXT, last_login_at TEXT)""",
        """CREATE TABLE IF NOT EXISTS roles (id BIGSERIAL PRIMARY KEY, business_id BIGINT, name TEXT NOT NULL, description TEXT, is_system INTEGER DEFAULT 0, created_at TEXT)""",
        """CREATE TABLE IF NOT EXISTS permissions (id BIGSERIAL PRIMARY KEY, code TEXT UNIQUE NOT NULL, name TEXT, category TEXT)""",
        """CREATE TABLE IF NOT EXISTS role_permissions (role_id BIGINT NOT NULL, permission_id BIGINT NOT NULL, PRIMARY KEY (role_id, permission_id))""",
        """CREATE TABLE IF NOT EXISTS user_roles (user_id BIGINT NOT NULL, role_id BIGINT NOT NULL, PRIMARY KEY (user_id, role_id))""",
        """CREATE TABLE IF NOT EXISTS licenses (id BIGSERIAL PRIMARY KEY, license_key TEXT UNIQUE NOT NULL, admin_id BIGINT, business_id BIGINT, status TEXT DEFAULT 'UNUSED', activation_date TEXT, expiry_date TEXT, max_devices INTEGER DEFAULT 1, notes TEXT, created_at TEXT, updated_at TEXT)""",
        """CREATE TABLE IF NOT EXISTS registered_devices (id BIGSERIAL PRIMARY KEY, device_id TEXT UNIQUE NOT NULL, admin_id BIGINT, license_id BIGINT, device_name TEXT, app_version TEXT, status TEXT DEFAULT 'ACTIVE', registered_at TEXT, last_seen_at TEXT)""",
        """CREATE TABLE IF NOT EXISTS activity_logs (id BIGSERIAL PRIMARY KEY, actor_type TEXT, actor_id BIGINT, business_id BIGINT, action TEXT NOT NULL, entity TEXT, entity_id BIGINT, details TEXT, created_at TEXT)""",
        """CREATE TABLE IF NOT EXISTS sessions (id BIGSERIAL PRIMARY KEY, token_hash TEXT UNIQUE NOT NULL, principal_type TEXT NOT NULL, principal_id BIGINT NOT NULL, business_id BIGINT, device_id TEXT, app_type TEXT, created_at BIGINT, expires_at BIGINT, revoked INTEGER DEFAULT 0)""",
        """CREATE TABLE IF NOT EXISTS login_attempts (id BIGSERIAL PRIMARY KEY, username TEXT, principal_type TEXT, success INTEGER, device_id TEXT, created_at TEXT)""",
        """CREATE TABLE IF NOT EXISTS platform_settings (setting_key TEXT PRIMARY KEY, setting_value TEXT)""",
        """CREATE TABLE IF NOT EXISTS sync_records (id BIGSERIAL PRIMARY KEY, business_id BIGINT NOT NULL, entity TEXT NOT NULL, entity_id TEXT NOT NULL, operation TEXT, payload TEXT, updated_at TEXT, UNIQUE (business_id, entity, entity_id))""",
        "CREATE INDEX IF NOT EXISTS idx_admins_business ON admins(business_id)",
        "CREATE INDEX IF NOT EXISTS idx_users_business ON users(business_id)",
        "CREATE INDEX IF NOT EXISTS idx_users_employee_id ON users(employee_id)",
        "CREATE INDEX IF NOT EXISTS idx_branches_business ON branches(business_id)",
        "CREATE INDEX IF NOT EXISTS idx_warehouses_business ON warehouses(business_id)",
        "CREATE INDEX IF NOT EXISTS idx_warehouses_branch ON warehouses(branch_id)",
        "CREATE INDEX IF NOT EXISTS idx_roles_business ON roles(business_id)",
        "CREATE INDEX IF NOT EXISTS idx_licenses_admin ON licenses(admin_id)",
        "CREATE INDEX IF NOT EXISTS idx_devices_admin ON registered_devices(admin_id)",
        "CREATE INDEX IF NOT EXISTS idx_sessions_token ON sessions(token_hash)",
        "CREATE INDEX IF NOT EXISTS idx_sync_business ON sync_records(business_id)",
    ]
    for stmt in statements:
        connection.execute(stmt)


def _ensure_postgres_migrations(connection):
    def has_col(table, col):
        return col in _columns(connection, table)
    if not has_col('sessions', 'app_type'):
        connection.execute("ALTER TABLE sessions ADD COLUMN app_type TEXT")
    if not has_col('admins', 'role'):
        connection.execute("ALTER TABLE admins ADD COLUMN role TEXT NOT NULL DEFAULT 'BUSINESS_ADMIN'")
    if not has_col('admins', 'app_type'):
        connection.execute("ALTER TABLE admins ADD COLUMN app_type TEXT NOT NULL DEFAULT 'business'")
    if not has_col('admins', 'employee_creation_unlocked'):
        connection.execute("ALTER TABLE admins ADD COLUMN employee_creation_unlocked INTEGER NOT NULL DEFAULT 0")
    if not has_col('users', 'employee_id'):
        connection.execute("ALTER TABLE users ADD COLUMN employee_id TEXT")
    if not has_col('users', 'permissions'):
        connection.execute("ALTER TABLE users ADD COLUMN permissions TEXT")
    connection.execute("UPDATE admins SET role = 'BUSINESS_ADMIN' WHERE role IS NULL OR trim(role) = '' OR role = 'ADMIN'")
    connection.execute("UPDATE admins SET app_type = 'business' WHERE app_type IS NULL OR trim(app_type) = ''")


def init_db(path=None):
    connection = connect(path)
    try:
        if is_postgres():
            ensure_migrations(connection)
            seed_permissions(connection)
            connection.commit()
        else:
            with open(SCHEMA_PATH, "r", encoding="utf-8") as schema:
                connection.executescript(schema.read())
            ensure_migrations(connection)
            seed_permissions(connection)
            connection.commit()
    finally:
        connection.close()


def seed_permissions(connection):
    for code, name, category in PERMISSIONS:
        connection.execute(
            "INSERT OR IGNORE INTO permissions (code, name, category) VALUES (?, ?, ?)",
            (code, name, category),
        )


def permission_codes(connection):
    rows = connection.execute("SELECT code FROM permissions").fetchall()
    return [row["code"] for row in rows]


def log_activity(connection, actor_type, actor_id, business_id,
                 action, entity=None, entity_id=None, details=None):
    connection.execute(
        "INSERT INTO activity_logs (actor_type, actor_id, business_id, action, entity, entity_id, details, created_at) "
        "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
        (actor_type, actor_id, business_id, action, entity, entity_id, details, now()),
    )


def create_business(connection, name, address=None, city=None, phone=None):
    code = "BIZ-" + datetime.now().strftime("%Y%m%d%H%M%S%f")
    cursor = connection.execute(
        "INSERT INTO businesses (business_code, name, address, city, phone, status, created_at) VALUES (?, ?, ?, ?, ?, 'ACTIVE', ?)",
        (code, name, address, city, phone, now()),
    )
    business_id = cursor.lastrowid
    create_default_roles(connection, business_id)
    return business_id


def create_default_roles(connection, business_id):
    for name, description, spec in DEFAULT_ROLES:
        cursor = connection.execute(
            "INSERT INTO roles (business_id, name, description, is_system, created_at) VALUES (?, ?, ?, 1, ?)",
            (business_id, name, description, now()),
        )
        role_id = cursor.lastrowid
        assign_default_permissions(connection, role_id, spec)


def assign_default_permissions(connection, role_id, spec):
    if not spec:
        return
    if spec == "ALL":
        connection.execute(
            "INSERT OR IGNORE INTO role_permissions (role_id, permission_id) SELECT ?, id FROM permissions",
            (role_id,),
        )
        return
    for code in spec.split(","):
        connection.execute(
            "INSERT OR IGNORE INTO role_permissions (role_id, permission_id) SELECT ?, id FROM permissions WHERE code = ?",
            (role_id, code.strip()),
        )


def get_setting(connection, key, default=None):
    row = connection.execute(
        "SELECT setting_value FROM platform_settings WHERE setting_key = ?",
        (key,),
    ).fetchone()
    return row["setting_value"] if row else default


def set_setting(connection, key, value):
    connection.execute(
        "INSERT OR REPLACE INTO platform_settings (setting_key, setting_value) VALUES (?, ?)",
        (key, value),
    )
