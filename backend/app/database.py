"""Server database: SQLite with the schema from schema.sql.

The Android app keeps its own local SQLite database for offline POS
operations. This server database is only for the platform administration
and synchronization APIs.
"""

import os
import sqlite3
from datetime import datetime
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parent.parent
DEFAULT_DB_PATH = BASE_DIR / "starpos_server.db"
SCHEMA_PATH = BASE_DIR / "schema.sql"

# Same permission catalog as the Android app (PlatformSchema.java).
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

# Default roles cloned for every business: name, description, permissions.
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


def db_path():
    return os.environ.get("STARPOS_SERVER_DB", str(DEFAULT_DB_PATH))


def connect(path=None):
    connection = sqlite3.connect(
        path or db_path(), check_same_thread=False
    )
    connection.row_factory = sqlite3.Row
    connection.execute("PRAGMA foreign_keys = ON")
    return connection


def now():
    return datetime.now().strftime("%Y-%m-%d %H:%M:%S")


def _columns(connection, table):
    return {
        row["name"]
        for row in connection.execute(
            "PRAGMA table_info(" + table + ")"
        ).fetchall()
    }


def ensure_migrations(connection):
    """Additive migrations for databases created by earlier versions."""
    if "app_type" not in _columns(connection, "sessions"):
        connection.execute("ALTER TABLE sessions ADD COLUMN app_type TEXT")

    if "role" not in _columns(connection, "admins"):
        connection.execute(
            "ALTER TABLE admins ADD COLUMN role TEXT "
            "NOT NULL DEFAULT 'BUSINESS_ADMIN'"
        )
    if "app_type" not in _columns(connection, "admins"):
        connection.execute(
            "ALTER TABLE admins ADD COLUMN app_type TEXT "
            "NOT NULL DEFAULT 'business'"
        )
    connection.execute(
        "UPDATE admins SET role = 'BUSINESS_ADMIN' "
        "WHERE role IS NULL OR trim(role) = '' OR role = 'ADMIN'"
    )
    connection.execute(
        "UPDATE admins SET app_type = 'business' "
        "WHERE app_type IS NULL OR trim(app_type) = ''"
    )

    if "employee_id" not in _columns(connection, "users"):
        connection.execute("ALTER TABLE users ADD COLUMN employee_id TEXT")
    if "permissions" not in _columns(connection, "users"):
        connection.execute("ALTER TABLE users ADD COLUMN permissions TEXT")
    connection.execute(
        "CREATE INDEX IF NOT EXISTS idx_users_employee_id "
        "ON users(employee_id)"
    )

    # Earlier servers enforced UNIQUE(entity, entity_id) globally, which let
    # two businesses overwrite each other's sync records. Rebuild only when
    # the legacy constraint is detected.
    sync_sql = connection.execute(
        "SELECT sql FROM sqlite_master WHERE type = 'table' "
        "AND name = 'sync_records'"
    ).fetchone()
    if sync_sql and sync_sql["sql"]:
        normalized = "".join(sync_sql["sql"].split()).lower()
        legacy_unique = "unique(entity,entity_id)" in normalized
        if legacy_unique:
            connection.executescript(
                """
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
                    (id, business_id, entity, entity_id, operation,
                     payload, updated_at)
                SELECT id, IFNULL(business_id, 0), entity, entity_id,
                       operation, payload, updated_at
                FROM sync_records;
                DROP TABLE sync_records;
                ALTER TABLE sync_records_v2 RENAME TO sync_records;
                CREATE INDEX IF NOT EXISTS idx_sync_business
                    ON sync_records(business_id);
                """
            )
    connection.commit()


def init_db(path=None):
    connection = connect(path)
    try:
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
            "INSERT OR IGNORE INTO permissions (code, name, category) "
            "VALUES (?, ?, ?)",
            (code, name, category),
        )


def permission_codes(connection):
    rows = connection.execute("SELECT code FROM permissions").fetchall()
    return [row["code"] for row in rows]


def log_activity(connection, actor_type, actor_id, business_id,
                 action, entity=None, entity_id=None, details=None):
    connection.execute(
        "INSERT INTO activity_logs (actor_type, actor_id, business_id, "
        "action, entity, entity_id, details, created_at) "
        "VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
        (actor_type, actor_id, business_id, action, entity,
         entity_id, details, now()),
    )


def create_business(connection, name, address=None, city=None, phone=None):
    code = "BIZ-" + datetime.now().strftime("%Y%m%d%H%M%S%f")
    cursor = connection.execute(
        "INSERT INTO businesses (business_code, name, address, city, phone, "
        "status, created_at) VALUES (?, ?, ?, ?, ?, 'ACTIVE', ?)",
        (code, name, address, city, phone, now()),
    )
    business_id = cursor.lastrowid
    create_default_roles(connection, business_id)
    return business_id


def create_default_roles(connection, business_id):
    for name, description, spec in DEFAULT_ROLES:
        cursor = connection.execute(
            "INSERT INTO roles (business_id, name, description, "
            "is_system, created_at) VALUES (?, ?, ?, 1, ?)",
            (business_id, name, description, now()),
        )
        role_id = cursor.lastrowid
        assign_default_permissions(connection, role_id, spec)


def assign_default_permissions(connection, role_id, spec):
    if not spec:
        return
    if spec == "ALL":
        connection.execute(
            "INSERT OR IGNORE INTO role_permissions (role_id, permission_id) "
            "SELECT ?, id FROM permissions",
            (role_id,),
        )
        return
    for code in spec.split(","):
        connection.execute(
            "INSERT OR IGNORE INTO role_permissions (role_id, permission_id) "
            "SELECT ?, id FROM permissions WHERE code = ?",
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
        "INSERT OR REPLACE INTO platform_settings (setting_key, setting_value) "
        "VALUES (?, ?)",
        (key, value),
    )
