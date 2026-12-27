CREATE TABLE architecture.drift_proposals (
    id uuid PRIMARY KEY,
    architecture_id uuid NOT NULL REFERENCES architecture.architectures(id),
    base_version_id uuid NOT NULL,
    branch varchar(80) NOT NULL,
    revision bigint NOT NULL CHECK (revision >= 0),
    findings jsonb NOT NULL,
    candidate jsonb NOT NULL,
    state varchar(12) NOT NULL DEFAULT 'OPEN' CHECK (state IN ('OPEN','ACCEPTED','REJECTED')),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    FOREIGN KEY (architecture_id,base_version_id) REFERENCES architecture.versions(architecture_id,id)
);
CREATE INDEX drift_proposals_by_architecture ON architecture.drift_proposals(architecture_id,created_at DESC);

CREATE TABLE architecture.request_workflows (
    id uuid PRIMARY KEY,
    architecture_id uuid NOT NULL REFERENCES architecture.architectures(id),
    version_id uuid NOT NULL,
    revision bigint NOT NULL DEFAULT 0 CHECK (revision >= 0),
    definition jsonb NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    FOREIGN KEY (architecture_id,version_id) REFERENCES architecture.versions(architecture_id,id)
);
CREATE INDEX workflows_by_architecture ON architecture.request_workflows(architecture_id,updated_at DESC);
