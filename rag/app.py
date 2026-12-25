# ---------------------------------------------------------
# PACE & RESET - RAG DEVELOPMENT SERVER
# Author: Nurulhafizah Haron
#
# Purpose:
# Run the RAG router independently during development.
#
# This is separate from the existing Sleep Analysis agent.
# ---------------------------------------------------------

from fastapi import FastAPI

# Import the RAG router using the package structure.
from .router import router as rag_router


# ---------------------------------------------------------
# FASTAPI APPLICATION
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
app = FastAPI(
    title="Pace & Reset RAG Service",
    description="Retrieval service for running and training knowledge.",
    version="1.0.0"
)

app.include_router(rag_router)


@app.get("/health")
def health():
    """
    Basic service health check.

    Author: Nurulhafizah Haron
    """

    return {
        "status": "ok",
        "service": "rag"
    }