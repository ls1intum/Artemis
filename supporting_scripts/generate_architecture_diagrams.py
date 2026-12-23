#!/usr/bin/env python3
"""Generates the architecture diagrams of the system design page as UML 2 SVG files.

The diagrams are drawn from this file and not by hand, so that a change to the architecture is a change to the
text of a diagram and shows up in the review. The SVG files are committed, because the documentation site
includes them, and `--check` fails when a committed file differs from what this file generates, which
catches a diagram that was edited by hand or a generator that was changed without regenerating.

Layout rules, so that the diagrams stay readable when somebody changes them:
  * Boxes are as small as their text. A helper measures the text, and positions are derived from the sizes.
  * Connectors are straight where the layout allows it: connected boxes are aligned, so that a connector is a
    horizontal or a vertical line. A bend is the exception.
  * Text never sits on a filled background. A label is placed beside its connector, clear of every box.

Usage:
    python3 supporting_scripts/generate_architecture_diagrams.py            # write the SVG files
    python3 supporting_scripts/generate_architecture_diagrams.py --check    # fail when they are out of date
"""
import argparse
import math
import sys
from pathlib import Path
from typing import NamedTuple
from xml.sax.saxutils import escape

OUT = Path(__file__).resolve().parent.parent / "documentation" / "docs" / "developer" / "assets" / "system-design"
INK = "#000000"
FONT = "Helvetica, Arial, sans-serif"
TOP_FACE = "#f4f4f4"
SIDE_FACE = "#dedede"
PROVIDER = "Distributed\nData Provider"


def tw(text, size=12, bold=False):
    """The approximate width of a text in pixels."""
    return len(text) * size * (0.62 if bold else 0.55)


class Svg:
    def __init__(self, w, h, title, desc):
        self.w, self.h, self.title, self.desc = w, h, title, desc
        self.p = []
        self.has_arrows = False

    # -- primitives
    def rect(self, x, y, w, h, fill="#ffffff", sw=1.4):
        self.p.append(f'<rect x="{x}" y="{y}" width="{w}" height="{h}" fill="{fill}" stroke="{INK}" stroke-width="{sw}"/>')

    def text(self, x, y, s, size=12, weight="400", anchor="middle"):
        self.p.append(f'<text x="{x}" y="{y}" font-size="{size}" font-weight="{weight}" text-anchor="{anchor}" fill="{INK}">{escape(s)}</text>')

    def line(self, pts, dashed=False, arrow=None, sw=1.4):
        d = ' stroke-dasharray="7 4"' if dashed else ""
        if arrow:
            self.has_arrows = True
        m = f' marker-end="url(#{arrow})"' if arrow else ""
        pl = " ".join(f"{x},{y}" for x, y in pts)
        self.p.append(f'<polyline points="{pl}" fill="none" stroke="{INK}" stroke-width="{sw}"{d}{m}/>')

    # -- UML elements
    def frame(self, name, w, h):
        """The diagram frame. Called last, when the size is known, and drawn first."""
        self.w, self.h = round(w), round(h)
        tab = tw(name, 13, True) + 34
        drawn = self.p
        self.p = []
        self.rect(10, 10, self.w - 20, self.h - 20, sw=1.6)
        self.p.append(f'<polygon points="10,10 {10 + tab},10 {10 + tab},24 {10 + tab - 12},38 10,38" fill="#ffffff" stroke="{INK}" stroke-width="1.6"/>')
        self.text(22, 29, name, 13, "700", "start")
        self.p += drawn

    def icon(self, x, y, w):
        """The component icon in the top right corner of a box: a body with two tabs on its left edge."""
        ix, iy = x + w - 32, y + 9
        self.p.append(f'<rect x="{ix}" y="{iy}" width="22" height="14" fill="#ffffff" stroke="{INK}" stroke-width="1.2"/>')
        for offset in (2.5, 8.5):
            self.p.append(f'<rect x="{ix - 6}" y="{iy + offset}" width="12" height="3" fill="#ffffff" stroke="{INK}" stroke-width="1.2"/>')

    @staticmethod
    def size_comp(name, sub=None):
        """The size of a component. A name may span lines, separated by a newline."""
        names = name.split("\n")
        lines = [sub] if isinstance(sub, str) else (sub or [])
        w = max([tw(names[0], 13, True) + 12 + 44] + [tw(n, 13, True) + 24 for n in names[1:]] + [tw(line, 11) + 24 for line in lines])
        h = 46 + 16 * (len(names) - 1) + (6 + 14 * len(lines) if lines else 0)
        return round(w), h

    def comp(self, x, y, name, sub=None, w=None, h=None):
        """A component, as small as its text unless a size is given. Returns (x, y, w, h)."""
        sw_, sh_ = self.size_comp(name, sub)
        w, h = w or sw_, h or sh_
        names = name.split("\n")
        self.rect(x, y, w, h)
        self.icon(x, y, w)
        for i, n in enumerate(names):
            self.text(x + 12, y + 26 + 16 * i, n, 13, "700", "start")
        for i, line in enumerate([sub] if isinstance(sub, str) else (sub or [])):
            self.text(x + 12, y + 45 + 16 * (len(names) - 1) + i * 14, line, 11, anchor="start")
        return x, y, w, h

    def cont(self, x, y, w, h, name, sub=None):
        """A component that contains other components: the title sits at the top left."""
        self.rect(x, y, w, h)
        self.icon(x, y, w)
        self.text(x + 12, y + 26, name, 13, "700", "start")
        if sub:
            self.text(x + 12 + tw(name, 13, True) + 10, y + 26, sub, 11, anchor="start")

    def assembly(self, pts, name, label_at, stub=14, anchor="middle"):
        """Ball-and-socket assembly. pts[0] is the provider end on the edge of the providing box, pts[-1] the
        requirer end. The ball sits on the first segment, clear of the box by `stub`."""
        (x0, y0), (x1, y1) = pts[0], pts[1]
        length = math.hypot(x1 - x0, y1 - y0)
        ux, uy = (x1 - x0) / length, (y1 - y0) / length
        nx, ny = -uy, ux
        r, big = 6, 11
        cx, cy = x0 + ux * (stub + r), y0 + uy * (stub + r)
        self.p.append(f'<line x1="{x0}" y1="{y0}" x2="{cx - ux * r}" y2="{cy - uy * r}" stroke="{INK}" stroke-width="1.4"/>')
        self.p.append(f'<circle cx="{cx}" cy="{cy}" r="{r}" fill="#ffffff" stroke="{INK}" stroke-width="1.4"/>')
        sx, sy, ex, ey = cx + big * nx, cy + big * ny, cx - big * nx, cy - big * ny
        self.p.append(f'<path d="M {sx} {sy} A {big} {big} 0 0 0 {ex} {ey}" fill="none" stroke="{INK}" stroke-width="1.4"/>')
        self.line([(cx + ux * big, cy + uy * big)] + list(pts[1:]))
        self.text(label_at[0], label_at[1], name, 11, anchor=anchor)

    def dependency(self, pts):
        self.line(pts, dashed=True, arrow="open")

    def diamond(self, x, y, dx, dy):
        """Draw a composition at the parent, pointing along the association towards its part."""
        cx, cy = x + 9 * dx, y + 9 * dy
        points = f"{x},{y} {cx - 5 * dy},{cy + 5 * dx} {x + 18 * dx},{y + 18 * dy} {cx + 5 * dy},{cy - 5 * dx}"
        self.p.append(f'<polygon points="{points}" fill="{INK}"/>')

    def multiplicity(self, x, y, count, anchor="start"):
        if count == "*":
            # Align the raised asterisk with the middle of the numeric labels.
            self.text(x, y + 4, count, 16, "700", anchor)
        elif count != "1":
            self.text(x, y, count, anchor=anchor)

    # -- deployment diagram elements
    DEPTH = 12

    def node(self, x, y, w, h, name):
        """A node, drawn as a box with a lit top face and a shaded side face."""
        d = self.DEPTH
        self.p.append(f'<polygon points="{x},{y} {x + d},{y - d} {x + w + d},{y - d} {x + w},{y}" fill="{TOP_FACE}" stroke="{INK}" stroke-width="1.4" stroke-linejoin="round"/>')
        self.p.append(f'<polygon points="{x + w},{y} {x + w + d},{y - d} {x + w + d},{y + h - d} {x + w},{y + h}" fill="{SIDE_FACE}" stroke="{INK}" stroke-width="1.4" stroke-linejoin="round"/>')
        self.rect(x, y, w, h)
        self.text(x + 10, y + 20, name, 13, "700", "start")

    def nested(self, x, y, w, name):
        """Software that runs on a node."""
        self.rect(x, y, w, 34, sw=1.2)
        self.text(x + 10, y + 22, name, 12, "700", "start")

    def render(self):
        marker = ('<defs><marker id="open" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="9" markerHeight="9" orient="auto">'
                  f'<path d="M1 1 L9 5 L1 9" fill="none" stroke="{INK}" stroke-width="1.4"/></marker></defs>')
        head = (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {self.w} {self.h}" width="{self.w}" height="{self.h}" font-family="{FONT}" role="img" aria-labelledby="t d">'
                f'<title id="t">{escape(self.title)}</title><desc id="d">{escape(self.desc)}</desc>'
                f'{marker if self.has_arrows else ""}'
                f'<rect width="{self.w}" height="{self.h}" fill="#ffffff"/>')
        return head + "".join(self.p) + "</svg>\n"


