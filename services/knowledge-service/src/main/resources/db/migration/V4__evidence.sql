ALTER TABLE knowledge.documents
    ADD COLUMN filename text,
    ADD COLUMN revision int NOT NULL DEFAULT 1,
    ADD COLUMN original bytea,
    ADD COLUMN content_hash text,
    ADD COLUMN indexed_at timestamptz,
    ADD COLUMN model_version text,
    ADD COLUMN failure text,
    ADD COLUMN attempt uuid,
    ADD COLUMN correlation text,
    ADD COLUMN stage text,
    ADD COLUMN submitted_at timestamptz NOT NULL DEFAULT now();
UPDATE knowledge.documents SET filename=id::text || '.txt', original=convert_to(content,'UTF8'),
    content_hash=encode(sha256(convert_to(content,'UTF8')), 'hex'), stage='LEGACY';
ALTER TABLE knowledge.documents ALTER COLUMN filename SET NOT NULL,
    ALTER COLUMN content_hash SET NOT NULL, ALTER COLUMN original SET NOT NULL;
CREATE UNIQUE INDEX document_revision ON knowledge.documents(project_id,owner_id,filename,revision);
CREATE INDEX document_hash ON knowledge.documents(project_id,owner_id,content_hash);
CREATE TABLE knowledge.chunks (
    id uuid PRIMARY KEY,
    document_id uuid NOT NULL REFERENCES knowledge.documents(id) ON DELETE CASCADE,
    project_id uuid NOT NULL,
    owner_id uuid NOT NULL,
    ordinal int NOT NULL,
    page int,
    section text NOT NULL,
    body text NOT NULL,
    hash text NOT NULL,
    suspect boolean NOT NULL,
    embedding public.vector(384),
    model_version text NOT NULL,
    indexed_at timestamptz NOT NULL DEFAULT now(),
    terms tsvector GENERATED ALWAYS AS
        (to_tsvector('english',section || ' ' || body)) STORED,
    UNIQUE(document_id,ordinal)
);
CREATE INDEX chunk_scope ON knowledge.chunks(project_id,owner_id,model_version);
CREATE INDEX chunk_text ON knowledge.chunks USING gin(terms);
