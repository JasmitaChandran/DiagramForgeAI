ALTER TABLE ai.jobs DROP CONSTRAINT jobs_state_check;
ALTER TABLE ai.jobs ADD CONSTRAINT jobs_state_check CHECK (state IN ('QUEUED','RUNNING','SUCCEEDED','FAILED','CANCELLED'));
ALTER TABLE ai.jobs ADD COLUMN style text, ADD COLUMN context jsonb, ADD COLUMN stage text;
CREATE INDEX generation_ready ON ai.jobs(created_at) WHERE stage='READY' AND state='RUNNING';
ALTER TABLE ai.job_progress DROP CONSTRAINT job_progress_job_id_state_key;
ALTER TABLE ai.job_progress ADD COLUMN stage text;

DROP TRIGGER job_changes ON ai.jobs;
CREATE OR REPLACE FUNCTION ai.record_progress() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP='INSERT' OR OLD.state IS DISTINCT FROM NEW.state OR OLD.stage IS DISTINCT FROM NEW.stage THEN
        INSERT INTO ai.job_progress(job_id,state,stage) VALUES (NEW.id,NEW.state,NEW.stage);
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER job_changes AFTER INSERT OR UPDATE OF state,stage ON ai.jobs
FOR EACH ROW EXECUTE FUNCTION ai.record_progress();
