# Author: Nurulhafizah Haron
# Purpose:
# Extract text from running guide PDFs, split the text into chunks,
# generate embeddings using Ollama, and store them in ChromaDB.

from pathlib import Path
import httpx
import chromadb

from pypdf import PdfReader

import re

import argparse
import os
import time

# ---------------------------------------------------------
# CONFIGURATION
# ---------------------------------------------------------
# Project directories
BASE_DIR = Path(__file__).resolve().parent
DOCUMENTS_DIR = BASE_DIR / "documents"

# Ollama configuration
# Same environment variables as retrieval.py; the defaults suit running on the host.
OLLAMA_URL = os.getenv(
    "OLLAMA_EMBED_URL",
    "http://localhost:11434/api/embed"
)
EMBEDDING_MODEL = os.getenv(
    "EMBEDDING_MODEL",
    "nomic-embed-text:latest"
)

# ChromaDB configuration
CHROMA_HOST = os.getenv("CHROMA_HOST", "localhost")
CHROMA_PORT = int(os.getenv("CHROMA_PORT", "8000"))
COLLECTION_NAME = os.getenv("CHROMA_COLLECTION", "running_knowledge")

# ChromaDB may still be starting when Docker Compose runs this script.
CHROMA_CONNECT_ATTEMPTS = 30
CHROMA_RETRY_SECONDS = 2

# Text chunking configuration
CHUNK_SIZE = 700
CHUNK_OVERLAP = 150

# Number of chunks sent to Ollama per request
EMBEDDING_BATCH_SIZE = 32

# ---------------------------------------------------------
# DOCUMENT SECTION CONFIGURATION
# ---------------------------------------------------------
DOCUMENT_HEADINGS = {
    "01_beginner_running_fundamentals.pdf": [
        "Starting safely",
        "A simple first session",
        "Progression",
        "Effort and pacing",
        "Shoes and routes",
        "When to stop",
        "Quick checklist",
    ],
    "02_warmup_cooldown_and_form.pdf": [
        "Warm-up sequence",
        "Dynamic versus static stretching",
        "Running posture",
        "Breathing",
        "Cool-down",
        "Common mistakes",
        "Example prompt answer",
    ],
    "03_first_5k_training_plan.pdf": [
        "How to use this plan",
        "Week 1",
        "Week 2",
        "Week 3",
        "Week 4",
        "Week 5",
        "Week 6",
        "Week 7",
        "Week 8",
        "Race-day approach",
        "Adaptation and limitations",
    ],
    "04_recovery_sleep_and_injury_awareness.pdf": [
        "Recovery days",
        "Soreness versus warning signs",
        "Sleep consistency",
        "Training when tired",
        "Hydration basics",
        "Heat and humidity",
        "Return after a break",
    ],
    "05_training_tracking_and_faq.pdf": [
        "What to record",
        "Setting achievable goals",
        "Question: How often should a beginner run?",
        "Question: Is walking during a run okay?",
        "Question: Should every run be faster?",
        "Question: What if I miss a week?",
        "Question: Can a chatbot diagnose an injury?",
        "Question: How should I use Pace & Reset?",
        "Source and scope",
    ],

    # ---------------------------------------------------------
    # NUTRITION KNOWLEDGE DOCUMENTS
    # ---------------------------------------------------------
    "06_nutrition_fundamentals.pdf": [
        "Calories and energy",
        "Carbohydrates",
        "Protein",
        "Dietary fats",
        "Fibre and vegetables",
        "Hydration and drinks",
        "Reading a nutrition label",
        "Balanced meal example",
        "References and data provenance",
    ],

    "07_singapore_hawker_food_guide.pdf": [
        "How to use hawker calorie estimates",
        "Chicken rice: HPB recipe reference",
        "Steamed chicken rice: published serving example",
        "Fishball kway teow soup: HPB comparison",
        "Fried kway teow: HPB comparison",
        "Plain thosai and egg prata: HPB comparison",
        "Nasi lemak: HPB comparison",
        "Hawker meals without a verified figure",
        "Healthier hawker choices",
        "References and data provenance",
    ],

    "08_food_logging_and_portion_estimation.pdf": [
        "What a food log should capture",
        "Estimating a serving",
        "Recipe versus hawker portion",
        "Logging chicken rice",
        "Reading packaged-food labels",
        "Tracking calories across a day",
        "Food logging and macros",
        "Correcting a food entry",
        "When the source does not contain an answer",
        "Knowledge base versus application database",
        "References and data provenance",
    ],
}

