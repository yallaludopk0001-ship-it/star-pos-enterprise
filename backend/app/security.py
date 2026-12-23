"""Password hashing, token generation and lockout helpers (stdlib only)."""

import hashlib
import hmac
import secrets
import time

PBKDF2_ITERATIONS = 120000

MAX_ATTEMPTS = 5
LOCK_SECONDS = 15 * 60

SESSION_HOURS = 12


def new_salt():
    return secrets.token_hex(16)


def hash_password(password, salt):
    return hashlib.pbkdf2_hmac(
        "sha256",
        password.encode("utf-8"),
        bytes.fromhex(salt),
        PBKDF2_ITERATIONS,
    ).hex()


def verify_password(password, salt, expected_hash):
    actual = hash_password(password, salt)
    return hmac.compare_digest(actual, expected_hash)


def new_token():
    return secrets.token_hex(32)


def hash_token(token):
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def is_locked(locked_until):
    try:
        return int(locked_until or 0) > time.time()
    except (TypeError, ValueError):
        return False


def lock_minutes_left(locked_until):
    return int((int(locked_until) - time.time()) / 60) + 1


def next_lock_state(attempts):
    """Returns (attempts, locked_until) after one more failed attempt."""
    attempts = (attempts or 0) + 1
    if attempts >= MAX_ATTEMPTS:
        return 0, int(time.time()) + LOCK_SECONDS
    return attempts, 0
