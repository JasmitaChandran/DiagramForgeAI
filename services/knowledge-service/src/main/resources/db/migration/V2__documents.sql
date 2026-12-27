CREATE TABLE knowledge.documents (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL,
    owner_id uuid NOT NULL,
    title varchar(200) NOT NULL,
    content text NOT NULL,
    state text NOT NULL CHECK (state IN ('QUEUED', 'INDEXED', 'FAILED')),
    search_vector tsvector,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX documents_project ON knowledge.documents(project_id,owner_id);
CREATE INDEX documents_search ON knowledge.documents USING gin(search_vector);
