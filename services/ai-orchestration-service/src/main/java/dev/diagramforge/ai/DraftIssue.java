package dev.diagramforge.ai;

/** Only server-owned text and schema paths may leave the validator. */
record DraftIssue(String stage, int attempt, Code code, String path, String message) {
    enum Code {
        EMPTY_RESPONSE,
        OUTPUT_LIMIT,
        MALFORMED_JSON,
        SCHEMA_MISMATCH,
        UNSAFE_TEXT,
        LABEL_COUNT,
        STYLE_MISMATCH,
        DUPLICATE_NAME,
        INVALID_KEY,
        DUPLICATE_KEY,
        MISSING_ENDPOINT,
        SELF_LINK,
        DUPLICATE_LINK,
        UNKNOWN_CITATION,
        MISSING_ASYNC_LINK,
        GRAPH_SIZE,
        POLICY
    }
}
