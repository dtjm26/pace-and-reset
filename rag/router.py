# ---------------------------------------------------------
# PACE & RESET - RAG RETRIEVAL API
# Author: Nurulhafizah Haron
#
# Purpose:
# Expose semantic retrieval and full training-plan retrieval
# through a FastAPI endpoint.
#
# This module does not generate chatbot answers.
# It only retrieves relevant knowledge from ChromaDB.
# ---------------------------------------------------------

import logging

from fastapi import APIRouter, HTTPException
from pydantic import BaseModel, Field

# Import retrieval functions from the RAG package.
from .retrieval import (
    connect_to_chromadb,
    retrieve_context
)


# ---------------------------------------------------------
# CONFIGURATION
# ---------------------------------------------------------
logger = logging.getLogger("pace-reset-rag")

# ---------------------------------------------------------
# RAG RELEVANCE CONFIGURATION
# ---------------------------------------------------------
# Initial experimental threshold based on retrieval testing.
MIN_SIMILARITY = 0.65

router = APIRouter(
    prefix="/rag",
    tags=["RAG Retrieval"]
)


# ---------------------------------------------------------
# REQUEST MODEL
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
class RetrieveRequest(BaseModel):
    """
    Request received from the .NET backend.

    Author: Nurulhafizah Haron
    """

    question: str = Field(
        min_length=1,
        max_length=2000
    )


# ---------------------------------------------------------
# RESPONSE MODELS
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
class RetrievedSource(BaseModel):
    """
    Metadata describing a retrieved knowledge section.

    Author: Nurulhafizah Haron
    """

    document: str
    section: str
    page: int
    similarity: float | None = None


class RetrieveResponse(BaseModel):
    """
    Response returned to the .NET backend.

    Author: Nurulhafizah Haron
    """

    mode: str
    context: str
    sources: list[RetrievedSource]


# ---------------------------------------------------------
# RAG RETRIEVAL ENDPOINT
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
@router.post(
    "/retrieve",
    response_model=RetrieveResponse
)
def retrieve_knowledge(request: RetrieveRequest):
    """
    Retrieve running and training knowledge.

    Workflow:
    1. Receive the user's question.
    2. Connect to ChromaDB.
    3. Select the appropriate retrieval strategy.
    4. Retrieve relevant knowledge sections.
    5. Return context and source metadata.
    """

    question = request.question.strip()

    if not question:
        raise HTTPException(
            status_code=422,
            detail="Question cannot be empty."
        )

    try:

        # Step 1: Connect to ChromaDB.
        collection = connect_to_chromadb()

        # Step 2: Retrieve relevant context.
        result = retrieve_context(
            collection,
            question
        )

        mode = result["mode"]
        retrieved_items = result["results"]

        # Step 3: Prepare the response.
        context_parts = []
        sources = []

        # ---------------------------------------------------------
        # FILTER IRRELEVANT SEMANTIC RESULTS
        # Limit ordinary semantic retrieval to three sections.
        # Full training-plan retrieval retains all plan sections.
        # ---------------------------------------------------------
        if mode == "semantic":

            # Keep only results meeting the relevance threshold.
            retrieved_items = [
                item
                for item in retrieved_items
                if item.get("similarity", 0) >= MIN_SIMILARITY
            ]

            # Return at most three relevant sections.
            retrieved_items = retrieved_items[:3]

            # No suitable running knowledge was found.
            if not retrieved_items:
                return RetrieveResponse(
                    mode="no_relevant_context",
                    context="",
                    sources=[]
                )

        for item in retrieved_items:

            metadata = item["metadata"]
            document_text = item["document"]

            source = RetrievedSource(
                document=metadata["source"],
                section=metadata["section"],
                page=metadata["page"],
                similarity=item.get("similarity")
            )

            sources.append(source)

            # ---------------------------------------------------------
            # FORMAT RETRIEVED CONTEXT
            # The document already contains its section heading.
            # Only add the source filename to avoid duplicate headings.
            # ---------------------------------------------------------
            context_parts.append(
                f"Source: {metadata['source']}\n"
                f"{document_text}"
            )

        return RetrieveResponse(
            mode=mode,
            context="\n\n".join(context_parts),
            sources=sources
        )

    except HTTPException:
        raise

    except Exception:
        logger.exception(
            "RAG retrieval failed."
        )

        raise HTTPException(
            status_code=503,
            detail="RAG retrieval service is unavailable."
        )