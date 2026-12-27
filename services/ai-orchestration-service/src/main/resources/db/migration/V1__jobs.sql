CREATE SCHEMA ai AUTHORIZATION CURRENT_USER;
CREATE TABLE ai.jobs (
    id uuid PRIMARY KEY,
    project_id uuid NOT NULL,
    owner_id uuid NOT NULL,
    kind text NOT NULL CHECK (kind IN ('ANALYSIS','GENERATION')),
    state text NOT NULL CHECK (state IN ('QUEUED','RUNNING','SUCCEEDED','FAILED')),
    correlation_id text NOT NULL,
    result jsonb,
    failure text,
    created_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX jobs_project ON ai.jobs(project_id,owner_id);
CREATE INDEX jobs_stale ON ai.jobs(created_at) WHERE state IN ('QUEUED','RUNNING');
CREATE TABLE ai.job_progress (
    seq bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_id uuid NOT NULL REFERENCES ai.jobs(id),
    state text NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE(job_id,state)
);
CREATE FUNCTION ai.record_progress() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO ai.job_progress(job_id,state) VALUES (NEW.id,NEW.state);
    RETURN NEW;
END $$;
CREATE TRIGGER job_changes AFTER INSERT OR UPDATE OF state ON ai.jobs
FOR EACH ROW EXECUTE FUNCTION ai.record_progress();
