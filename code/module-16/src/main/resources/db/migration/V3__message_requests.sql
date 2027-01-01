-- One row per message the chat backend sent with an Idempotency-Key (13.01): a retry of the same message finds
-- the first attempt, answered or still running, instead of running the assistant a second time.
create table message_request (
    conversation_id text not null references conversation (id) on delete cascade,
    message_id      text not null,
    started_at      timestamptz not null default now(),
    answer          text,
    trace_id        text,
    primary key (conversation_id, message_id)
);