def node_size(name, nested):
    """Size the node to its title and stack of software boxes."""
    count = len(nested)
    w = round(max(tw(name, 13, True) + 20, *(tw(n, 12, True) + 24 + 20 for n in nested)))
    return w, 32 + 34 * count + 8 * (count - 1) + 12


def node_with(s, x, y, name, nested, w=None):
    """A node and the boxes of software on it. Returns (x, y, w, h)."""
    nw, h = node_size(name, nested)
    w = w or nw
    s.node(x, y, w, h, name)
    for i, n in enumerate(nested):
        s.nested(x + 10, y + 32 + i * 42, w - 20, n)
    return x, y, w, h


# ====================================================================== component diagram: top-level
def top_level():
    s = Svg(0, 0, "Artemis top-level design (UML component diagram)",
            "The Artemis client and the Android and iOS apps use the REST and WebSocket interface of the core modules in the Artemis server. Git clients and build agents use the Git interface of LocalVC. "
            "Core accesses the database, private renderers and optional identity and AI services. Core, build agents and workers share state through the distributed data provider.")

    pad = 40  # between the inner components and the border of the server, clear of the interface balls
    core_w, core_h = s.size_comp("Core Modules", ["exercise, exam, assessment, ..."])
    vc_w, vc_h = s.size_comp("LocalVC", ["Git server"])
    ci_w, ci_h = s.size_comp("LocalCI", ["build queue"])
    inner_w = max(core_w, vc_w + 30 + ci_w)
    client_w, client_h = s.size_comp("Artemis Client", ["Angular single-page app"])
    mobile_w, mobile_h = s.size_comp("Mobile Apps", ["Android and iOS"])

    # the mobile apps sit above the server and use their own interface, so the container starts lower
    mobile_y = 48
    cont_y = mobile_y + mobile_h + 52
    core_y = cont_y + 52
    cont_x = 30 + client_w + 160
    cx = cont_x + pad
    row2_y = core_y + core_h + 38
    cont_h = row2_y + vc_h + 26 - cont_y
    cont_w = inner_w + 2 * pad
    s.cont(cont_x, cont_y, cont_w, cont_h, "Artemis Server", "Spring Boot")
    s.comp(cx, core_y, "Core Modules", ["exercise, exam, assessment, ..."], w=inner_w)
    s.comp(cx, row2_y, "LocalVC", ["Git server"], w=vc_w)
    ci_x = cx + inner_w - ci_w
    s.comp(ci_x, row2_y, "LocalCI", ["build queue"], w=ci_w)
    s.dependency([(cx + vc_w // 2, core_y + core_h), (cx + vc_w // 2, row2_y)])
    s.dependency([(ci_x + ci_w // 2, core_y + core_h), (ci_x + ci_w // 2, row2_y)])

    # the clients that use the REST and WebSocket interface; the client is at the height of the component that offers it
    core_mid, vc_mid = core_y + core_h // 2, row2_y + vc_h // 2
    client_y = core_mid - client_h // 2
    s.comp(30, client_y, "Artemis Client", ["Angular single-page app"])
    # the mobile apps require the interface through the top edge of the core modules, to the right of the title of the server
    mobile_x_line = cont_x + 272
    s.comp(mobile_x_line - mobile_w // 2, mobile_y, "Mobile Apps", ["Android and iOS"])
    s.assembly([(mobile_x_line, core_y), (mobile_x_line, mobile_y + mobile_h)], "REST + WebSocket", (mobile_x_line + 22, cont_y - 16),
               stub=core_y - cont_y + 14, anchor="start")
    s.assembly([(cx, core_mid), (30 + client_w, core_mid)], "REST + WebSocket", ((30 + client_w + cont_x) / 2, core_mid - 14), stub=pad + 10)
    gc_h = s.size_comp("Git Client", ["IDE or command line"])[1]
    s.comp(30, vc_mid - gc_h // 2, "Git Client", ["IDE or command line"], w=client_w)
    s.assembly([(cx, vc_mid), (30 + client_w, vc_mid)], "Git (HTTPS, SSH)", ((30 + client_w + cont_x) / 2, vc_mid - 14), stub=pad + 10)

    # what the server requires, one box per interface at the height of its connector
    right_x = cont_x + cont_w + 166
    right = [("PostgreSQL", ["relational database"], "Hibernate (JDBC)"),
             ("Identity Provider", ["SAML2, OIDC"], "Authentication"),
             ("Optional AI Services", ["Pyris, Athena, model APIs"], "Service APIs"),
             ("Rendering Services", ["Diagrams, formulas, exam PDFs"], "Rendering APIs")]
    right_w = max(s.size_comp(n, sub)[0] for n, sub, _ in right)
    for i, (name, sub, iface) in enumerate(right):
        y = cont_y + 24 + i * 71
        s.comp(right_x, y - 31, name, sub, w=right_w)
        s.assembly([(right_x, y), (cont_x + cont_w, y)], iface, ((right_x + cont_x + cont_w) / 2, y - 14))

    # build agent and distributed data provider below the server. The provider lies under LocalCI, the agent under LocalVC
    below_y = cont_y + cont_h + 72
    ba_w, ba_h = s.size_comp("Build Agent", ["runs build jobs in Docker"])
    dp_w, dp_h = s.size_comp(PROVIDER, ["Local, Redis or Valkey"])
    px = ci_x + ci_w // 2
    provider_x = px - 24
    agent_x = provider_x - 106 - ba_w
    s.comp(agent_x, below_y, "Build Agent", ["runs build jobs in Docker"])
    s.comp(provider_x, below_y, PROVIDER, ["Local, Redis or Valkey"])
    vx = cx + vc_w // 2 - 10
    s.assembly([(vx, cont_y + cont_h - 26), (vx, below_y)], "Git (HTTPS, SSH)", (vx + 22, below_y - 22), stub=40, anchor="start")
    s.assembly([(px, below_y), (px, cont_y + cont_h - 26)], "Distributed Data", (px + 22, below_y - 22), anchor="start")
    mid = below_y + ba_h // 2
    s.assembly([(provider_x, mid), (agent_x + ba_w, mid)], "Distributed Data", ((agent_x + ba_w + provider_x) / 2 - 10, mid - 14))
    s.comp(right_x, below_y, "Workers", "JPlag and AI workers", w=right_w)
    s.assembly([(provider_x + dp_w, mid), (right_x, mid)], "Distributed Data", ((provider_x + dp_w + right_x) / 2 + 8, mid - 14))
    s.frame("Top-level design", right_x + right_w + 24, below_y + max(ba_h, dp_h) + 24)
    return s


# ====================================================================== component diagram: server architecture
def server_arch():
    s = Svg(0, 0, "Inside the Artemis server (UML component diagram)",
            "In the exercise module, a REST resource uses a service, which calls a repository. "
            "The service can call the exam module through its API. The repository accesses the database.")
    rows = [
        ("Web layer", "ExerciseResource", "REST", "API client", "Web or mobile app"),
        ("Application layer", "ExerciseService", "ExamLiveEventsApi", "Exam module", "Live exam updates"),
        ("Data layer", "ExerciseRepository", "JDBC", "Database", "PostgreSQL"),
    ]
    left_w = max(s.size_comp(name, example)[0] for name, example, *_ in rows)
    right_w = max(s.size_comp(name, detail)[0] for *_, name, detail in rows)
    x, y, pad, gap = 30, 52, 22, 38
    h = s.size_comp(rows[0][0], rows[0][1])[1]
    module_w = left_w + 2 * pad
    module_h = 44 + len(rows) * h + (len(rows) - 1) * gap + pad
    right_x = x + module_w + 182
    s.cont(x, y, module_w, module_h, "Exercise module")
    for i, (name, example, interface, other, detail) in enumerate(rows):
        top = y + 44 + i * (h + gap)
        s.comp(x + pad, top, name, example, w=left_w)
        s.comp(right_x, top, other, detail, w=right_w)
        if i:
            mid_x = x + pad + left_w // 2
            s.dependency([(mid_x, top - gap), (mid_x, top)])
        # The web layer provides REST. The other layers consume interfaces on the right.
        mid_y = top + h // 2
        ends = [(x + pad + left_w, mid_y), (right_x, mid_y)]
        label = ((x + module_w + right_x) // 2, mid_y - 15)
        s.assembly(ends if i == 0 else ends[::-1], interface, label, stub=pad + 18 if i == 0 else 18)
    s.frame("Server architecture", right_x + right_w + 30, y + module_h + 24)
    return s


# ====================================================================== class diagrams
class Association(NamedTuple):
    source: str
    target: str
    source_count: str = "1"
    target_count: str = "*"
    composition: bool = False  # The source owns the target, independent of their positions in the grid.


def class_diagram(title, description, rows, associations, uses=()):
    """Size the grid to the selected attributes. Connect aligned classes by name, keeping counts at the ends."""
    s = Svg(0, 0, f"{title} (UML class diagram)", description)
    gap_x, gap_y = 84, 66
    boxes = {}

    def width(cell):
        name, *fields = cell
        return round(max([tw(part, 13, True) for part in name.splitlines()] + [tw(f) for f in fields])) + 30

    widths = [max(width(cell) for cell in column if cell) for column in zip(*rows, strict=True)]
    y = 56
    for row in rows:
        height = max(46 + 17 * (len(cell) - 1) + 16 * cell[0].count("\n") for cell in row if cell)
        x = 30
        for cell, w in zip(row, widths):
            if cell:
                name, *fields = cell
                key = name.replace("\n", "")
                boxes[key] = (x, y, w, height)
                s.rect(x, y, w, height)
                for i, part in enumerate(name.splitlines()):
                    s.text(x + w / 2, y + 21 + i * 16, part, 13, "700")
                divider = y + 32 + 16 * name.count("\n")
                s.line([(x, divider), (x + w, divider)], sw=1)
                for i, field in enumerate(fields):
                    s.text(x + 12, divider + 19 + 17 * i, field, anchor="start")
            x += w + gap_x
        y += height + gap_y

    for link in associations:
        x1, y1, w1, h1 = boxes[link.source]
        x2, y2, w2, h2 = boxes[link.target]
        if y1 == y2:
            dx, dy = (1 if x1 < x2 else -1), 0
            mid = y1 + h1 / 2
            start = (x1 + w1 if dx > 0 else x1, mid)
            end = (x2 if dx > 0 else x2 + w2, mid)
            s.multiplicity(start[0] + dx * 7, mid - 9, link.source_count, "start" if dx > 0 else "end")
            s.multiplicity(end[0] - dx * 7, mid - 9, link.target_count, "end" if dx > 0 else "start")
        elif x1 == x2:
            dx, dy = 0, (1 if y1 < y2 else -1)
            mid = x1 + w1 / 2
            start = (mid, y1 + h1 if dy > 0 else y1)
            end = (mid, y2 if dy > 0 else y2 + h2)
            s.multiplicity(mid + 9, start[1] + (18 if dy > 0 else -6), link.source_count)
            s.multiplicity(mid + 9, end[1] + (-6 if dy > 0 else 18), link.target_count)
        else:
            raise ValueError(f"Align {link.source} and {link.target} horizontally or vertically")
        s.line([start, end])
        if link.composition:
            s.diamond(*start, dx, dy)

    for caller, target in uses:
        x1, y1, _, h1 = boxes[caller]
        x2, _, w2, _ = boxes[target]
        mid = y1 + h1 / 2
        s.dependency([(x1, mid), (x2 + w2, mid)])
        s.text((x1 + x2 + w2) / 2, mid - 10, "«use»")
    s.frame(title, x - gap_x + 30, y - gap_y + 24)
    return s


def data_model():
    return class_diagram(
        "Courses, exams and student work",
        "Roles link users to courses. An exercise belongs to a course directly or through an exam group. "
        "Student participations collect submissions, which receive results and feedback.",
        [
            [("UserCourseRole", "role : CourseRole"),
             ("Course", "title : String", "shortName : String", "semester : String"),
             ("Exam", "title : String", "startDate : ZonedDateTime", "endDate : ZonedDateTime")],
            [None,
             ("Exercise", "title : String", "maxPoints : Double", "dueDate : ZonedDateTime"),
             ("ExerciseGroup", "title : String", "isMandatory : Boolean", "sortOrder : Integer")],
            [("User", "login : String", "firstName : String", "lastName : String"),
             ("StudentParticipation", "initializationState : InitializationState", "attempt : int", "individualDueDate : ZonedDateTime"),
             ("Submission", "type : SubmissionType", "submitted : Boolean", "submissionDate : ZonedDateTime")],
            [None,
             ("Feedback", "text : String", "credits : Double", "positive : Boolean"),
             ("Result", "score : Double", "rated : Boolean", "assessmentType : AssessmentType")],
        ],
        [
            Association("User", "UserCourseRole"),
            Association("Course", "UserCourseRole"),
            Association("Course", "Exam", composition=True),
            Association("Exam", "ExerciseGroup", composition=True),
            Association("Course", "Exercise", source_count="0..1", composition=True),
            Association("ExerciseGroup", "Exercise", source_count="0..1", composition=True),
            Association("User", "StudentParticipation"),
            Association("Exercise", "StudentParticipation", composition=True),
            Association("StudentParticipation", "Submission", composition=True),
            Association("Submission", "Result", composition=True),
            Association("Result", "Feedback", composition=True),
        ],
    )


def exam_model():
    return class_diagram(
        "Exam registration and assignment",
        "ExamUser records registration. StudentExam links an exam and its selected exercises to a student. "
        "Each student exam can have several sessions.",
        [
            [("ExamUser", "plannedRoom : String", "plannedSeat : String"),
             ("Exam", "title : String", "examMode : ExamMode", "workingTime : int"),
             ("ExerciseGroup", "title : String", "isMandatory : Boolean", "sortOrder : Integer")],
            [("User", "login : String", "registrationNumber : String"),
             ("StudentExam", "workingTime : Integer", "started : Boolean", "submitted : Boolean", "testRun : Boolean",
              "studentParticipations : StudentParticipation [*]"),
             ("Exercise", "title : String", "maxPoints : Double")],
            [None, ("ExamSession", "instanceId : String", "userAgent : String"), None],
        ],
        [
            Association("Exam", "ExamUser", composition=True),
            Association("User", "ExamUser"),
            Association("Exam", "ExerciseGroup", composition=True),
            Association("Exam", "StudentExam", composition=True),
            Association("User", "StudentExam", source_count="0..1"),
            Association("StudentExam", "Exercise", source_count="*"),
            Association("ExerciseGroup", "Exercise", composition=True),
            Association("StudentExam", "ExamSession", composition=True),
        ],
    )


def assessment_model():
    return class_diagram(
        "Assessment and feedback",
        "A result can have general feedback, static analysis findings and test case outcomes. "
        "A complaint refers to one result and can have one response.",
        [
            [None, ("ScaFeedback", "rule : String", "filePath : String", "penalty : Double"), None],
            [("Feedback", "text : String", "credits : Double", "type : FeedbackType"),
             ("Result", "score : Double", "rated : Boolean", "correctionRound : Integer"),
             ("Complaint", "complaintText : String", "accepted : Boolean")],
            [("ProgrammingExerciseTestCase", "testName : String", "weight : Double", "active : Boolean"),
             ("TestCaseFeedback", "positive : Boolean"),
             ("ComplaintResponse", "responseText : String", "submittedTime : ZonedDateTime")],
        ],
        [
            Association("Result", "ScaFeedback", composition=True),
            Association("Result", "Feedback", composition=True),
            Association("Result", "TestCaseFeedback", composition=True),
            Association("ProgrammingExerciseTestCase", "TestCaseFeedback"),
            Association("Result", "Complaint", target_count="0..1", composition=True),
            Association("Complaint", "ComplaintResponse", target_count="0..1", composition=True),
        ],
    )


def localvc_model():
    return class_diagram(
        "LocalVC repositories and submissions",
        "The programming exercise identifies the tests repository. Template, solution and student participations "
        "identify their own repositories. A student's access log and submissions refer to their participation.",
        [
            [("TemplateProgrammingExercise\nParticipation", "repositoryUri : String"),
             ("ProgrammingExercise", "projectKey : String", "testRepositoryUri : String"),
             ("SolutionProgrammingExercise\nParticipation", "repositoryUri : String")],
            [("VcsAccessLog", "commitHash : String", "timestamp : ZonedDateTime"),
             ("ProgrammingExerciseStudent\nParticipation", "repositoryUri : String", "branch : String"),
             ("ProgrammingSubmission", "commitHash : String", "buildFailed : boolean")],
        ],
        [
            Association("ProgrammingExercise", "TemplateProgrammingExerciseParticipation", target_count="0..1", composition=True),
            Association("ProgrammingExercise", "SolutionProgrammingExerciseParticipation", target_count="0..1", composition=True),
            Association("ProgrammingExercise", "ProgrammingExerciseStudentParticipation", composition=True),
            Association("ProgrammingExerciseStudentParticipation", "VcsAccessLog", composition=True),
            Association("ProgrammingExerciseStudentParticipation", "ProgrammingSubmission", composition=True),
        ],
    )


def localci_model():
    return class_diagram(
        "LocalCI job and result data",
        "BuildJobQueueItem carries the configuration. ResultQueueItem brings the job and build output back to core. "
        "Core uses the queued item to construct a persistent BuildJob that can reference a graded Result.",
        [
            [("BuildConfig", "dockerImage : String", "buildScript : String", "timeoutSeconds : int"),
             ("BuildJobQueueItem", "id : String", "participationId : long", "priority : int", "repositoryInfo : RepositoryInfo"),
             ("BuildJob", "buildJobId : String", "buildGroupId : String", "buildStatus : BuildStatus", "commitHash : String")],
            [("BuildResult", "isBuildSuccessful : boolean", "buildScriptExitCode : Integer"),
             ("ResultQueueItem", "buildLogs : BuildLogDTO [*]", "exception : Throwable [0..1]"),
             ("Result", "score : Double", "completionDate : ZonedDateTime")],
        ],
        [
            Association("BuildConfig", "BuildJobQueueItem"),
            Association("BuildJobQueueItem", "ResultQueueItem", target_count="0..1"),
            Association("BuildResult", "ResultQueueItem", target_count="1"),
            Association("BuildJob", "Result", source_count="*", target_count="0..1"),
        ],
        uses=[("BuildJob", "BuildJobQueueItem")],
    )


# ====================================================================== component diagrams: LocalVC and LocalCI
def localvc():
    s = Svg(0, 0, "LocalVC (UML component diagram)",
            "HTTPS and SSH share repository authorization and the post-push hook. Push handling resolves "
            "the repository and asks the programming module to register the student's submission.")
    https = ("Git over HTTPS", ["ArtemisGitServletService", "LocalVCPushFilter"])
    ssh = ("Git over SSH", ["SshGitCommand", "SshGitLocationResolverService"])
    authorization = ("Git authorization", "LocalVCServletService")
    access = ("Repository permissions", "RepositoryAccessService")
    hook = ("Accepted pushes", "LocalVCPostPushHook")
    push = ("Push handling", "LocalVCPushProcessingService")
    resolver = ("Repository lookup", "LocalVCRepositoryResolverService")
    submission = ("Student submissions", "ProgrammingSubmissionService")
    w = max(s.size_comp(*item)[0] for item in (https, ssh, authorization, access, hook, push, resolver, submission))
    left, top, gap = 30, 56, 44
    center = left + w + gap
    right = center + w + gap
    mid = center + w // 2
    transport_h = s.size_comp(*https)[1]
    h = s.size_comp(*access)[1]
    s.comp(left, top, *https, w=w)
    s.comp(center, top, *authorization, w=w, h=transport_h)
    s.comp(right, top, *ssh, w=w)
    y = top + transport_h // 2
    s.dependency([(left + w, y), (center, y)])
    s.dependency([(right, y), (center + w, y)])
    access_y = top + transport_h + gap
    s.comp(center, access_y, *access, w=w)
    s.dependency([(mid, top + transport_h), (mid, access_y)])

    # Both transports install the same hook. Only accepted pushes reach the lower branch.
    hook_y = access_y + h + gap
    s.comp(center, hook_y, *hook, w=w)
    for x, end in [(left + w // 2, center), (right + w // 2, center + w)]:
        s.dependency([(x, top + transport_h), (x, hook_y + h // 2), (end, hook_y + h // 2)])
    push_y = hook_y + h + gap
    s.comp(left, push_y, *resolver, w=w)
    s.comp(center, push_y, *push, w=w)
    s.comp(right, push_y, *submission, w=w)
    s.dependency([(mid, hook_y + h), (mid, push_y)])
    y = push_y + h // 2
    s.dependency([(center, y), (left + w, y)])
    s.dependency([(center + w, y), (right, y)])
    s.frame("LocalVC and student repositories", right + w + 30, push_y + h + 24)
    return s


def localci():
    s = Svg(0, 0, "LocalCI (UML component diagram)",
            "Core queues builds, manages running jobs and grades results. Build agents claim jobs and report "
            "outcomes through the same distributed data provider. Docker execution stays on the agent.")
    rows = [
        ("Schedule builds", "LocalCITriggerService", "Waiting jobs", "buildJobQueue"),
        ("Manage jobs", "SharedQueueManagementService", "Running jobs", "processingJobs"),
        ("Process results", "LocalCIResultProcessingService", "Build results", "buildResultQueue"),
    ]
    grade = ("Grade submissions", "ProgrammingExerciseGradingService")
    agent = ("Queue processing", "SharedQueueProcessingService")
    execution = ("Build execution", ["BuildJobManagementService", "BuildJobExecutionService"])
    core_w = max(s.size_comp(*grade)[0], *(s.size_comp(n, c)[0] for n, c, _, _ in rows))
    data_w = max(s.size_comp(n, c)[0] for _, _, n, c in rows)
    agent_w = max(s.size_comp(*agent)[0], s.size_comp(*execution)[0])
    pad, gap, row_gap = 16, 46, 18
    start, top = 26, 54
    data_x = start + core_w + pad * 2 + gap
    agent_x = data_x + data_w + pad * 2 + gap
    h = s.size_comp(*agent)[1]
    first = top + 44
    last = first + (len(rows) - 1) * (h + row_gap)
    work_y = last + h + 42
    work_h = s.size_comp(*execution)[1]
    outer_h = work_y + work_h + pad - top
    s.cont(start, top, core_w + 2 * pad, outer_h, "Artemis core")
    s.cont(data_x, top, data_w + 2 * pad, last + h + pad - top, "Shared state")
    s.cont(agent_x, top, agent_w + 2 * pad, outer_h, "Build agent")
    s.comp(agent_x + pad, first, *agent, w=agent_w, h=last + h - first)
    for i, action in enumerate(["Claim the next job", "Track the active attempt", "Publish the outcome"]):
        s.text(agent_x + pad + 12, first + 92 + i * 36, action, 12, anchor="start")
    for i, (name, service, structure, key) in enumerate(rows):
        y = first + i * (h + row_gap)
        s.comp(start + pad, y, name, service, w=core_w)
        s.comp(data_x + pad, y, structure, key, w=data_w)
        mid = y + h // 2
        s.dependency([(start + pad + core_w, mid), (data_x + pad, mid)])
        s.dependency([(agent_x + pad, mid), (data_x + pad + data_w, mid)])

    for x, width, component in [(start, core_w, grade), (agent_x, agent_w, execution)]:
        s.comp(x + pad, work_y, *component, w=width, h=work_h)
        mid = x + pad + width // 2
        s.dependency([(mid, last + h), (mid, work_y)])
    s.frame("LocalCI and build agents", agent_x + agent_w + 2 * pad + 26, top + outer_h + 24)
    return s


# ====================================================================== deployment diagram
def deployment():
    s = Svg(0, 0, "Artemis deployment overview (UML deployment diagram)",
            "The reverse proxy forwards web and Git traffic from user devices to core nodes running LocalVC and LocalCI. "
            "A broker node relays websocket messages, a distributed data server hosts Redis or Valkey, and a database server hosts PostgreSQL. "
            "Build agents clone from LocalVC. Build agents, JPlag and AI workers exchange jobs with core through Redis or Valkey. "
            "The services node hosts JPlag and private renderers. Core and AI workers call renderers over HTTP.")
    d = Svg.DEPTH
    node_h = 78
    row = 44  # between two rows of boxes, the length of a vertical connector

    users = ["Web Browser", "Mobile App", "Git Client"]
    core_w = max(node_size("Core Node", ["Artemis Server"])[0], node_size("Distributed Data Server", ["Redis or Valkey"])[0])
    broker_y = 56
    core_y = broker_y + node_h + row + d
    redis_y = core_y + node_h + row + d
    chain = core_y + 34  # the height of the horizontal connectors

    # the user device ends at the same height as the proxy and the core node
    ud_h = node_size("User Device", users)[1]
    ud = node_with(s, 30, core_y + node_h - ud_h, "User Device", users)
    proxy_w = node_size("Reverse Proxy", ["nginx"])[0]
    proxy_x = ud[0] + ud[2] + d + 92
    node_with(s, proxy_x, core_y, "Reverse Proxy", ["nginx"], w=proxy_w)
    s.line([(ud[0] + ud[2] + d, chain), (proxy_x, chain)])
    s.text((ud[0] + ud[2] + d + proxy_x) / 2, chain - 8, "«HTTPS, SSH»", 10)

    proxy_right = proxy_x + proxy_w + d
    col_x = proxy_right + 160
    s.line([(proxy_right, chain), (col_x, chain)])
    s.text((proxy_right + col_x) / 2, chain - 8, "«HTTP, WebSocket, SSH»", 10)
    node_with(s, col_x, core_y, "Core Node", ["Artemis Server"], w=core_w)
    # Leave space to the left of the broker for the database connection.
    broker_w = node_size("Broker Node", ["ActiveMQ Artemis"])[0]
    node_with(s, col_x + core_w - broker_w, broker_y, "Broker Node", ["ActiveMQ Artemis"])
    node_with(s, col_x, redis_y, "Distributed Data Server", ["Redis or Valkey"], w=core_w)

    vx = col_x + core_w // 2 + d // 2  # inside the width of the front and of the top face of both boxes
    s.line([(vx, broker_y + node_h), (vx, core_y - d)])
    s.text(vx + 10, (broker_y + node_h + core_y - d) / 2 + 4, "«STOMP»", 10, anchor="start")
    s.line([(vx, core_y + node_h), (vx, redis_y - d)])
    s.text(vx + 10, (core_y + node_h + redis_y - d) / 2 + 4, "«Redis»", 10, anchor="start")

    # the build agent node stands beside the distributed data server, below the reverse proxy
    git_x = proxy_right + 60
    agent_w = node_size("Build Agent Node", ["Artemis Build Agent"])[0]
    agent_x = git_x + 25 - agent_w
    node_with(s, agent_x, redis_y, "Build Agent Node", ["Artemis Build Agent"], w=agent_w)
    mid = redis_y + 34
    s.line([(agent_x + agent_w + d, mid), (col_x, mid)])
    s.text((agent_x + agent_w + d + col_x) / 2, mid - 8, "«Redis»", 10)
    s.line([(col_x, core_y + 64), (git_x, core_y + 64), (git_x, redis_y - d)])
    s.text(git_x + 8, (core_y + node_h + redis_y - d) / 2 + 4, "«Git (HTTPS, SSH)»", 10, anchor="start")

    # The database sits above the build agent. Only the core connects to it.
    db_w = node_size("Database Server", ["PostgreSQL"])[0]
    db_x = agent_x + agent_w - db_w
    node_with(s, db_x, broker_y, "Database Server", ["PostgreSQL"])
    db_y = broker_y + 34
    db_link = col_x + 22
    s.line([(db_x + db_w + d, db_y), (db_link, db_y), (db_link, core_y - d)])
    s.text((db_x + db_w + d + db_link) / 2, db_y - 8, "«JDBC»", 10)

    # Group private renderers on one host. JPlag is a queue consumer on the same host.
    right = col_x + core_w + d
    services_x = right + 114
    services = ["Renderers", "JPlag worker"]
    worker = ["Artemis AI Worker"]
    host_w = max(node_size("Services Node", services)[0], node_size("AI Worker Node", worker)[0])
    services_h = node_size("Services Node", services)[1]
    services_y = core_y + node_h - services_h
    node_with(s, services_x, services_y, "Services Node", services, w=host_w)
    node_with(s, services_x, redis_y, "AI Worker Node", worker, w=host_w)
    http_y = core_y + 12
    s.line([(right, http_y), (services_x, http_y)])
    s.text((right + services_x) / 2, http_y - 8, "«HTTP»", 10)

    # The two connections to the shared store end at different heights, leaving both labels clear.
    bend = services_x - 30
    jplag_y = core_y + node_h - 24
    s.line([(services_x, jplag_y), (bend, jplag_y), (bend, redis_y + 12), (right, redis_y + 12)])
    s.text((right + bend) / 2, redis_y + 4, "«Redis»", 10)
    s.line([(right, mid + 18), (services_x, mid + 18)])
    s.text((right + services_x) / 2, mid + 10, "«Redis»", 10)
    # Hyperion validates generated diagrams with PlantUML over the private network.
    worker_link = services_x + host_w // 3
    s.line([(worker_link, core_y + node_h), (worker_link, redis_y - d)])
    s.text(worker_link + 10, core_y + node_h + row // 2 + 4, "«HTTP» PlantUML", 10, anchor="start")
    s.frame("Deployment overview", services_x + host_w + d + 24, redis_y + node_h + 24)
    return s


# ====================================================================== component diagrams: rendering
def rendering_services(s, x, top, rows):
    """Align the consumer inside Artemis and the private HTTP provider on either side of each interface."""
    local_w = max(s.size_comp(name, detail)[0] for name, detail, *_ in rows)
    remote_w = max(s.size_comp(name, detail)[0] for _, _, _, name, detail in rows)
    gap = max(tw(path, 11) for _, _, path, _, _ in rows) + 60
    remote = round(x + local_w + gap)
    for i, (name, detail, path, provider, result) in enumerate(rows):
        y = top + i * 94
        s.comp(x, y, name, detail, w=local_w)
        s.comp(remote, y, provider, result, w=remote_w)
        s.assembly([(remote, y + 33), (x + local_w, y + 33)], path, ((remote + x + local_w) / 2, y + 17), stub=36)
    return remote + remote_w + 24


def problem_statement():
    s = Svg(0, 0, "Problem statement rendering (UML component diagram)",
            "A reader asks the core for HTML. Inside the core, the statement renderer resolves tests and uses the PlantUML client and math service independently. "
            "The two private services return SVG to the core.")
    rows = [("PlantUML client", "Resolved source and theme", "POST /render/svg", "PlantUML (Go)", "Diagram SVG"),
            ("MathRenderingService", "Distinct formulas and theme", "POST /v1/render", "RaTeX (Rust)", "Formula SVG and metrics")]
    client_w = s.size_comp("API client", "Reader or editor")[0]
    core_x = 24 + client_w + 120
    statement_x = core_x + 22
    name = "ProblemStatementRenderingService"
    statement_w = s.size_comp(name)[0]
    local_x = statement_x + statement_w + 52
    local_w = max(s.size_comp(n, sub)[0] for n, sub, *_ in rows)
    s.cont(core_x, 54, local_x + local_w + 22 - core_x, 224, "Artemis core", "Spring Boot")
    s.comp(24, 151, "API client", "Reader or editor")
    s.comp(statement_x, 127, name, ["Markdown and test outcomes", "Task links and diagram colors", "HTML and diagnostics"], h=114)
    s.assembly([(statement_x, 184), (24 + client_w, 184)], "Statement API", (core_x - 60, 168), stub=34)
    for y in (137, 231):
        s.dependency([(statement_x + statement_w, y), (local_x, y)])
    width = rendering_services(s, local_x, 104, rows)
    s.frame("Problem statement rendering", width, 302)
    return s


def exam_pdf():
    s = Svg(0, 0, "Exam summary rendering (UML component diagram)",
            "Downloads and archives share one PDF service in Artemis core. The core collects visible diagrams and formulas, sends a self-contained document "
            "to the Go service for typesetting in Typst and validates the PDF before delivery.")
    rows = [("Statement diagrams", "Resolved PlantUML source", "POST /render/svg", "PlantUML (Go)", "Diagram SVG"),
            ("Modeling diagrams", "Visible Apollon model", "POST /api/converter/svg", "Apollon converter", "Model SVG"),
            ("MathRenderingService", "Visible formulas in light mode", "POST /v1/render", "RaTeX (Rust)", "Formula SVG and metrics"),
            ("ExamSummaryPdfRendererService", "Document, labels and images", "POST /render", "Exam PDF renderer", "Go and Typst · tagged PDF")]
    name = "ExamSummaryPdfService"
    main_x = 46
    main_w = s.size_comp(name)[0]
    local_x = main_x + main_w + 52
    local_w = max(s.size_comp(n, sub)[0] for n, sub, *_ in rows)
    s.cont(24, 54, local_x + local_w + 22 - 24, 420, "Artemis core", "Spring Boot")
    s.comp(main_x, 104, "PDF entry points", ["Individual download", "Exam archive"], w=main_w)
    s.comp(main_x, 240, name, ["Apply visibility rules", "Collect pictures and formulas", "Build the render request", "Return the validated PDF"], w=main_w, h=126)
    mid = main_x + main_w // 2
    s.dependency([(mid, 184), (mid, 240)])
    for i in range(len(rows)):
        y = 137 + i * 94
        start = 258 + i * 30
        right = main_x + main_w
        bend = right + (16 if i in (0, 3) else 32)
        s.dependency([(right, start), (bend, start), (bend, y), (local_x, y)])
    width = rendering_services(s, local_x, 104, rows)
    s.frame("Exam summary rendering", width, 498)
    return s


DIAGRAMS = {
    "TopLevelDesign.svg": top_level,
    "ProblemStatementRendering.svg": problem_statement,
    "ExamSummaryRendering.svg": exam_pdf,
    "DeploymentOverview.svg": deployment,
    "DataModel.svg": data_model,
    "ServerArchitecture.svg": server_arch,
    "ExamModel.svg": exam_model,
    "AssessmentModel.svg": assessment_model,
    "LocalVC.svg": localvc,
    "LocalVCModel.svg": localvc_model,
    "LocalCI.svg": localci,
    "LocalCIModel.svg": localci_model,
}


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="fail when a committed SVG file differs from the generated one")
    parser.add_argument("--out", type=Path, default=OUT, help="the directory of the SVG files")
    args = parser.parse_args()
    outdated = []
    for name, diagram in DIAGRAMS.items():
        text = diagram().render()
        path = args.out / name
        if args.check:
            if not path.exists() or path.read_text(encoding="utf-8") != text:
                outdated.append(name)
        else:
            path.write_text(text, encoding="utf-8")
    if outdated:
        print("These diagrams differ from what generate_architecture_diagrams.py draws: " + ", ".join(outdated))
        print("Change the generator and run it without --check. Do not edit the SVG files by hand.")
        return 1
    print("Architecture diagrams are up to date." if args.check else "Architecture diagrams written.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
