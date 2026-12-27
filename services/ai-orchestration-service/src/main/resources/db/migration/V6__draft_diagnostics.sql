ALTER TABLE ai.jobs ADD COLUMN diagnostics jsonb,
    ADD CONSTRAINT failed_draft_diagnostics CHECK (
        diagnostics IS NULL OR (
            state = 'FAILED' AND failure IS NOT DISTINCT FROM 'INVALID_DRAFT'
            AND result IS NULL AND jsonb_typeof(diagnostics) = 'array'
            AND jsonb_array_length(diagnostics) BETWEEN 1 AND 2
        )
    );
