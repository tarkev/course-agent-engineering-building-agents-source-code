-- History: what was said in a conversation, kept for the conversation's life (9.01).
-- It records what the customer and the assistant said, never what is true: that is the shop's records.
create table conversation (
    id          text primary key,
    customer_id text not null,
    started_at  timestamptz not null default now()
);

create table conversation_turn (
    id              bigint generated always as identity primary key,
    conversation_id text not null references conversation (id) on delete cascade,
    question        text not null,
    answer          text not null,
    recorded_at     timestamptz not null default now()
);

create index conversation_turn_by_conversation on conversation_turn (conversation_id, id);