# ---------------------------------------------------------
# EXTRACT DOCUMENT SECTIONS
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def extract_document_sections(pdf_path):
    """
    Extract document sections using known PDF headings.

    Returns:
        List of dictionaries containing:
        - source
        - page
        - section
        - content
    """

    headings = DOCUMENT_HEADINGS.get(pdf_path.name)

    if not headings:
        raise ValueError(
            f"No headings configured for {pdf_path.name}"
        )

    pages = extract_pdf_text(pdf_path)

    sections = []
    current_section = None
    detected_headings = []

    heading_lookup = {
        heading.strip(): heading
        for heading in headings
    }

    for page_data in pages:

        page_number = page_data["page"]

        for line in page_data["text"].splitlines():

            line = line.strip()

            if not line:
                continue

            # Ignore repeated page headers.
            if line.startswith("PACE & RESET"):
                continue

            # ---------------------------------------------------------
            # IGNORE NUTRITION PDF FOOTERS
            # ---------------------------------------------------------

            # Exclude repeated document-scope footers from RAG chunks.
            if line.startswith("Scope: General educational material."):
                continue

            if line.startswith(
                "measurements of a user's meal."
            ):
                continue

            # Ignore known document-description boilerplate.
            if line.startswith(
                "Original educational guide for document retrieval"
            ):
                continue

            # Detect section headings.
            if line in heading_lookup:

                if current_section is not None:
                    sections.append(current_section)

                current_section = {
                    "source": pdf_path.name,
                    "page": page_number,
                    "section": heading_lookup[line],
                    "content": "",
                }

                detected_headings.append(line)
                continue

            # Preserve content only after a recognized heading.
            if current_section is not None:
                current_section["content"] += line + " "

    if current_section is not None:
        sections.append(current_section)

    # Validate detected headings before returning.
    missing_headings = [
        heading
        for heading in headings
        if heading not in detected_headings
    ]

    if missing_headings:
        raise ValueError(
            f"Missing headings in {pdf_path.name}: "
            f"{missing_headings}"
        )

    # Normalize whitespace.
    for section in sections:
        section["content"] = re.sub(
            r"\s+",
            " ",
            section["content"]
        ).strip()

    # Reject empty sections.
    empty_sections = [
        section["section"]
        for section in sections
        if not section["content"]
    ]

    if empty_sections:
        raise ValueError(
            f"Empty sections in {pdf_path.name}: "
            f"{empty_sections}"
        )

    return sections

# ---------------------------------------------------------
# 1. EXTRACT TEXT FROM PDF
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def extract_pdf_text(pdf_path):
    """
    Extract text from every page of a PDF document.

    Returns:
        A list containing page numbers and extracted text.
    """

    reader = PdfReader(str(pdf_path))

    extracted_pages = []

    for page_number, page in enumerate(reader.pages, start=1):

        text = page.extract_text() or ""

        text = text.strip()

        if text:
            extracted_pages.append({
                "page": page_number,
                "text": text
            })

    return extracted_pages


# ---------------------------------------------------------
# 2. SPLIT TEXT INTO CHUNKS
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def split_into_chunks(
    text,
    chunk_size=700,
    overlap=150
):
    """
    Split text into sentence-aware chunks with overlap.

    This approach:
    1. Preserves complete sentences.
    2. Groups related sentences.
    3. Adds overlapping sentences for context.
    4. Avoids splitting words unnecessarily.
    """

    if chunk_size <= 0:
        raise ValueError("Chunk size must be positive.")

    if overlap < 0 or overlap >= chunk_size:
        raise ValueError("Invalid overlap size.")

    # Normalize whitespace.
    text = re.sub(r"\s+", " ", text).strip()

    # Split text into sentences.
    sentences = re.split(r"(?<=[.!?])\s+", text)

    sentences = [s.strip() for s in sentences if s.strip()]

    chunks = []
    current_sentences = []
    current_length = 0

    for sentence in sentences:

        sentence_length = len(sentence)

        if current_sentences and (
            current_length + sentence_length + 1 > chunk_size
        ):

            chunks.append(" ".join(current_sentences))

            # Retain complete sentences for overlap.
            overlap_sentences = []
            overlap_length = 0

            for previous in reversed(current_sentences):

                if overlap_length + len(previous) > overlap:
                    break

                overlap_sentences.insert(0, previous)
                overlap_length += len(previous) + 1

            current_sentences = overlap_sentences
            current_length = len(" ".join(current_sentences))

        current_sentences.append(sentence)
        current_length = len(" ".join(current_sentences))

    if current_sentences:
        final_chunk = " ".join(current_sentences)

        if not chunks or final_chunk != chunks[-1]:
            chunks.append(final_chunk)

    return chunks


