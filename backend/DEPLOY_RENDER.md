# STAR POS Backend - Render Deployment

## What is ready in this repo
- FastAPI app: `app.main:app` (`backend/app/main.py`)
- Health check: `GET /health` (verifies DB connectivity; returns 503 when DB unavailable)
- DB layer: SQLite fallback for local/tests, PostgreSQL when `DATABASE_URL` is set
- Render blueprint: `backend/render.yaml`
- Procfile: `backend/Procfile`

## Render setup (manual steps required in Render dashboard)
1. Push this repo to GitHub (already done).
2. In Render, create a **PostgreSQL** database (persistent). Copy its **Internal Database URL**.
3. Create a **Web Service** from this GitHub repo.
   - Branch: `main`
   - Root Directory: `backend`
   - Runtime: `Python`
   - Build Command: `pip install -r requirements.txt`
   - Start Command: `uvicorn app.main:app --host 0.0.0.0 --port $PORT`
   - Health Check Path: `/health`
4. Set environment variables (Render Dashboard > Environment):
   - `DATABASE_URL` = (Render Postgres internal connection string)
   - `ENVIRONMENT` = `production`
   - `CORS_ORIGINS` = (only trusted admin web origins, if any; leave empty for mobile-only)
5. Deploy. Confirm:
   - `https://<your-service>.onrender.com/health` returns `{"status":"healthy","database":"ok"}`
   - `POST /api/setup` creates the first Super Admin (once)

## Security notes
- Do not commit secrets. Use Render Environment Variables.
- `DATABASE_URL` is secret.
- Passwords are PBKDF2-HMAC-SHA256 hashed; tokens are random and stored hashed.
- No production secrets are stored in this repo.

## Android apps
All three apps accept the server URL in their login/activation screens.
Use the real Render HTTPS URL (from Render dashboard) as the Server URL:
- Super Admin (`com.starpos.superadmin`): Super Admin login screen.
- Business (`com.starpos.enterprise`): License Activation + Admin Login screen.
- Employee (`com.starpos.employee`): Employee login screen (server-auth flow).

## Local verification
```bash
cd backend
python -m pytest -q
uvicorn app.main:app --reload
curl http://127.0.0.1:8000/health
```
