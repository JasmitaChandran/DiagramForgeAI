CREATE TABLE architecture.users (
    id uuid PRIMARY KEY,
    email varchar(254) NOT NULL UNIQUE,
    password_hash text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE architecture.projects (
    id uuid PRIMARY KEY,
    owner_id uuid NOT NULL REFERENCES architecture.users(id),
    name varchar(120) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX projects_owner ON architecture.projects (owner_id, created_at DESC);
