import json
import time
from collections.abc import AsyncIterator

from openai import AsyncOpenAI

from app.config import settings
from app.schemas import AnalysisPayload, AnalyzeResponse

# Official OpenAI-compatible endpoints for both providers
GROQ_BASE_URL = "https://api.groq.com/openai/v1"
GEMINI_BASE_URL = "https://generativelanguage.googleapis.com/v1beta/openai/"

# Cache one AsyncOpenAI client per provider to reuse HTTP/TLS connection pools
_clients: dict[str, AsyncOpenAI] = {}

# Built once at import time so every request injects the exact Pydantic schema
ANALYSIS_SYSTEM_PROMPT = (
    "You are a precise backend text-analysis engine.\n"
    "Analyze the user's text and respond ONLY with a valid JSON object matching this exact schema:\n"
    f"{json.dumps(AnalysisPayload.model_json_schema(), indent=2)}\n"
    "Do not wrap the JSON in markdown fences or add any extra text."
)


def _get_provider_client(provider: str | None) -> tuple[str, str, AsyncOpenAI]:
    chosen = (provider or settings.default_provider).strip().lower()

    if chosen == "groq":
        api_key = settings.groq_api_key
        model = settings.groq_model
        base_url = GROQ_BASE_URL
    elif chosen == "gemini":
        api_key = settings.gemini_api_key
        model = settings.gemini_model
        base_url = GEMINI_BASE_URL
    else:
        raise ValueError(f"Unsupported provider '{chosen}'. Use 'groq' or 'gemini'.")

    if not api_key or api_key.startswith("your_"):
        raise ValueError(f"API key for provider '{chosen}' is missing in .env")

    if chosen not in _clients:
        _clients[chosen] = AsyncOpenAI(
            api_key=api_key,
            base_url=base_url,
            timeout=30.0,
            max_retries=2,
        )

    return chosen, model, _clients[chosen]


async def analyze_text(
        text: str,
        request_id: str,
        provider: str | None = None,
) -> AnalyzeResponse:
    chosen, model, client = _get_provider_client(provider)

    start = time.perf_counter()
    completion = await client.chat.completions.create(
        model=model,
        temperature=0.1,
        response_format={"type": "json_object"},
        messages=[
            {"role": "system", "content": ANALYSIS_SYSTEM_PROMPT},
            {"role": "user", "content": text},
        ],
    )
    latency_ms = int((time.perf_counter() - start) * 1000)

    raw_json = completion.choices[0].message.content or "{}"
    analysis = AnalysisPayload.model_validate_json(raw_json)

    usage = completion.usage
    return AnalyzeResponse(
        requestId=request_id,
        provider=chosen,
        model=model,
        latencyMs=latency_ms,
        promptTokens=usage.prompt_tokens if usage else 0,
        completionTokens=usage.completion_tokens if usage else 0,
        analysis=analysis,
    )


async def stream_text(
        text: str,
        provider: str | None = None,
) -> AsyncIterator[str]:
    _, model, client = _get_provider_client(provider)

    stream = await client.chat.completions.create(
        model=model,
        temperature=0.3,
        stream=True,
        messages=[
            {
                "role": "system",
                "content": "You are a concise, helpful backend engineering assistant.",
            },
            {"role": "user", "content": text},
        ],
    )

    async for chunk in stream:
        if not chunk.choices:
            continue
        delta = chunk.choices[0].delta.content
        if delta:
            yield delta