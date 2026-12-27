ALTER TABLE architecture.projects
    ADD COLUMN revision bigint NOT NULL DEFAULT 0 CHECK (revision >= 0),
    ADD COLUMN deleted_at timestamptz;

CREATE TABLE architecture.architectures (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES architecture.projects(id),
    deleted_at timestamptz
);
CREATE INDEX active_architectures ON architecture.architectures(project_id) WHERE deleted_at IS NULL;

-- Full structured versions own their compact projection in the original snapshot API.
CREATE TABLE architecture.versions (
    id uuid PRIMARY KEY REFERENCES architecture.snapshots(id),
    architecture_id uuid NOT NULL REFERENCES architecture.architectures(id),
    parent_id uuid,
    author_id uuid NOT NULL REFERENCES architecture.users(id),
    name varchar(120) NOT NULL,
    description varchar(2000) NOT NULL,
    graph jsonb NOT NULL CHECK (jsonb_typeof(graph) = 'object'),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (architecture_id, id),
    FOREIGN KEY (architecture_id, parent_id) REFERENCES architecture.versions(architecture_id, id)
);

CREATE TABLE architecture.branches (
    architecture_id uuid NOT NULL,
    name varchar(80) NOT NULL,
    revision bigint NOT NULL CHECK (revision >= 0),
    head_id uuid NOT NULL,
    PRIMARY KEY (architecture_id, name),
    FOREIGN KEY (architecture_id, head_id) REFERENCES architecture.versions(architecture_id, id)
);