# ---------------------------------------------------------
# 3. GENERATE EMBEDDINGS USING OLLAMA
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def generate_embeddings(texts):
    """
    Generate document embeddings using Ollama.

    The search_document prefix tells Nomic that these
    texts are documents intended for retrieval.
    """

    # Add the task prefix required for document retrieval.
    prefixed_texts = [
        f"search_document: {text}"
        for text in texts
    ]

    payload = {
        "model": EMBEDDING_MODEL,
        "input": prefixed_texts
    }

    try:
        response = httpx.post(
            OLLAMA_URL,
            json=payload,
            timeout=180.0
        )

        response.raise_for_status()

        data = response.json()
        embeddings = data["embeddings"]

        if len(embeddings) != len(texts):
            raise ValueError(
                "Embedding count does not match text count."
            )

        for embedding in embeddings:
            if len(embedding) != 768:
                raise ValueError(
                    f"Unexpected embedding dimension: "
                    f"{len(embedding)}"
                )

        return embeddings

    except httpx.HTTPError as error:
        raise RuntimeError(
            f"Failed to generate Ollama embeddings: {error}"
        ) from error


# ---------------------------------------------------------
# 4. CONNECT TO CHROMADB
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def connect_to_chromadb():
    """
    Connect to the ChromaDB server running in Docker.

    Returns:
        ChromaDB collection.
    """

    for attempt in range(1, CHROMA_CONNECT_ATTEMPTS + 1):
        try:
            client = chromadb.HttpClient(
                host=CHROMA_HOST,
                port=CHROMA_PORT
            )
            break
        except Exception as error:
            if attempt == CHROMA_CONNECT_ATTEMPTS:
                raise RuntimeError(
                    f"ChromaDB is not reachable at "
                    f"{CHROMA_HOST}:{CHROMA_PORT}: {error}"
                ) from error

            print(f"Waiting for ChromaDB (attempt {attempt})...")
            time.sleep(CHROMA_RETRY_SECONDS)

    collection = client.get_or_create_collection(
        name=COLLECTION_NAME,
        metadata={
            "description": "Pace and Reset running knowledge",
            "hnsw:space": "cosine"
        }
    )

    return collection


# ---------------------------------------------------------
# 5. INGEST A SINGLE PDF
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def ingest_pdf(collection, pdf_path):
    """
    Extract, embed and store section-aware PDF chunks.

    Each chunk contains:
    - Source PDF filename
    - Page number
    - Section heading
    - Chunk number
    """

    print(f"\nProcessing: {pdf_path.name}")

    # Step 1: Extract document sections.
    sections = extract_document_sections(pdf_path)

    if not sections:
        raise ValueError(
            f"No sections extracted from {pdf_path.name}"
        )

    print(f"Sections extracted: {len(sections)}")

    documents = []
    metadatas = []
    ids = []

    # Step 2: Prepare section-aware chunks.
    for section_number, section in enumerate(sections, start=1):

        # ---------------------------------------------------------
        # EXCLUDE NON-INSTRUCTIONAL SECTIONS
        # Exclude example chatbot answers from the knowledge base.
        # These examples are for demonstration, not source guidance.
        # ---------------------------------------------------------
        EXCLUDED_SECTIONS = {
            "Example prompt answer",
            "References and data provenance",
            "Source and scope",
        }

        if section["section"] in EXCLUDED_SECTIONS:
            continue

        # Include the section heading in the embedded text.
        # This helps the embedding model understand the topic.
        document_text = (
            f"Section: {section['section']}\n"
            f"{section['content']}"
        )

        documents.append(document_text)

        metadatas.append({
            "source": pdf_path.name,
            "page": section["page"],
            "section": section["section"],
            "chunk": section_number
        })

        ids.append(
            f"{pdf_path.stem}_section{section_number}"
        )

    print(f"Chunks prepared: {len(documents)}")

    # Step 3: Generate embeddings BEFORE deleting old records.
    all_embeddings = []

    for start in range(0, len(documents), EMBEDDING_BATCH_SIZE):

        end = start + EMBEDDING_BATCH_SIZE

        batch_documents = documents[start:end]

        embeddings = generate_embeddings(batch_documents)

        all_embeddings.extend(embeddings)

        print(
            f"Embeddings generated: "
            f"{len(all_embeddings)}/{len(documents)}"
        )

    # Step 4: Replace old chunks for this PDF.
    # Only delete after embeddings are generated successfully.
    collection.delete(
        where={"source": pdf_path.name}
    )

    # Step 5: Store new chunks and embeddings.
    for start in range(0, len(documents), EMBEDDING_BATCH_SIZE):

        end = start + EMBEDDING_BATCH_SIZE

        collection.upsert(
            ids=ids[start:end],
            documents=documents[start:end],
            embeddings=all_embeddings[start:end],
            metadatas=metadatas[start:end]
        )

        print(
            f"Stored chunks: "
            f"{min(end, len(documents))}/{len(documents)}"
        )

    print(f"Completed: {pdf_path.name}")

    return len(documents)


