CREATE TABLE architecture.documentation_exports (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    architecture_id uuid NOT NULL,
    version_id uuid NOT NULL,
    format varchar(12) NOT NULL CHECK (format IN ('JSON','MERMAID','PLANTUML','SVG','PNG','MARKDOWN','HTML','PDF')),
    action varchar(10) NOT NULL CHECK (action IN ('DOWNLOAD','COPY','PRINT')),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    FOREIGN KEY (architecture_id,version_id) REFERENCES architecture.versions(architecture_id,id)
);
CREATE INDEX documentation_exports_architecture
    ON architecture.documentation_exports(architecture_id,created_at DESC,id);
