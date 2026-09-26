from functools import lru_cache
from pathlib import Path

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict

AI_SERVICE_ROOT = Path(__file__).resolve().parents[1]
PROJECT_ROOT = AI_SERVICE_ROOT.parent
DEFAULT_UPLOAD_DIR = PROJECT_ROOT / "backend" / "uploads"


class Settings(BaseSettings):
    upload_dir: Path = Field(default=DEFAULT_UPLOAD_DIR, alias="UPLOAD_DIR")
    dashscope_api_key: str = Field(default="", alias="DASHSCOPE_API_KEY")
    dash_scope_api_key: str = Field(default="", alias="DASH_SCOPE_API_KEY")
    qwen_model: str = Field(default="qwen-plus", alias="QWEN_MODEL")
    qwen_models: str = Field(default="", alias="QWEN_MODELS")
    qwen_base_url: str = Field(
        default="https://dashscope.aliyuncs.com/compatible-mode/v1",
        alias="QWEN_BASE_URL",
    )
    qwen_request_timeout_seconds: int = Field(default=300, alias="QWEN_REQUEST_TIMEOUT_SECONDS")
    qwen_max_tokens: int = Field(default=8192, alias="QWEN_MAX_TOKENS")
    rag_model: str = Field(default="qwen-plus", alias="RAG_MODEL")
    embedding_model: str = Field(default="text-embedding-v4", alias="EMBEDDING_MODEL")

    model_config = SettingsConfigDict(
        extra="ignore",
        populate_by_name=True,
        env_file=AI_SERVICE_ROOT / ".env",
        env_file_encoding="utf-8",
    )

    @property
    def api_key(self) -> str:
        return self.dashscope_api_key or self.dash_scope_api_key

    @property
    def chat_models(self) -> list[str]:
        configured = [item.strip() for item in self.qwen_models.split(",") if item.strip()]
        candidates = configured or [self.qwen_model.strip()]
        return list(dict.fromkeys(item for item in candidates if item)) or ["qwen-plus"]

    @property
    def upload_root(self) -> Path:
        return self.upload_dir.resolve()


@lru_cache
def get_settings() -> Settings:
    return Settings()