# ---------------------------------------------------------
# 6. MAIN INGESTION PROCESS
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
def main():
    """
    Process all PDF files inside the documents directory.
    """

    print("=" * 55)
    print("PACE & RESET - RAG DOCUMENT INGESTION")
    print("=" * 55)

    # Check document directory
    if not DOCUMENTS_DIR.exists():
        raise FileNotFoundError(
            f"Documents directory not found: {DOCUMENTS_DIR}"
        )

    # ---------------------------------------------------------
    # SELECT PDF DOCUMENTS FOR INGESTION
    # Supports full ingestion or one selected document.
    # ---------------------------------------------------------

    parser = argparse.ArgumentParser(
        description="Ingest Pace & Reset RAG knowledge documents."
    )

    selection = parser.add_mutually_exclusive_group(required=True)

    selection.add_argument(
        "--all",
        action="store_true",
        help="Ingest all configured PDF documents."
    )

    selection.add_argument(
        "--missing",
        action="store_true",
        help="Ingest only PDFs that have no chunks stored yet."
    )

    selection.add_argument(
        "--file",
        type=str,
        help="Ingest one PDF document by filename."
    )

    args = parser.parse_args()

    if args.all or args.missing:
        pdf_files = sorted(
            DOCUMENTS_DIR.glob("*.pdf")
        )
    else:
        selected_file = Path(args.file)

        if selected_file.name != args.file:
            parser.error("--file must be a filename, not a path.")

        pdf_files = [DOCUMENTS_DIR / selected_file.name]

        if not pdf_files[0].is_file():
            parser.error(
                f"PDF not found: {selected_file.name}"
            )

    for pdf_path in pdf_files:
        if pdf_path.name not in DOCUMENT_HEADINGS:
            parser.error(
                f"No heading configuration for {pdf_path.name}"
            )

    if not pdf_files:
        raise FileNotFoundError(
            "No PDF documents found in the documents directory."
        )

    print(f"\nPDF documents found: {len(pdf_files)}")

    # Connect to ChromaDB
    collection = connect_to_chromadb()

    print(f"Connected to collection: {COLLECTION_NAME}")

    # Used by Docker Compose so restarts do not reload everything.
    if args.missing:
        pdf_files = [
            pdf_path
            for pdf_path in pdf_files
            if not collection.get(
                where={"source": pdf_path.name},
                limit=1
            )["ids"]
        ]

        if not pdf_files:
            print("All documents are already loaded. Nothing to do.")
            return

    total_chunks = 0

    # Process every PDF
    for pdf_path in pdf_files:

        chunk_count = ingest_pdf(collection, pdf_path)

        total_chunks += chunk_count

    # Display final results
    print("\n" + "=" * 55)
    print("INGESTION COMPLETED")
    print("=" * 55)

    print(f"Documents processed: {len(pdf_files)}")
    print(f"Total chunks created: {total_chunks}")
    print(f"Total vectors stored: {collection.count()}")

    print("\nChromaDB collection:", COLLECTION_NAME)


# ---------------------------------------------------------
# PROGRAM ENTRY POINT
# Author: Nurulhafizah Haron
# ---------------------------------------------------------
if __name__ == "__main__":
    main()
