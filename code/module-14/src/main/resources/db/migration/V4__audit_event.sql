-- Who did what, on whose behalf, with what result (14.05). Rows are added, never changed: the database refuses
-- updates, deletes and truncation, so the service that writes the trail cannot rewrite it.
create table audit_event (
    id           bigint generated always as identity primary key,
    occurred_at  timestamptz not null default now(),
    actor        text,
    role         text,
    on_behalf_of text,
    action       text not null,
    target       text,
    outcome      text not null,
    trace_id     text
);

create function audit_event_append_only() returns trigger language plpgsql as $$
begin
    raise exception 'audit_event is append-only';
end
$$;

create trigger audit_event_no_change before update or delete on audit_event
    for each row execute function audit_event_append_only();
create trigger audit_event_no_truncate before truncate on audit_event
    for each statement execute function audit_event_append_only();
