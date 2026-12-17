import json
import logging
import uuid
from collections.abc import AsyncIterator

from fastapi import FastAPI, Header, HTTPException, Response
from fastapi.responses import StreamingResponse
from openai import APIConnectionError, APIStatusError, APITimeoutError
from pydantic import ValidationError

from app.config import settings
from app.llm_client import analyze_text, stream_text
from app.schemas import AnalyzeRequest, AnalyzeResponse, StreamRequest

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s | %(levelname)s | %(message)s",
)
logger = logging.getLogger("ai-worker")

app = FastAPI(
    title="AI Backend Engine - AI Worker",
    version="0.1.0",
)


@app.get("/health")
async def health() -> dict[str, str]:
    return {
        "status": "ok",
        "service": "ai-worker",
        "defaultProvider": settings.default_provider,
    }


@app.post("/internal/analyze", response_model=AnalyzeResponse)
async def analyze_endpoint(
        payload: AnalyzeRequest,
        response: Response,
        x_request_id: str | None = Header(default=None, alias="X-Request-Id"),
) -> AnalyzeResponse:
    req_id = x_request_id or str(uuid.uuid4())
    response.headers["X-Request-Id"] = req_id
    logger.info("[%s] /internal/analyze start | provider=%s", req_id, payload.provider or settings.default_provider)

    try:
        result = await analyze_text(
            text=payload.text,
            request_id=req_id,
            provider=payload.provider,
        )
    except ValueError as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc
    except ValidationError as exc:
        logger.error("[%s] LLM violated AnalysisPayload schema: %s", req_id, exc)
        raise HTTPException(status_code=502, detail="LLM returned malformed structured output") from exc
    except APITimeoutError as exc:
        logger.error("[%s] Upstream LLM timed out: %s", req_id, exc)
        raise HTTPException(status_code=504, detail="Upstream LLM request timed out") from exc
    except (APIStatusError, APIConnectionError) as exc:
        logger.error("[%s] Upstream LLM provider error: %s", req_id, exc)
        raise HTTPException(status_code=502, detail=f"Upstream LLM provider error: {exc}") from exc

    logger.info(
        "[%s] /internal/analyze done | provider=%s model=%s latencyMs=%d tokens=%d/%d",
        req_id,
        result.provider,
        result.model,
        result.latencyMs,
        result.promptTokens,
        result.completionTokens,
    )
    return result


@app.post("/internal/stream")
async def stream_endpoint(
        payload: StreamRequest,
        x_request_id: str | None = Header(default=None, alias="X-Request-Id"),
) -> StreamingResponse:
    req_id = x_request_id or str(uuid.uuid4())
    logger.info("[%s] /internal/stream start | provider=%s", req_id, payload.provider or settings.default_provider)

    async def event_generator() -> AsyncIterator[str]:
        try:
            async for token in stream_text(
                    text=payload.prompt,
                    provider=payload.provider,
            ):
                yield f"data: {json.dumps({'token': token})}\n\n"
            yield "data: [DONE]\n\n"
        except Exception as exc:
            logger.exception("[%s] Stream failed: %s", req_id, exc)
            yield f"event: error\ndata: {json.dumps({'error': str(exc)})}\n\n"

    return StreamingResponse(
        event_generator(),
        media_type="text/event-stream",
        headers={
            "Cache-Control": "no-cache",
            "Connection": "keep-alive",
            "X-Accel-Buffering": "no",
            "X-Request-Id": req_id,
        }
    )
