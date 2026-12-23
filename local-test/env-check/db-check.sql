-- Run by db-check.sh: psql -v gbif_user=<username> -f db-check.sql

-- Your validations, as the list endpoint sees them (it filters deleted IS NULL AND username = ...)
SELECT key, status, file_format, file, created, modified, deleted
FROM orchestrator.validation
WHERE username = :'gbif_user'
ORDER BY created DESC
LIMIT 50;

-- Anything recent, any user (catches a username mismatch, e.g. case or email vs login)
SELECT username, count(*), max(created)
FROM orchestrator.validation
WHERE created > now() - interval '7 days'
GROUP BY username
ORDER BY max(created) DESC;
