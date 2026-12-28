"""Storyboards of the exam mode trailers: the student cut and the instructor cut.

Both cuts use only screenshots of the documentation. Every shot is 4.7 s long, so that the intro (4 s), eleven
shots and the outro add up to 60 s with the 0.6 s transition overlap.
"""

from pathlib import Path

from render_trailer import ACCENT, DOCS, WHITE, ease_io5

SS = DOCS + "/student/assets/exams/"
IS = DOCS + "/instructor/exams/assets/"

SHOT = 4.7
FIRST_END = 4.0
TRANSITIONS = ["zoom", "slide", "wipe", "up"]


def sequence(first, shots, last):
    """Place the intro, the shots and the outro one after another and number the shots."""
    n = len(shots)
    scenes = [dict(first, start=0, end=FIRST_END)]
    for i, shot in enumerate(shots):
        start = FIRST_END + i * SHOT
        base = {"kind": "shot", "tin": TRANSITIONS[i % len(TRANSITIONS)], "tick": (i, n)}
        scenes.append({**base, **shot, "start": round(start, 2), "end": round(start + SHOT, 2)})
    end = scenes[-1]["end"]
    scenes.append(dict(last, kind="outro", start=end, end=60, tin="up"))
    return scenes


def student():
    return sequence(
        dict(
            kind="kinetic",
            words=[("Read.", WHITE), ("Write.", WHITE), ("Submit.", ACCENT)],
            step=0.6,
            title="Exams in Artemis",
            title_t=2.2,
            sub="Take your exam in the browser.",
            dim=False,
        ),
        [
            dict(
                card=(1560, 673),
                img=SS + "access_exam.png",
                kicker="FIND YOUR EXAM",
                title="Your exam waits in the course.",
                sub="The course overview lists the current exam with its start and its points.",
                cam=[(0, 0.5, 0.5, 1.0)],
                spots=[
                    (0.9, 4.2, (0.02, 0.115, 0.98, 0.285)),
                ],
            ),
            dict(
                card=(1345, 770),
                img=SS + "welcome_page.png",
                kicker="BEFORE YOU START",
                title="Read the rules, sign, start.",
                sub="Confirm the conditions and enter your full name to begin.",
                cam=[(0, 0.5, 0.6125, 1)],
                spots=[
                    (0.8, 2.0, (0.015, 0.565, 0.985, 0.695)),
                    (2.2, 3.2, (0.015, 0.735, 0.43, 0.825)),
                    (3.4, 4.5, (0.015, 0.87, 0.135, 0.915)),
                ],
            ),
            dict(
                card=(1560, 562),
                img=SS + "exam_overview.png",
                kicker="STAY ON TRACK",
                title="Every exercise at a glance.",
                sub="The overview shows the status and the points of each one, next to the time left.",
                cam=[(0, 0.5, 0.5, 1)],
                spots=[
                    (0.8, 2.5, (0.215, 0.255, 0.985, 0.985)),
                    (2.7, 4.4, (0.67, 0.02, 0.803, 0.09)),
                ],
            ),
            dict(
                card=(1560, 743),
                img=SS + "exam_programming_exercises.png",
                kicker="PROGRAMMING",
                title="Code in the online editor.",
                sub="Edit files, follow the tasks and submit your solution.",
                cam=[(0, 0.585, 0.406, 0.83)],
                spots=[
                    (0.7, 1.8, (0.18, 0.145, 0.645, 0.745)),
                    (2.0, 3.1, (0.65, 0.145, 0.985, 0.735)),
                    (3.3, 4.5, (0.927, 0.083, 0.987, 0.12)),
                ],
            ),
            dict(
                card=(1560, 704),
                img=SS + "exam_quiz_exercises.png",
                kicker="QUIZ",
                title="Tick the right answers.",
                sub="Answers are saved automatically every 30 seconds.",
                cam=[(0, 0.6025, 0.3625, 0.795)],
                spots=[
                    (0.8, 4.2, (0.272, 0.305, 0.968, 0.605)),
                ],
            ),
            dict(
                card=(1295, 770),
                img=SS + "exam_text_exercises.png",
                kicker="TEXT",
                title="Write your answer.",
                sub="Type in the editor with the problem statement beside it.",
                cam=[(0, 0.6049, 0.45, 0.7903)],
                spots=[
                    (0.8, 2.4, (0.692, 0.16, 0.985, 0.6)),
                    (2.6, 4.4, (0.237, 0.285, 0.67, 0.805)),
                ],
            ),
            dict(
                card=(1348, 770),
                img=SS + "exam_modeling_exercises.png",
                kicker="MODELING",
                title="Draw your model.",
                sub="Build UML diagrams in the built-in editor.",
                cam=[(0, 0.5, 0.5, 1)],
                spots=[
                    (0.8, 2.6, (0.182, 0.145, 0.686, 0.93)),
                    (2.8, 4.4, (0.693, 0.145, 0.985, 0.72)),
                ],
            ),
            dict(
                layout="side",
                card=(1008, 840),
                card_in="right",
                img=SS + "exam_end_screen.png",
                kicker="HAND IN",
                title="Finish with confidence.",
                sub="Confirm, sign with your full name and finish, or go back to keep working.",
                cam=[(0, 0.5, 0.5, 1)],
                spots=[
                    (0.8, 2.1, (0.01, 0.595, 0.92, 0.7)),
                    (2.3, 3.3, (0.01, 0.742, 0.365, 0.81)),
                    (3.5, 4.5, (0.875, 0.905, 0.968, 0.94)),
                ],
            ),
            dict(
                card=(1156, 770),
                img=SS + "exam_summary.png",
                kicker="YOUR SUMMARY",
                title="Review what you submitted.",
                sub="Your points per exercise and your grade appear here once the results are published.",
                cam=[(0, 0.5, 0.6475, 1.0)],
                spots=[
                    (0.8, 2.5, (0.04, 0.525, 0.545, 0.86)),
                    (2.7, 4.4, (0.02, 0.348, 0.975, 0.392)),
                ],
            ),
            dict(
                layout="side",
                card=(953, 840),
                card_in="right",
                img=SS + "complaint.png",
                kicker="COMPLAINTS",
                title="Disagree? File a complaint.",
                sub="Explain your concern within the review period and read the response.",
                cam=[(0, 0.265, 0.845, 0.5101)],
                spots=[
                    (0.8, 2.6, (0.05, 0.845, 0.48, 0.925)),
                    (2.8, 4.4, (0.058, 0.96, 0.24, 0.982)),
                ],
            ),
            dict(
                card=(1389, 770),
                img=SS + "exam_example_solutions.png",
                kicker="EXAMPLE SOLUTIONS",
                title="Learn from the solutions.",
                sub="Compare your answers with an example solution once it is available.",
                cam=[(0, 0.5, 0.49, 1.0)],
                spots=[
                    (0.8, 2.2, (0.72, 0.115, 0.96, 0.175)),
                    (2.4, 4.4, (0.025, 0.7, 0.975, 0.91)),
                ],
            ),
        ],
        dict(title="Artemis Exams", sub="Work in the browser and come back for your results."),
    )


