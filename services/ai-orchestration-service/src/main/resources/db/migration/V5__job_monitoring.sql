CREATE INDEX jobs_recent_failures ON ai.jobs(updated_at) WHERE state='FAILED';
CREATE INDEX progress_cursor ON ai.job_progress(job_id,seq);
