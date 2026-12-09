-- 1) Overall throughput: successful executions divided by the whole time span.
SELECT count(*) AS jobs,
       round(extract(epoch FROM (max(e.finished_at) - min(j.created_at)))::numeric, 1) AS total_seconds,
       round((count(*) / extract(epoch FROM (max(e.finished_at) - min(j.created_at))))::numeric, 1) AS jobs_per_second
FROM job_executions e
JOIN jobs j ON j.id = e.job_id
WHERE e.outcome = 'SUCCESS';

-- 2) Latency percentiles (seconds).
WITH t AS (
    SELECT extract(epoch FROM (e.started_at  - j.scheduled_at)) AS wait_s,
           extract(epoch FROM (e.finished_at - e.started_at))   AS exec_s,
           extract(epoch FROM (e.finished_at - j.created_at))   AS total_s
    FROM job_executions e
    JOIN jobs j ON j.id = e.job_id
    WHERE e.outcome = 'SUCCESS'
)
SELECT 'queue wait (scheduled to started)' AS metric,
       round((percentile_cont(0.50) WITHIN GROUP (ORDER BY wait_s))::numeric, 3) AS p50,
       round((percentile_cont(0.95) WITHIN GROUP (ORDER BY wait_s))::numeric, 3) AS p95,
       round((percentile_cont(0.99) WITHIN GROUP (ORDER BY wait_s))::numeric, 3) AS p99,
       round(max(wait_s)::numeric, 3) AS max
FROM t
UNION ALL
SELECT 'execution (started to finished)',
       round((percentile_cont(0.50) WITHIN GROUP (ORDER BY exec_s))::numeric, 3),
       round((percentile_cont(0.95) WITHIN GROUP (ORDER BY exec_s))::numeric, 3),
       round((percentile_cont(0.99) WITHIN GROUP (ORDER BY exec_s))::numeric, 3),
       round(max(exec_s)::numeric, 3)
FROM t
UNION ALL
SELECT 'end to end (created to finished)',
       round((percentile_cont(0.50) WITHIN GROUP (ORDER BY total_s))::numeric, 3),
       round((percentile_cont(0.95) WITHIN GROUP (ORDER BY total_s))::numeric, 3),
       round((percentile_cont(0.99) WITHIN GROUP (ORDER BY total_s))::numeric, 3),
       round(max(total_s)::numeric, 3)
FROM t;