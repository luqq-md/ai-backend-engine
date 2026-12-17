from typing import Literal
from pydantic import BaseModel, Field


class AnalyzeRequest(BaseModel):
    text: str = Field(..., min_length=1, max_length=4000)
    provider: Literal["groq", "gemini"] | None = None


class AnalysisPayload(BaseModel):
    summary: str = Field(..., description="One-sentence concise summary of the input text")
    category: Literal["bug", "feature", "billing", "general"]
    sentiment: Literal["positive", "neutral", "negative"]
    actionItems: list[str] = Field(
        default_factory=list,
        max_length=5,
        description="Up to 5 concrete next steps extracted from the text",
    )
    confidence: float = Field(
        ...,
        ge=0.0,
        le=1.0,
        description="Confidence score between 0.0 and 1.0",
    )


class AnalyzeResponse(BaseModel):
    requestId: str
    provider: str
    model: str
    latencyMs: int
    promptTokens: int
    completionTokens: int
    analysis: AnalysisPayload


class StreamRequest(BaseModel):
    prompt: str = Field(..., min_length=1, max_length=4000)
    provider: Literal["groq", "gemini"] | None = None