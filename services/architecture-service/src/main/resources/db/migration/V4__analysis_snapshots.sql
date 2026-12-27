CREATE TABLE architecture.snapshots (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES architecture.projects(id),
    graph jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX snapshots_project ON architecture.snapshots(project_id, created_at);
