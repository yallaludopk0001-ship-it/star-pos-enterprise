from fastapi import FastAPI

app = FastAPI(
    title="STAR POS Enterprise",
    description="Enterprise POS and Smart Distribution System",
    version="1.0.0"
)

@app.get("/")
def home():
    return {
        "company": "STAR POS",
        "system": "Enterprise POS",
        "status": "Running",
        "version": "1.0.0"
    }

@app.get("/health")
def health():
    return {"status": "healthy"}