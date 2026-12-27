CREATE TABLE architecture.change_proposals (
    id uuid PRIMARY KEY,
    architecture_id uuid NOT NULL,
    base_version_id uuid NOT NULL,
    owner_id uuid NOT NULL REFERENCES architecture.users(id),
    patch jsonb NOT NULL CHECK (jsonb_typeof(patch) = 'object'),
    state text NOT NULL DEFAULT 'OPEN' CHECK (state IN ('OPEN','ACCEPTED','REJECTED')),
    selected uuid[],
    applied_version_id uuid,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    resolved_at timestamptz,
    FOREIGN KEY (architecture_id,base_version_id) REFERENCES architecture.versions(architecture_id,id),
    FOREIGN KEY (architecture_id,applied_version_id) REFERENCES architecture.versions(architecture_id,id),
    CHECK ((state='ACCEPTED') = (applied_version_id IS NOT NULL AND selected IS NOT NULL))
);
CREATE INDEX change_by_architecture ON architecture.change_proposals(architecture_id,owner_id,state);
