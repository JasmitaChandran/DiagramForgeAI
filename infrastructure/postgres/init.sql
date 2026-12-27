\set ON_ERROR_STOP on
\getenv arch ARCHITECTURE_DB_PASSWORD
\getenv ai AI_DB_PASSWORD
\getenv knowledge KNOWLEDGE_DB_PASSWORD

-- Run from the one-shot bootstrap container on fresh and existing clusters.
SELECT pg_advisory_lock(187442);
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', name, pass)
FROM (VALUES ('architecture_app', :'arch'), ('ai_app', :'ai'), ('knowledge_app', :'knowledge')) r(name, pass)
WHERE NOT EXISTS (SELECT FROM pg_roles WHERE rolname = name)
\gexec

-- Preserve both original databases and their Flyway histories across the upgrade.
SELECT format('ALTER DATABASE %I RENAME TO %I', name, name || '_db')
FROM (VALUES ('architecture'), ('knowledge')) d(name)
WHERE EXISTS (SELECT FROM pg_database WHERE datname = name)
\gexec

SELECT format('CREATE DATABASE %I OWNER %I', name || '_db', name || '_app')
FROM (VALUES ('architecture'), ('ai'), ('knowledge')) d(name)
WHERE NOT EXISTS (SELECT FROM pg_database WHERE datname = name || '_db')
\gexec

ALTER DATABASE architecture_db OWNER TO architecture_app;
ALTER DATABASE ai_db OWNER TO ai_app;
ALTER DATABASE knowledge_db OWNER TO knowledge_app;
REVOKE ALL ON DATABASE postgres, template1, architecture_db, ai_db, knowledge_db FROM PUBLIC;
REVOKE ALL ON DATABASE architecture_db FROM ai_app, knowledge_app;
REVOKE ALL ON DATABASE knowledge_db FROM ai_app, architecture_app;
REVOKE ALL ON DATABASE ai_db FROM architecture_app, knowledge_app;
\connect knowledge_db
CREATE EXTENSION IF NOT EXISTS vector;
