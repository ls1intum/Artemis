/**
 * Generate PostgreSQL or MySQL SQL for an upgrade halted by duplicate real student exams.
 * Duplicates should be rare. Most installations should have none. A read-only check on 2026-12-21
 * found none on TUM's Artemis instance, likely the largest deployment. Check your own database.
 *
 * Without arguments the query is read-only. Only use --apply --keep ID --remove ID after stopping
 * all writers, taking a backup and confirming the correct attempt with the instructor. See the
 * upgrade guide for how to run the SQL in a fresh client session that stops on the first error.
 */
import { parseArgs } from 'node:util';

const { values } = parseArgs({
    options: {
        apply: { type: 'boolean' },
        keep: { type: 'string', multiple: true },
        remove: { type: 'string', multiple: true },
    },
});

// Keep IDs as strings. Converting a BIGINT to a JavaScript number can select the wrong row.
function singleId(ids) {
    return ids?.length === 1 && /^[1-9][0-9]{0,18}$/.test(ids[0]) && BigInt(ids[0]) <= 9223372036854775807n;
}

const review = `WITH duplicates AS (
    SELECT se.exam_id, se.user_id, COUNT(*) AS attempts, MIN(se.id) AS first_id, MAX(se.id) AS last_id
    FROM student_exam se JOIN exam e ON e.id = se.exam_id
    WHERE e.exam_mode = 'REAL' AND se.test_run IS NOT TRUE AND se.user_id IS NOT NULL
    GROUP BY se.exam_id, se.user_id HAVING COUNT(*) > 1
)
SELECT se.exam_id, se.user_id, d.attempts, se.id AS remove_id, retained.id AS keep_id,
       se.created_date, se.started, se.started_date, se.submitted, se.submission_date, se.working_time,
       CASE
           WHEN d.attempts <> 2 OR retained.id IS NULL THEN 'Review all attempts'
           WHEN se.started IS TRUE OR se.started_date IS NOT NULL OR se.submitted IS TRUE
                OR se.submission_date IS NOT NULL OR se.athena_feedback_requested_date IS NOT NULL THEN 'Attempt has activity'
           WHEN EXISTS (SELECT 1 FROM exam_session WHERE student_exam_id = se.id) THEN 'Exam session'
           WHEN EXISTS (SELECT 1 FROM exam_live_event WHERE student_exam_id = se.id) THEN 'Live event'
           WHEN EXISTS (SELECT 1 FROM student_exam_participation WHERE student_exam_id = se.id) THEN 'Linked participation'
           WHEN EXISTS (
               SELECT 1 FROM student_exam_exercise x JOIN participation p ON p.exercise_id = x.exercise_id
               WHERE x.student_exam_id = se.id AND p.student_id = se.user_id
           ) THEN 'Possible unlinked work'
           WHEN se.working_time <> retained.working_time
                OR (se.working_time IS NULL) <> (retained.working_time IS NULL) THEN 'Different working time'
           WHEN (SELECT COUNT(*) FROM student_exam_exercise WHERE student_exam_id = se.id)
                <> (SELECT COUNT(*) FROM student_exam_exercise WHERE student_exam_id = retained.id)
                OR EXISTS (
                    SELECT 1 FROM student_exam_exercise x
                    WHERE x.student_exam_id = se.id AND NOT EXISTS (
                        SELECT 1 FROM student_exam_exercise y WHERE y.student_exam_id = retained.id
                        AND y.exercise_order = x.exercise_order AND y.exercise_id = x.exercise_id
                    )
                ) THEN 'Different exercises or order'
           ELSE 'Eligible'
       END AS decision
FROM duplicates d
JOIN student_exam se ON se.exam_id = d.exam_id AND se.user_id = d.user_id AND se.test_run IS NOT TRUE
LEFT JOIN student_exam retained ON d.attempts = 2 AND retained.id = CASE WHEN se.id = d.first_id THEN d.last_id ELSE d.first_id END`;

if (!values.apply && !values.keep && !values.remove) {
    console.log(`${review}
ORDER BY se.exam_id, se.user_id, se.id;`);
} else if (!values.apply || !singleId(values.keep) || !singleId(values.remove) || values.keep[0] === values.remove[0]) {
    console.error('Run without arguments for a read-only report, or specify --apply --keep ID --remove ID with two distinct positive BIGINTs.');
    process.exitCode = 1;
} else {
    const [keep] = values.keep;
    const [remove] = values.remove;
    // CREATE TEMPORARY TABLE avoids an implicit commit on MySQL. The table disappears on disconnect.
    console.log(`START TRANSACTION;
SELECT id FROM student_exam WHERE id IN (${keep}, ${remove}) ORDER BY id FOR UPDATE;
CREATE TEMPORARY TABLE approved_student_exam AS
SELECT remove_id FROM (
${review}
) reviewed
WHERE keep_id = ${keep} AND remove_id = ${remove} AND decision = 'Eligible';
DELETE FROM student_exam_exercise WHERE student_exam_id IN (SELECT remove_id FROM approved_student_exam);
DELETE FROM student_exam WHERE id IN (SELECT remove_id FROM approved_student_exam);
COMMIT;
SELECT COUNT(*) AS removed_attempts FROM approved_student_exam;`);
}
