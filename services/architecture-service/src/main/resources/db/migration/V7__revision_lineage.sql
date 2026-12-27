ALTER TABLE architecture.versions
    ADD COLUMN branch_name varchar(80) NOT NULL DEFAULT 'main',
    ADD COLUMN label varchar(120) NOT NULL DEFAULT '',
    ADD COLUMN notes varchar(2000) NOT NULL DEFAULT '',
    ADD COLUMN message varchar(500) NOT NULL DEFAULT 'Save architecture',
    ADD COLUMN merge_parent_id uuid,
    ADD COLUMN restored_from_id uuid,
    ADD FOREIGN KEY (architecture_id,merge_parent_id) REFERENCES architecture.versions(architecture_id,id),
    ADD FOREIGN KEY (architecture_id,restored_from_id) REFERENCES architecture.versions(architecture_id,id);
CREATE INDEX version_timeline ON architecture.versions(architecture_id,created_at DESC);

CREATE FUNCTION architecture.keep_version() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Architecture versions are append only';
END $$;
CREATE TRIGGER immutable_version BEFORE UPDATE OR DELETE ON architecture.versions
    FOR EACH ROW EXECUTE FUNCTION architecture.keep_version();

-- Rebuild accepted main decisions from snapshots that predate the index.
WITH seed AS (
    SELECT gen_random_uuid() event_id, p.id project, p.owner_id, a.id architecture_id,
           b.head_id, b.revision, d
    FROM architecture.projects p JOIN architecture.architectures a ON a.project_id=p.id
    JOIN architecture.branches b ON b.architecture_id=a.id AND b.name='main'
    JOIN architecture.versions v ON v.id=b.head_id
    CROSS JOIN LATERAL jsonb_array_elements(v.graph->'decisions') d
    WHERE p.deleted_at IS NULL AND a.deleted_at IS NULL AND d->>'status'='ACCEPTED'
)
INSERT INTO event_outbox(event_id,body)
SELECT event_id,jsonb_build_object('eventId',event_id,'eventType','ArchitectureDecisionChanged',
    'schemaVersion',1,'projectId',project,'correlationId',event_id,'timestamp',now(),
    'payload',jsonb_build_object('architectureId',architecture_id,'ownerId',owner_id,
        'decisionId',d->>'id','versionId',head_id,'revision',revision,'active',true,
        'title',d->>'title','text',d->>'rationale'))
FROM seed;
