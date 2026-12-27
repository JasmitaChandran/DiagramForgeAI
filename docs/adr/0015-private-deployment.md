# ADR 0015 · Private application and independent public portfolio

Accepted on 2026-12-19. Extends [ADR 0014](0014-quality-controls.md).

Free A1 capacity is regional and reclaimable. Registration and internal
messaging trust a private host. Keep the full application behind loopback
Nginx and a restricted SSH tunnel by default. An optional hostname and
free certificate can provide a source-restricted TLS listener. No browser
backend is required for the separate public portfolio. Ship only reviewed
examples to GitHub Pages. Recorded answers and scenarios must remain
visibly distinct from live execution.

Tune the existing Compose deployment for two shared CPUs. Keep the
telemetry and inference profiles optional. Pass a thread budget explicitly
in each Spring AI model request because container CPU affinity alone did
not limit the runner's thread discovery. Allow one loaded model at a time.
Use a smaller verified local model by operator selection.

Package a native archive per architecture and leave PostgreSQL and other
infrastructure images pinned in the matching source. Avoid running every
build on the small VM. A consistent cold snapshot of the three durable
volumes costs downtime but preserves pending events, acknowledgements and
the local databases together. Restore into separate volumes. Never erase
post-snapshot data automatically. A rollback reverts the application image
set and data snapshot. Retaining old volumes, keys, configuration, backup
copies and sufficient disk headroom is an operator responsibility.
