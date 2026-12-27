CREATE TABLE knowledge.decisions (
    project_id uuid NOT NULL, owner_id uuid NOT NULL, architecture_id uuid NOT NULL,
    decision_id uuid NOT NULL, version_id uuid NOT NULL, revision bigint NOT NULL CHECK (revision>=0),
    active boolean NOT NULL, title varchar(120) NOT NULL, body text NOT NULL,
    terms tsvector GENERATED ALWAYS AS (to_tsvector('simple',title || ' ' || body)) STORED,
    PRIMARY KEY(project_id,owner_id,architecture_id,decision_id)
);
CREATE INDEX decision_terms ON knowledge.decisions USING gin(terms) WHERE active;
