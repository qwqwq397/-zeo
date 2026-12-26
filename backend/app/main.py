from contextlib import asynccontextmanager

from fastapi import FastAPI
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse

from app import demo
from app.db.database import Base, db_path, engine
from app.environment import BETA, DEVELOPMENT
from app.modules.agent import router as agent
from app.modules.auth import router as auth
from app.modules.me import extras, practices, router as profiles
from app.modules.media import router as media
from app.modules.moments import film, plum_jobs, plum_worker, router as moments
from app.modules.plants import router as plants
from app.modules.portraits import router as portraits, worker as portrait_worker
from app.modules.relationships import link, router as relationships


@asynccontextmanager
async def lifespan(app: FastAPI):
    db_path.parent.mkdir(parents=True, exist_ok=True)
    Base.metadata.create_all(engine)
    media.prepare_storage()
    try:
        with plum_worker.worker(), portrait_worker.worker():
            yield
    finally:
        engine.dispose()


app = FastAPI(title="我爱你 · 梅间", lifespan=lifespan,
              openapi_url="/openapi.json" if DEVELOPMENT else None)
for module in (auth, relationships, profiles, extras, practices, media, moments,
               plum_jobs, portraits, plants, link, agent, demo):
    app.include_router(module.router, prefix="/api/v1")
if not BETA:  # The standalone film renderer requires macOS.
    app.include_router(film.router, prefix="/api/v1")


@app.exception_handler(RequestValidationError)
async def invalid_form(request, exc):
    # Do not echo rejected input such as passwords.
    message = "请检查内容和格式后重试"
    if BETA and request.url.path in ("/api/v1/auth/register", "/api/v1/auth/login"):
        message = "用户名需 1 至 32 个字，密码需 8 至 128 个字符，不能全为空格"
    elif "/auth/" in request.url.path:
        message = "请填写用户名和密码"
    elif "/film/" in request.url.path:
        message = "请选择 1 到 5 条不同的点滴，片名最多 24 个字"
    elif request.url.path.endswith("/join"):
        message = "请输入 8 位数字邀请码"
    return JSONResponse(status_code=422, content={"detail": message})


@app.get("/health")
def health():
    return {"status": "ok"}
