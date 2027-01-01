-- The policy index (9.04): chunks of the shop's policy documents with their vectors.
-- Derived state: rebuilt from the documents in policies/ whenever they or the embedding model change.
create extension if not exists vector;

create table policy_chunk (
    id              bigint generated always as identity primary key,
    document        text not null,
    section         text,
    content         text not null,
    content_hash    text not null,
    embedding_model text not null,
    embedding       vector(768) not null,
    indexed_at      timestamptz not null default now()
);

create index policy_chunk_by_document on policy_chunk (document);
-- No vector index: exact search over a few hundred chunks takes milliseconds, and an approximate
-- index (HNSW) can miss the nearest chunk without any sign that it did (9.05).
