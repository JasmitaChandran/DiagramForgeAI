CREATE INDEX documents_ready ON knowledge.documents(submitted_at)
    WHERE state='QUEUED' AND stage='READY';
CREATE INDEX documents_page ON knowledge.documents(project_id,owner_id,created_at DESC,id);
