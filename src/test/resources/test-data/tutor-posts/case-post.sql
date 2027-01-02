INSERT INTO exercise (id, course_id, title, discriminator, max_points, bonus_points, allow_complaints_for_automatic_assessments) VALUES (-801, -801, 'Sort', 'T', 10, 0, false);
INSERT INTO plagiarism_case (id, exercise_id, student_id, created_by, verdict_point_deduction, created_by_continuous_plagiarism_control) VALUES (-801, -801, -801, 'instructor', 0, false);
UPDATE post SET conversation_id = NULL, plagiarism_case_id = -801 WHERE id = -801;
