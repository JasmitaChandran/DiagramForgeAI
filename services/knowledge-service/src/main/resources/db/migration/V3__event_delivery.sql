-- Tables are local to this service's database. Only published wire data crosses the boundary.
CREATE TABLE event_outbox (
    event_id uuid PRIMARY KEY,
    body jsonb NOT NULL,
    attempts integer NOT NULL DEFAULT 0,
    available_at timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz,
    parked_at timestamptz
);
CREATE INDEX pending_outbox ON event_outbox(available_at) WHERE published_at IS NULL AND parked_at IS NULL;
CREATE TABLE event_inbox (
    event_id uuid PRIMARY KEY,
    event_type text NOT NULL,
    project_id uuid NOT NULL,
    correlation_id text NOT NULL,
    received_at timestamptz NOT NULL DEFAULT now()
);
