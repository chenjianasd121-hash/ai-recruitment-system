from fastapi import FastAPI

from app.api.parse import router as parse_router
from app.config import get_settings

app = FastAPI(title="AI Document Parse Service", version="0.1.0")
app.include_router(parse_router)


@app.get("/health")
def health() -> dict[str, object]:
    settings = get_settings()
    chat_models = settings.chat_models
    return {
        "status": "ok",
        "provider": "dashscope",
        "dashScopeKeyConfigured": bool(settings.api_key),
        "qwenModel": chat_models[0],
        "qwenModels": chat_models,
        "documentParseModel": chat_models[0],
        "matchExplanationModel": chat_models[0],
        "ragModel": settings.rag_model,
        "embeddingModel": settings.embedding_model,
    }
