# Author: Nurulhafizah Haron
# Purpose:
# Test semantic retrieval from ChromaDB using
# questions about the Pace & Reset running guides.
import re
import httpx
import chromadb

# ---------------------------------------------------------
# CONFIGURATION
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
OLLAMA_URL = "http://localhost:11434/api/embed"
EMBEDDING_MODEL = "nomic-embed-text:latest"

CHROMA_HOST = "localhost"
CHROMA_PORT = 8000

COLLECTION_NAME = "running_knowledge"

TOP_K = 5


# ---------------------------------------------------------
# 1. GENERATE QUERY EMBEDDING
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def generate_query_embedding(question):
    """
    Convert the user's question into an embedding vector.

    The search_query prefix tells Nomic that the text
    is a search query rather than a document.
    """

    payload = {
        "model": EMBEDDING_MODEL,
        "input": f"search_query: {question}"
    }

    try:
        response = httpx.post(
            OLLAMA_URL,
            json=payload,
            timeout=120.0
        )

        response.raise_for_status()

        embedding = response.json()["embeddings"][0]

        if len(embedding) != 768:
            raise ValueError(
                f"Unexpected embedding dimension: {len(embedding)}"
            )

        return embedding

    except httpx.HTTPError as error:
        raise RuntimeError(
            f"Failed to generate query embedding: {error}"
        ) from error


# ---------------------------------------------------------
# 2. CONNECT TO CHROMADB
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

    collection = client.get_collection(
        name=COLLECTION_NAME
    )

    return collection

# ---------------------------------------------------------
# CLASSIFY TRAINING PLAN QUESTIONS
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def is_full_training_plan_question(question):
    """
    Identify questions requesting a complete running plan.

    Uses regular expressions to avoid accidentally matching
    phrases such as 'eight-week 5K' as 'Week 5'.

    Author: Nurulhafizah Haron
    """

    question_lower = question.lower().strip()

    # Match a specific training week, e.g. "Week 3".
    # The negative lookbehind prevents matching "eight-week 5K".
    specific_week_pattern = r"(?<!-)\bweek\s+[1-8]\b"

    if re.search(specific_week_pattern, question_lower):
        return False

    # Check whether the question requests a training plan.
    training_keywords = [
        "5k",
        "5 km",
        "five kilometre",
        "five kilometer",
        "training plan",
        "running plan",
        "training programme",
        "training program",
    ]

    return any(
        keyword in question_lower
        for keyword in training_keywords
    )

# ---------------------------------------------------------
# RETRIEVE COMPLETE TRAINING PLAN
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def retrieve_full_training_plan(collection):
    """
    Retrieve all sections of the first 5K training guide.

    Sections are ordered according to their original
    position in the PDF.
    """

    results = collection.get(
        where={
            "source": "03_first_5k_training_plan.pdf"
        },
        include=[
            "documents",
            "metadatas"
        ]
    )

    items = sorted(
        zip(
            results["metadatas"],
            results["documents"]
        ),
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
# 3. RETRIEVE RELEVANT DOCUMENT CHUNKS
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def retrieve_documents(collection, question):
    """
    Search ChromaDB using the question embedding.

    Returns the top three most relevant document chunks.
    """

    query_embedding = generate_query_embedding(question)

    results = collection.query(
        query_embeddings=[query_embedding],
        n_results=TOP_K,
        include=[
            "documents",
            "metadatas",
            "distances"
        ]
    )

    return results


# ---------------------------------------------------------
# 4. DISPLAY RETRIEVED RESULTS
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def display_results(question, results):
    """
    Display the retrieved document chunks, their sources,
    cosine distances, and cosine similarity scores.
    """

    print("\n" + "=" * 65)
    print("RAG SEMANTIC RETRIEVAL RESULTS")
    print("=" * 65)

    print(f"\nQuestion: {question}")

    documents = results["documents"][0]
    metadatas = results["metadatas"][0]
    distances = results["distances"][0]

    for index, (document, metadata, distance) in enumerate(
        zip(documents, metadatas, distances),
        start=1
    ):

        print(f"\n--- Result {index} ---")

        # Display the source document and section metadata.
        print(f"Source: {metadata['source']}")
        print(f"Page: {metadata['page']}")
        print(f"Section: {metadata.get('section', 'Unknown')}")
        print(f"Chunk: {metadata['chunk']}")

        # Convert cosine distance into cosine similarity.
        similarity = 1 - distance

        print(f"Cosine distance: {distance:.4f}")
        print(f"Cosine similarity: {similarity:.4f}")

        print("\nRetrieved content:")
        print(document)

    print("\n" + "=" * 65)


# ---------------------------------------------------------
# 5. MAIN TEST PROCESS
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def main():
    """
    Run semantic retrieval tests using sample questions.
    """

    print("Connecting to ChromaDB...")

    collection = connect_to_chromadb()

    print(f"Collection: {COLLECTION_NAME}")
    print(f"Stored vectors: {collection.count()}")

    questions = [
        "How should someone prepare before jogging?",

        "I want to complete my first 5 km. How should I train?",

        "What should I do if I feel tired after sleeping poorly?"
    ]

    for question in questions:

        results = retrieve_documents(
            collection,
            question
        )

        display_results(question, results)

    # ---------------------------------------------------------
    # TEST COMPLETE TRAINING PLAN RETRIEVAL
    # ---------------------------------------------------------
    print("\n" + "=" * 65)
    print("FULL TRAINING PLAN RETRIEVAL TEST")
    print("=" * 65)

    question = "Can you give me a complete eight-week 5K training plan?"

    if is_full_training_plan_question(question):

        plan_sections = retrieve_full_training_plan(collection)

        print(f"\nQuestion: {question}")
        print(f"Sections retrieved: {len(plan_sections)}")

        for section in plan_sections:
            metadata = section["metadata"]

            print(
                f"{metadata['chunk']}. "
                f"{metadata['section']}"
            )


# ---------------------------------------------------------
# PROGRAM ENTRY POINT
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
if __name__ == "__main__":
    main()