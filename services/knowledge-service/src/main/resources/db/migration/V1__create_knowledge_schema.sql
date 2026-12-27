CREATE SCHEMA knowledge AUTHORIZATION CURRENT_USER;

-- Only the database bootstrap role can install pgvector. Fail early if it is missing.
SELECT NULL::public.vector(384);