def instructor():
    return sequence(
        dict(
            kind="intro",
            kicker="ARTEMIS FOR INSTRUCTORS",
            title="Online Exams",
            sub="From the first draft to the published grades.",
        ),
        [
            dict(
                card=(1560, 348),
                img=IS + "exam_checklist_overview.png",
                kicker="01 · PLAN",
                title="Follow the exam checklist.",
                sub="Every stage shows what is done and what is still open.",
                cam=[(0, 0.6125, 0.3775, 0.775)],
                spots=[
                    (0.8, 2.5, (0.455, 0.27, 0.62, 0.475)),
                    (2.7, 4.4, (0.8, 0.27, 0.962, 0.615)),
                ],
            ),
            dict(
                kind="collage",
                kicker="02 · SCHEDULE",
                title="Set every date in one form.",
                sub="Working time, grace period, correction rounds and the review window.",
                items=[
                    dict(
                        img=IS + "exam_conduction.png",
                        scale=1.08,
                        x=393,
                        y=262,
                        t=0.3,
                        spots=[(1.3, 2.4, (0.015, 0.7, 0.985, 0.94))],
                    ),
                    dict(
                        img=IS + "exam_assessment.png",
                        scale=1.08,
                        x=393,
                        y=592,
                        t=0.8,
                        spots=[(2.5, 3.4, (0.015, 0.18, 0.495, 0.34)), (3.5, 4.5, (0.015, 0.78, 0.985, 0.94))],
                    ),
                ],
            ),
            dict(
                card=(1560, 726),
                img=IS + "exercise_variants.png",
                kicker="03 · COMPOSE",
                title="Build the exam from exercise groups.",
                sub="Mix exercise types, mark groups optional and add variants.",
                cam=[
                    (0, 0.6523, 0.1985, 0.6954),
                    (0.45, 0.6523, 0.1985, 0.6954),
                    (0.6, 0.6523, 0.7085, 0.6954, ease_io5),
                    (1, 0.6523, 0.7085, 0.6954),
                ],
                spots=[
                    (0.8, 2.0, (0.325, 0.1, 0.98, 0.163)),
                    (3.0, 4.5, (0.325, 0.73, 0.505, 0.755)),
                ],
            ),
            dict(
                card=(1560, 643),
                img=IS + "add_students.png",
                kicker="04 · REGISTER",
                title="Register your students.",
                sub="Add them one by one, or import a list, and follow the progress of each one.",
                cam=[(0, 0.5797, 0.48, 0.8406)],
                spots=[
                    (0.8, 2.4, (0.672, 0.01, 0.745, 0.06)),
                    (2.6, 4.4, (0.705, 0.2, 0.79, 0.94)),
                ],
            ),
            dict(
                card=(1560, 464),
                img=IS + "test_run_management.png",
                kicker="05 · REHEARSE",
                title="Rehearse with a test run.",
                sub="Try the exam as a student, then delete the test runs before it starts.",
                cam=[(0, 0.6425, 0.2075, 0.715)],
                spots=[
                    (0.8, 2.6, (0.792, 0.325, 0.949, 0.362)),
                    (2.8, 4.4, (0.3, 0.192, 0.98, 0.243)),
                ],
            ),
            dict(
                layout="side",
                card=(971, 840),
                card_in="right",
                img=IS + "individual_working_time.png",
                kicker="06 · CONDUCT",
                title="Adjust the working time per student.",
                sub="Check the participation status of every single student exam.",
                cam=[(0, 0.4025, 0.525, 0.495)],
                spots=[
                    (0.8, 2.4, (0.168, 0.3, 0.44, 0.575)),
                    (2.6, 4.4, (0.168, 0.61, 0.44, 0.84)),
                ],
            ),
            dict(
                card=(1444, 770),
                img=IS + "suspicious_behavior_analysis_results.png",
                kicker="07 · MONITOR",
                title="Spot suspicious sessions.",
                sub="Different browser fingerprints and shared IP addresses are flagged.",
                cam=[(0, 0.5924, 0.545, 0.8152)],
                spots=[
                    (0.8, 2.5, (0.197, 0.11, 0.99, 0.6)),
                    (2.7, 4.4, (0.197, 0.66, 0.99, 0.99)),
                ],
            ),
            dict(
                card=(1560, 329),
                img=IS + "exam_assessment_dashboard_second_correction.png",
                kicker="08 · ASSESS",
                title="Correct in several rounds.",
                sub="Follow the assessors in each round and enable a second correction.",
                cam=[(0, 0.5, 0.5, 1)],
                spots=[
                    (0.8, 2.4, (0.815, 0.06, 0.995, 0.15)),
                    (2.6, 4.4, (0.005, 0.21, 0.995, 0.98)),
                ],
            ),
            dict(
                card=(1560, 483),
                img=IS + "complaint_response.png",
                kicker="09 · REVIEW",
                title="Answer every complaint.",
                sub="Accept or reject the complaint and explain your decision.",
                cam=[(0, 0.5, 0.5, 1)],
                spots=[
                    (0.8, 2.4, (0.005, 0.4, 0.494, 0.69)),
                    (2.6, 4.4, (0.498, 0.4, 0.996, 0.965)),
                ],
            ),
            dict(
                layout="side",
                card=(1060, 540),
                card_in="right",
                img=IS + "grade_key_editor.png",
                kicker="10 · GRADE",
                title="Turn points into grades.",
                sub="Define the grading key as intervals, including the plagiarism and no-participation grades.",
                cam=[(0, 0.6425, 0.5975, 0.715)],
                spots=[
                    (0.8, 2.4, (0.302, 0.58, 0.98, 0.86)),
                    (2.6, 4.4, (0.302, 0.465, 0.98, 0.57)),
                ],
            ),
            dict(
                card=(1560, 724),
                img=IS + "exam_statistics.png",
                kicker="11 · ANALYSE",
                title="Learn from the results.",
                sub="Averages, medians and score distributions of the exam and its exercise groups.",
                cam=[(0, 0.595, 0.237, 0.81), (0.45, 0.595, 0.237, 0.81), (0.6, 0.595, 0.608, 0.81, ease_io5), (1, 0.595, 0.608, 0.81)],
                spots=[
                    (0.8, 2.0, (0.2, 0.155, 0.62, 0.392)),
                    (3.0, 4.5, (0.205, 0.45, 0.985, 0.765)),
                ],
            ),
        ],
        dict(title="Artemis Exams", sub="Create, run and grade exams, end to end."),
    )


CUTS = {
    "student": (student, Path(DOCS) / "student" / "assets" / "exams" / "trailer-student.mp4"),
    "instructor": (instructor, Path(DOCS) / "instructor" / "exams" / "assets" / "trailer-instructor.mp4"),
}
