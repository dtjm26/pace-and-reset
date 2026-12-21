# Author: Nurulhafizah Haron
# Purpose:
# Provide reusable semantic retrieval and complete training-plan
# retrieval for the Pace & Reset RAG service.

import re
import os
import chromadb
import httpx


# ---------------------------------------------------------
# CONFIGURATION
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
# Allow different connection settings for Windows and Docker.
OLLAMA_URL = os.getenv(
    "OLLAMA_EMBED_URL",
    "http://localhost:11434/api/embed"
)

EMBEDDING_MODEL = os.getenv(
    "EMBEDDING_MODEL",
    "nomic-embed-text:latest"
)

CHROMA_HOST = os.getenv(
    "CHROMA_HOST",
    "localhost"
)

CHROMA_PORT = int(
    os.getenv("CHROMA_PORT", "8000")
)

COLLECTION_NAME = os.getenv(
    "CHROMA_COLLECTION",
    "running_knowledge"
)

TOP_K = 5
EMBEDDING_DIMENSIONS = 768

TRAINING_PLAN_SOURCE = "03_first_5k_training_plan.pdf"


# ---------------------------------------------------------
# GENERATE QUERY EMBEDDING
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def generate_query_embedding(question):
    """
    Generate a 768-dimensional query embedding using Ollama.

    Uses the search_query prefix required for retrieval.
    """

    response = httpx.post(
        OLLAMA_URL,
        json={
            "model": EMBEDDING_MODEL,
            "input": f"search_query: {question}"
        },
        timeout=120.0
    )

    response.raise_for_status()

    embedding = response.json()["embeddings"][0]

    if len(embedding) != EMBEDDING_DIMENSIONS:
        raise ValueError(
            f"Expected {EMBEDDING_DIMENSIONS} dimensions, "
            f"received {len(embedding)}."
        )

    return embedding


# ---------------------------------------------------------
# CONNECT TO CHROMADB
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def connect_to_chromadb():
    """
    Connect to the existing ChromaDB collection.
    """

    client = chromadb.HttpClient(
        host=CHROMA_HOST,
        port=CHROMA_PORT
    )

    return client.get_collection(
        name=COLLECTION_NAME
    )


# ---------------------------------------------------------
# CLASSIFY FULL TRAINING PLAN QUESTIONS
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def is_full_training_plan_question(question):
    """
    Identify questions requesting a complete running plan.

    A full-plan question should contain:
    1. A running or 5K-related topic.
    2. An intention to obtain training guidance.

    Questions about specific weeks, nutrition, or warm-ups
    should use normal semantic retrieval.

    Author: Nurulhafizah Haron
    """

    question_lower = question.lower().strip()

    # Identify questions about a specific training week.
    specific_week_pattern = r"(?<!-)\bweek\s+[1-8]\b"

    if re.search(specific_week_pattern, question_lower):
        return False

    # Identify the running topic.
    running_keywords = [
        "5k",
        "5 km",
        "five kilometre",
        "five kilometer",
        "running",
        "run",
        "jogging",
    ]

    # Identify an intention to obtain a training plan.
    plan_keywords = [
        "training plan",
        "running plan",
        "training programme",
        "training program",
        "train for",
        "prepare for",
        "complete my first",
        "eight-week",
        "8-week",
    ]

    # Exclude questions about specific subtopics.
    specific_topics = [
        "warm up",
        "warm-up",
        "cool down",
        "cool-down",
        "eat",
        "food",
        "nutrition",
        "hydration",
        "drink",
        "shoes",
        "injury",
    ]

    if any(topic in question_lower for topic in specific_topics):
        return False

    has_running_topic = any(
        keyword in question_lower
        for keyword in running_keywords
    )

    has_plan_intent = any(
        keyword in question_lower
        for keyword in plan_keywords
    )

    return has_running_topic and has_plan_intent


# ---------------------------------------------------------
# SEMANTIC RETRIEVAL
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def retrieve_documents(collection, question, top_k=TOP_K):
    """
    Retrieve the most semantically relevant document chunks.
    """

    query_embedding = generate_query_embedding(question)

    return collection.query(
        query_embeddings=[query_embedding],
        n_results=top_k,
        include=[
            "documents",
            "metadatas",
            "distances"
        ]
    )


# ---------------------------------------------------------
# COMPLETE TRAINING PLAN RETRIEVAL
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def retrieve_full_training_plan(collection):
    """
    Retrieve all sections of the first 5K training guide
    in their original order.
    """

    results = collection.get(
        where={"source": TRAINING_PLAN_SOURCE},
        include=[
            "documents",
            "metadatas"
        ]
    )

    items = sorted(
        zip(results["metadatas"], results["documents"]),
        key=lambda item: item[0]["chunk"]
    )

    return [
        {
            "document": document,
            "metadata": metadata
        }
        for metadata, document in items
    ]


# ---------------------------------------------------------
# UNIFIED RETRIEVAL
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def retrieve_context(collection, question):
    """
    Select the appropriate retrieval strategy.

    Full training-plan questions:
        Retrieve the complete 5K training guide.

    Other questions:
        Perform semantic similarity search.

    Returns:
        A dictionary containing retrieval mode and documents.
    """

    if is_full_training_plan_question(question):

        sections = retrieve_full_training_plan(collection)

        return {
            "mode": "full_training_plan",
            "results": sections
        }

    results = retrieve_documents(
        collection,
        question
    )

    documents = []

    for document, metadata, distance in zip(
        results["documents"][0],
        results["metadatas"][0],
        results["distances"][0]
    ):

        documents.append({
            "document": document,
            "metadata": metadata,
            "similarity": 1 - distance
        })

    return {
        "mode": "semantic",
        "results": documents
    }