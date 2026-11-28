# Performance results

What each PR of the [performance design](../.docs/designs/2026-11-28-performance-tasks-design.md) measured or changed, for the mentor to read in order.

## Actuator (#135)

`/actuator/health` is public on every profile. It answers with the overall status only, and that status includes the database check. On the local, dev and docker profiles Actuator also exposes `metrics`, `loggers` and `httpexchanges`. They need a valid token but no permission, since they exist only on local runs. `httpexchanges` keeps the last 100 requests in memory. `env`, `heapdump` and `configprops` are never exposed: they answer 404 even to a logged-in caller.
