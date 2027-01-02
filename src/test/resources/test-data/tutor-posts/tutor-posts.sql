-- Negative IDs keep this fixture separate from generated IDs, including on MySQL.
INSERT INTO jhi_user (id, login, activated, created_by) VALUES (-801, 'irispostauthor', true, 'system'), (-802, 'irisposttutor', true, 'system');
INSERT INTO course (id, title, short_name, start_date, end_date, semester, max_complaints, accuracy_of_scores) VALUES
    (-801, 'Algorithms', 'irispst', '2026-01-01', '2026-12-01', 'SS26', 2, 1),
    (-802, 'Networks', 'irisnet', '2026-01-01', '2026-12-01', 'SS26', 2, 1);
INSERT INTO conversation (id, course_id, creation_date, discriminator, name) VALUES
    (-801, -801, CURRENT_TIMESTAMP, 'C', 'sorting'), (-802, -802, CURRENT_TIMESTAMP, 'C', 'routing');
INSERT INTO post (id, author_id, conversation_id) VALUES (-801, -801, -801), (-802, -802, -802);

-- One tutor worked on both posts. Only the first thread should be removed.
INSERT INTO iris_session (id, user_id, discriminator, creation_date, post_id) VALUES
    (-801, -802, 'TUTOR_SUGGESTION', CURRENT_TIMESTAMP, -801), (-802, -802, 'TUTOR_SUGGESTION', CURRENT_TIMESTAMP, -802);
INSERT INTO iris_message (id, session_id) VALUES (-801, -801), (-802, -802), (-803, -801);
INSERT INTO iris_message_content (id, message_id, discriminator, iris_message_content_order) VALUES
    (-801, -801, 'TEXT', 0), (-802, -802, 'TEXT', 0), (-803, -803, 'TEXT', 0),
    (-804, -801, 'JSON', 1), (-805, -802, 'JSON', 1), (-806, -803, 'JSON', 1);
INSERT INTO iris_text_message_content (id, text_content) VALUES (-801, 'Sort'), (-802, 'Route'), (-803, 'Merge');
INSERT INTO iris_json_message_content (id, json_content) VALUES (-804, '{}'), (-805, '{}'), (-806, '{}');
INSERT INTO llm_token_usage_trace (id, iris_message_id) VALUES (-801, -801), (-802, -802), (-803, -803);
