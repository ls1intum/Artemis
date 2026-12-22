// The exam summary of one student exam.
//
// This template reads one file, data.json (the render request), and prints it. It has no text of its own: every label comes
// from `labels`, every date is already local, and nothing a student or an instructor wrote is ever evaluated as markup or code.
// Strings are inserted as values (`#x` of a string is text, not markup), and `eval` and `read` are not used. The only files it opens besides the request are
// the pictures that the service wrote next to it, under names the service chose.

#let req = json("data.json")
#let doc = req.document
#let meta = doc.meta
#let labels = req.labels
#let md = req.at("markdown", default: (:))
#let images = req.at("images", default: (:))

// ---------------------------------------------------------------------------------------------------------------------------
// Helpers

/// The label of a key. A missing key prints its name, so a gap in the labels is visible and does not stop the document.
#let t(key) = labels.at(key, default: key)

#let get(dict, key, default: none) = dict.at(key, default: default)

/// A text of the request. Artemis leaves out every text and list that is empty, so a field without a value is not an error.
#let str-of(dict, key) = dict.at(key, default: "")

/// A string that may be longer than a line gets break opportunities. Typst cannot break a word without a space and would clip it.
#let breakable(s) = s.replace(regex("[^\s\u{200B}]{30}"), m => m.text + "\u{200B}")

#let is-de = meta.language == "de"

#let num(x) = {
  if x == none { return "–" }
  let s = str(x)
  if is-de { s.replace(".", ",") } else { s }
}

/// Round earned values like RoundingUtil (decimal HALF_UP). Keep configured maxima and grade boundaries exact.
#let score(x) = if x == none { "–" } else { num(float(calc.round(decimal(str(x)), digits: doc.exam.accuracyOfScores))) }

#let pct(x) = if x == none { "–" } else { score(x) + " %" }

/// A local timestamp "2026-12-19T14:05:00" as "19.12.2026, 14:05" or "2026-12-19 14:05".
#let when(s) = {
  if s == none { return "–" }
  let day = s.slice(0, 10)
  let time = s.slice(11, 16)
  if is-de {
    let p = day.split("-")
    p.at(2) + "." + p.at(1) + "." + p.at(0) + ", " + time
  } else { day + " " + time }
}

#let duration(seconds) = {
  if seconds == none { return "–" }
  let minutes = calc.floor(seconds / 60)
  if minutes >= 60 { str(calc.floor(minutes / 60)) + " h " + str(calc.rem(minutes, 60)) + " min" } else { str(minutes) + " min" }
}

#let muted = luma(100)
#let line-color = luma(205)
#let panel = luma(246)
#let accent = rgb("#3e8acc")
#let ok-color = rgb("#1b7f3b")
#let bad-color = rgb("#b3261e")
#let warn-fill = rgb("#fff4d6")

#let mono = ("Noto Sans Mono", "DejaVu Sans Mono", "Menlo", "Courier New")
#let sans = ("Inter", "Noto Sans", "Noto Sans CJK SC", "Noto Sans CJK JP", "Noto Sans CJK KR", "Noto Sans Arabic", "Noto Sans Hebrew", "Noto Color Emoji", "Helvetica", "Arial")

/// A text of a person with its line breaks.
#let lines(s) = s.split("\n").map(breakable).join(linebreak())

/// Says what a text or list leaves out. The hash identifies the full content.
#let omission(truncation, label) = if truncation != none {
  block(above: 4pt, below: 4pt, text(font: sans, fill: muted, style: "italic", size: 8.5pt)[#label.replace("{0}", str(truncation.omitted)) SHA-256: #breakable(truncation.sha256)])
}

/// A picture of the request, an SVG document or a file that the service wrote. It is printed at its own size, but not wider than the space it has and not taller than most
/// of a page. PDF/UA requires the alternative text.
#let picture(key, alt) = {
  let entry = images.at(key)
  let draw(..size) = if type(entry) == str { image(bytes(entry), format: "svg", alt: alt, ..size) } else { image(entry.file, alt: alt, ..size) }
  box(layout(space => {
    let natural = measure(draw())
    draw(width: natural.width * calc.min(1, space.width / natural.width, 20cm / natural.height))
  }))
}

#let key-value(rows) = {
  let cells = ()
  for (k, v) in rows {
    cells.push(text(fill: muted)[#k])
    cells.push(v)
  }
  block(breakable: false, grid(columns: (auto, 1fr), column-gutter: 10pt, row-gutter: 5pt, ..cells))
}

/// A muted label over a block. It stays on the page of what follows.
#let caption(body) = block(sticky: true, text(fill: muted, body))

// ---------------------------------------------------------------------------------------------------------------------------
// Markdown trees

/// Draw only server-provided outlines. Source is alternative text or ordinary text, never Typst input.
#let formula(n) = {
  let key = get(n, "key")
  let math = req.at("math", default: (:))
  if key != none and key in images and key in math and type(images.at(key)) == str {
    let size = math.at(key)
    box(layout(space => {
      let scale = calc.min(1, space.width / (size.widthEm * text.size), 18cm / (size.heightEm * text.size))
      let eq = image(bytes(images.at(key)), format: "svg", alt: n.source, width: size.widthEm * scale * 1em)
      if n.display { box(width: 100%, align(center, eq)) }
      else { box(baseline: size.depthEm * scale * 1em, eq) }
    }))
  } else {
    let delimiter = if n.display { "$$" } else { "$" }
    text(font: mono, size: 0.92em, fill: luma(40), raw(delimiter + breakable(str-of(n, "source")) + delimiter))
  }
}

/// One inline node.
#let render-inline(n) = {
  let k = n.type
  if k == "text" { breakable(str-of(n, "text")) }
  else if k == "code" { text(font: mono, size: 0.92em, fill: luma(40), raw(breakable(str-of(n, "text")))) }
  else if k == "emphasis" { emph([] + get(n, "content", default: ()).map(render-inline).join()) }
  else if k == "strong" { strong([] + get(n, "content", default: ()).map(render-inline).join()) }
  else if k == "strikethrough" { strike([] + get(n, "content", default: ()).map(render-inline).join()) }
  else if k == "link" {
    get(n, "content", default: ()).map(render-inline).join()
    if get(n, "destination") != none { text(fill: muted, size: 0.9em)[ (#breakable(n.destination))] }
  }
  else if k == "image" {
    let alt = get(n, "alt", default: t("md.image"))
    if get(n, "key") != none and n.key in images { picture(n.key, alt) } else { text(fill: muted)[\[#t("md.image")#if get(n, "alt") != none [: #breakable(alt)]\]] }
  }
  else if k == "task" {
    let status = t("task." + n.status).replace("{0}", str(n.passedTests)).replace("{1}", str(n.totalTests))
    [#strong(breakable(str-of(n, "name"))) #text(size: 0.92em, fill: if n.status == "SUCCESS" { ok-color } else if n.status == "FAIL" { bad-color } else { muted })[(#status)]]
  }
  else if k == "spot" { box(stroke: (bottom: 0.7pt + muted), outset: (bottom: 2pt), inset: (x: 3pt))[#text(size: 0.8em, fill: muted)[#str(n.number):] #if get(n, "text") != none { breakable(n.text) } else [–]] }
  else if k == "formula" { formula(n) }
  else if k == "break" { linebreak() }
  else { none }
}

/// The inline nodes of a paragraph, a heading or a table cell.
#let render-inlines(parent) = [] + get(parent, "content", default: ()).map(render-inline).join()

/// Whether a node prints any text. A heading without text, for example one that is only a picture, would make the PDF invalid.
#let has-text(n) = {
  if n.type in ("text", "code") { str-of(n, "text").trim() != "" }
  else if n.type == "formula" { true }
  else { get(n, "content", default: ()).any(has-text) }
}

#let render-code(b) = {
  let lines = get(b, "lines", default: ())
  block(width: 100%, fill: panel, stroke: 0.5pt + line-color, inset: 6pt, radius: 2pt, above: 8pt, below: 8pt, breakable: true)[
    #set text(font: mono, size: 8pt)
    #set par(leading: 0.45em, spacing: 0.45em)
    #for l in lines {
      grid(columns: (9pt, 1fr),
        text(fill: muted)[#if get(l, "continuation", default: false) [»]],
        raw(if str-of(l, "text") == "" { " " } else { l.text }))
    }
    #if get(b, "omittedLines", default: 0) > 0 {
      omission((omitted: b.omittedLines, sha256: b.sha256), t("md.omittedLines"))
    }
  ]
}

/// One block node. Headings are all level 3, whatever the author wrote, so that the outline of the document stays valid; their size shows the author's level.
#let render-block(b) = {
  let k = b.type
  if k == "paragraph" { par(render-inlines(b)) }
  else if k == "heading" and not has-text(b) { par(render-inlines(b)) }
  else if k == "heading" {
    let sizes = (1.35em, 1.2em, 1.1em, 1.0em, 0.95em, 0.9em)
    block(above: 1em, below: 0.6em, sticky: true)[
      #heading(level: 3, outlined: false, text(size: sizes.at(b.level - 1), render-inlines(b)))
    ]
  }
  else if k == "code" { render-code(b) }
  else if k == "quote" {
    block(inset: (left: 10pt), stroke: (left: 2pt + line-color), above: 8pt, below: 8pt)[
      #get(b, "content", default: ()).map(render-block).join()
    ]
  }
  else if k == "list" {
    let items = get(b, "items", default: ()).map(item => [] + item.map(render-block).join())
    if b.ordered { enum(start: b.start, ..items) } else { list(..items) }
  }
  else if k == "table" {
    let rows = get(b, "rows", default: ())
    if rows.len() > 0 {
      let columns = calc.max(..rows.map(r => get(r, "cells", default: ()).len()))
      let aligns = range(columns).map(i => {
        let first = get(rows.first(), "cells", default: ())
        let a = if i < first.len() { get(first.at(i), "alignment") } else { none }
        if a == "center" { center } else if a == "right" { right } else { left }
      })
      let cell(c, header) = {
        let content = render-inlines(c)
        if header { strong(content) } else { content }
      }
      let padded(r) = {
        let cs = get(r, "cells", default: ())
        range(columns).map(i => if i < cs.len() { cell(cs.at(i), get(cs.at(i), "header", default: false)) } else { [] })
      }
      let head = rows.filter(r => get(r, "cells", default: ()).len() > 0 and get(r.cells.first(), "header", default: false))
      let body = rows.filter(r => not (get(r, "cells", default: ()).len() > 0 and get(r.cells.first(), "header", default: false)))
      block(above: 8pt, below: 8pt)[
        #table(columns: (1fr,) * columns, align: (x, y) => aligns.at(x), stroke: 0.5pt + line-color, inset: 5pt,
          ..if head.len() > 0 { (table.header(..head.map(padded).flatten()),) } else { () },
          ..body.map(padded).flatten())
      ]
    }
  }
  else if k == "rule" { line(length: 100%, stroke: 0.5pt + line-color) }
  else { none }
}

/// The markdown tree under a key of the request, or nothing.
#let markdown(key) = {
  let tree = md.at(key, default: none)
  if tree != none {
    get(tree, "blocks", default: ()).map(render-block).join()
    omission(get(tree, "truncation"), t("omitted.characters"))
  }
}

// ---------------------------------------------------------------------------------------------------------------------------
// Document

#set document(title: t("title") + ": " + str-of(doc.exam, "title"), author: str-of(doc.student, "name") + " (" + doc.student.login + ")", keywords: (str-of(doc.exam, "title"),))
#set text(font: sans, size: 9.5pt, lang: meta.language, fallback: true)
#set par(justify: false, leading: 0.62em, spacing: 0.9em)
#set page(
  paper: "a4",
  margin: (x: 18mm, top: 26mm, bottom: 24mm),
  header: context {
    set text(size: 8pt, fill: muted)
    grid(columns: (1fr, auto), breakable(str-of(doc.exam, "title") + " · " + str-of(doc.student, "name") + " (" + doc.student.login + ")"), t("profile." + meta.viewProfile) + " · " + t("header.exam") + " " + str(doc.exam.examId) + " · " + t("header.studentExam") + " " + str(doc.student.studentExamId))
    v(-4pt)
    line(length: 100%, stroke: 0.5pt + line-color)
  },
  footer: context {
    set text(size: 7.5pt, fill: muted)
    line(length: 100%, stroke: 0.5pt + line-color)
    v(-3pt)
    grid(columns: (1fr, auto),
      [#t("footer.generated") #when(meta.generatedAt) (#meta.timeZone) · #t("footer.version") #meta.rendererVersion · #t("footer.hash") #raw(req.contentHash.slice(0, 16))],
      counter(page).display("1 / 1", both: true))
  },
)
// Typst prints code at 80 % of the text size. The sizes in this template are the final ones.
#show raw: set text(size: 1.25em)
#show heading.where(level: 1): set text(size: 14pt)
#show heading.where(level: 1): set block(above: 1.6em, below: 0.8em)
#show heading.where(level: 2): set text(size: 11pt)
#show heading.where(level: 2): set block(above: 1.2em, below: 0.6em)
#show heading.where(level: 3): set text(size: 10pt)
#show table: set table(inset: 5pt)
#show link: set text(fill: accent)

#title[#t("title")]

#text(size: 13pt, weight: "semibold")[#breakable(str-of(doc.exam, "title"))]

#let result = get(doc, "result")

/// Whose exam this is and how it ended, large enough to find at a glance. The grade is the final one, with the bonus.
#block(width: 100%, fill: panel, stroke: 0.5pt + line-color, inset: 12pt, radius: 3pt, above: 12pt, below: 14pt, {
  let fact(label, value) = box[#text(fill: muted)[#label:] #value]
  let student = {
    text(fill: muted)[#t("student.name")]
    linebreak()
    text(size: 20pt, weight: "bold", breakable(str-of(doc.student, "name")))
    linebreak()
    (
      ..if get(doc.student, "registrationNumber") != none { (fact(t("student.registrationNumber"), strong(breakable(doc.student.registrationNumber))),) } else { () },
      fact(t("student.login"), breakable(doc.student.login)),
    ).join(h(12pt))
  }
  if result == none { student } else {
    let achieved = score(get(result, "achievedPoints")) + " / " + num(get(result, "maxPoints"))
    let grade = get(result, "grade")
    // without a grading scale, the points are the result
    let (label, value) = if grade != none { (t("result.grade"), grade) } else { (t("result.points"), achieved) }
    // the name of a grade can be a sentence
    let short = value.clusters().len() <= 12
    grid(columns: if short { (1fr, auto) } else { (3fr, 2fr) }, column-gutter: 12pt, align: (left, right), student, {
      text(fill: muted)[#label]
      linebreak()
      text(size: if short { 20pt } else { 12pt }, weight: "bold", breakable(value))
      linebreak()
      (
        ..if grade != none { (fact(t("result.points"), achieved),) } else { () },
        pct(get(result, "achievedScore")),
        ..if get(result, "passed") != none { (fact(t("result.passed"), if result.passed { t("result.passedYes") } else { t("result.passedNo") }),) } else { () },
      ).join(h(8pt))
    })
  }
})

#key-value((
  ..if get(doc.exam, "courseTitle") != none { ((t("exam.course"), breakable(doc.exam.courseTitle)),) } else { () },
  ..if get(doc.exam, "moduleNumber") != none { ((t("exam.module"), breakable(doc.exam.moduleNumber)),) } else { () },
  ..if get(doc.exam, "examiner") != none { ((t("exam.examiner"), breakable(doc.exam.examiner)),) } else { () },
  (t("exam.mode"), t("examMode." + doc.exam.examMode)),
  (t("exam.start"), when(get(doc.exam, "startDate"))),
  (t("exam.end"), when(get(doc.exam, "endDate"))),
  ..if get(doc.exam, "workingTimeSeconds", default: 0) > 0 { ((t("exam.workingTime"), duration(doc.exam.workingTimeSeconds)),) } else { () },
  ..if get(doc.exam, "gracePeriodSeconds") != none { ((t("exam.gracePeriod"), str(doc.exam.gracePeriodSeconds) + " s"),) } else { () },
  ..if get(doc.exam, "studentReviewStartDate") != none or get(doc.exam, "studentReviewEndDate") != none {
    ((t("exam.review"), when(get(doc.exam, "studentReviewStartDate")) + " – " + when(get(doc.exam, "studentReviewEndDate"))),)
  } else { () },
))

#v(6pt)
#line(length: 100%, stroke: 0.5pt + line-color)
#v(2pt)

#key-value((
  (t("student.studentExamId"), str(doc.student.studentExamId)),
  (t("student.started"), when(get(doc.student, "startedDate"))),
  (t("student.submitted"), if doc.student.submitted { when(get(doc.student, "submissionDate")) } else { t("student.notSubmitted") }),
  (t("student.workingTime"), duration(get(doc.student, "workingTimeSeconds"))),
))

#for notice in get(doc, "notices", default: ()) {
  block(fill: warn-fill, stroke: 0.5pt + rgb("#e2b93b"), inset: 8pt, radius: 2pt, width: 100%, above: 10pt, below: 0pt)[
    #strong(t("notice." + notice + ".title")) #t("notice." + notice + ".text")
  ]
}

#let replaced-glyphs = req.at("replacedGlyphs", default: 0)
#if replaced-glyphs > 0 {
  block(fill: warn-fill, stroke: 0.5pt + rgb("#e2b93b"), inset: 8pt, radius: 2pt, width: 100%, above: 6pt, below: 0pt)[
    #strong(t("notice.glyphs.title")) #t("notice.glyphs.text").replace("{0}", str(replaced-glyphs))
  ]
}

// Result overview

#let grade-key(steps) = table(columns: (1fr, auto, auto), align: (left, right, left), stroke: (x, y) => (bottom: 0.5pt + line-color), inset: (x: 5pt, y: 4pt),
  table.header(..(t("gradeKey.col.grade"), t("gradeKey.col.range"), t("gradeKey.col.passing")).map(strong)),
  ..steps.map(g => (
    if g.achieved { strong(breakable(str-of(g, "gradeName")) + " (" + t("gradeKey.achieved") + ")") } else { breakable(str-of(g, "gradeName")) },
    num(g.lowerBound) + " % " + (if g.lowerInclusive { "≤" } else { "<" }) + " … " + (if g.upperInclusive { "≤" } else { "<" }) + " " + num(g.upperBound) + " %",
    if g.passing { t("gradeKey.passing") } else { t("gradeKey.failing") },
  )).flatten())

/// Where an exercise starts.
#let exercise-label(position) = label("exercise-" + str(position))

/// The exercises with the pages they start on. The titles and the page numbers are links, because the document can have many pages.
#let outline-of-exercises(rows, columns, cells) = table(
  columns: (auto, 1fr) + (auto,) * (columns.len() + 1), align: (right, left, left) + (right,) * columns.len(), stroke: (x, y) => (bottom: 0.5pt + line-color), inset: (x: 5pt, y: 4pt),
  table.header(..(t("result.col.number"), t("result.col.title"), ..columns, t("result.col.page")).map(strong)),
  ..rows.map(r => (
    str(r.position),
    link(exercise-label(r.position), breakable(str-of(r, "title"))) + if get(r, "included", default: "INCLUDED_COMPLETELY") != "INCLUDED_COMPLETELY" { text(fill: muted, size: 0.9em)[ (#t("included." + r.included))] },
    ..cells(r),
    link(exercise-label(r.position), context str(counter(page).at(exercise-label(r.position)).first())),
  )).flatten())

#let points-of(r, ..achieved) = achieved.pos().join() + num(get(r, "maxPoints")) + if get(r, "bonusPoints", default: 0) > 0 { " (+" + num(r.bonusPoints) + ")" } else { "" }

#if result == none {
  heading(level: 1)[#t("result.exercises")]
  outline-of-exercises(doc.exercises, (t("result.col.type"), t("exercise.maxPoints")), r => (t("exerciseType." + r.type), points-of(r)))
} else {
  let details = ()
  if get(result, "maxBonusPoints", default: 0) > 0 { details.push((t("result.maxBonusPoints"), num(result.maxBonusPoints))) }
  if get(result, "gradeBeforeBonus") != none { details.push((t("result.gradeBeforeBonus"), breakable(result.gradeBeforeBonus))) }
  let bonus = get(result, "bonus")
  if bonus != none {
    details += (
      (t("result.bonusSource"), breakable(get(bonus, "bonusFromTitle", default: "–"))),
      (t("result.bonusGrade"), breakable(get(bonus, "bonusGrade", default: "–"))),
      (t("result.finalPoints"), score(get(bonus, "finalPoints"))),
      (t("result.finalGrade"), breakable(get(bonus, "finalGrade", default: "–"))),
    )
  }
  if details.len() > 0 {
    heading(level: 1)[#t("result.title")]
    key-value(details)
  }

  heading(level: 1)[#t("result.exercises")]
  outline-of-exercises(get(result, "exercises", default: ()), (t("result.col.type"), t("result.col.points"), t("result.col.percentage")), r => (
    t("exerciseType." + r.type),
    points-of(r, score(get(r, "achievedPoints")) + " / "),
    pct(get(r, "percentage")),
  ))

  let gradeKey = get(result, "gradeKey", default: ())
  if gradeKey.len() > 0 {
    heading(level: 1)[#t("result.gradeKey")]
    grade-key(gradeKey)
  }
  let bonusGradeKey = get(result, "bonusGradeKey", default: ())
  if bonusGradeKey.len() > 0 {
    heading(level: 1)[#t("result.bonusGradeKey")]
    grade-key(bonusGradeKey)
  }
}

// Exercises

/// What a feedback item is about. The name of a test is missing if the exercise does not show it to students.
#let feedback-title(f) = {
  let name = get(f, "text")
  if f.kind == "REVIEW" { if name != none { breakable(name) } }
  else {
    t("feedback.kind." + f.kind)
    if name != none { [#if f.kind != "TEST" [:] #breakable(name)] }
    if f.kind == "TEST" and get(f, "positive") != none { " " + if f.positive { t("feedback.passed") } else { t("feedback.failed") } }
  }
}

#let feedback-number(n) = text(size: 0.85em, weight: "bold", fill: accent)[\[#str(n)\]]

#let feedback-list(items, omitted) = {
  if items.len() > 0 {
    heading(level: 2)[#t("exercise.feedback")]
    for f in items {
      let positive = get(f, "positive")
      block(width: 100%, inset: (left: 8pt, y: 3pt), stroke: (left: 2pt + (if positive == true { ok-color } else if positive == false { bad-color } else { line-color })), above: 6pt, below: 0pt)[
        #let title = (
          if get(f, "number") != none { feedback-number(f.number) },
          if f.kind != "REVIEW" or get(f, "text") != none { strong(feedback-title(f)) },
          if get(f, "credits") != none { text(fill: muted)[#score(f.credits) #t("exercise.pointsShort")] },
          if get(f, "reference") != none { text(fill: muted, size: 0.9em)[(#lines(f.reference))] },
        ).filter(part => part != none)
        // many comments of assessors have no title, and an empty line in its place looks like a missing text
        #(title.join(h(8pt)))
        #if get(f, "detailText") != none [#if title.len() > 0 { linebreak() }#lines(f.detailText)]
        #omission(get(f, "truncation"), t("omitted.characters"))
      ]
    }
    omission(omitted, t("omitted.feedback"))
  }
}

/// A drawing in a frame.
#let drawing(key, alt) = block(width: 100%, breakable: false, stroke: 0.5pt + line-color, inset: 6pt, radius: 2pt, align(center, picture(key, alt)))

#let answer-block(body) = {
  block(width: 100%, fill: panel, stroke: 0.5pt + line-color, inset: 8pt, radius: 2pt, breakable: true)[
    #set par(spacing: 0.5em, leading: 0.55em)
    #body
  ]
}

#let answer-text(s) = answer-block(lines(s))

/// A text answer whose parts are marked with the number of the feedback about them.
#let answer-segments(segments) = answer-block(segments.map(segment => {
  let number = get(segment, "feedbackNumber")
  if number == none { lines(str-of(segment, "text")) } else { [#underline(stroke: 0.7pt + accent, offset: 2pt, lines(str-of(segment, "text")))#feedback-number(number)] }
}).join())

/// A complaint or a request for more feedback of the student and the answer to it.
#let complaint-block(c) = {
  if c == none { return }
  heading(level: 2)[#t("complaint.title." + c.type)]
  block(width: 100%, inset: (left: 8pt, y: 3pt), stroke: (left: 2pt + line-color), above: 6pt, below: 0pt)[
    #text(fill: muted, size: 8.5pt)[#t("complaint.submitted") #when(get(c, "submittedAt"))]
    #if get(c, "text") != none { answer-text(c.text) }
  ]
  if get(c, "accepted") == none {
    text(fill: muted)[#t("complaint.pending")]
  } else {
    block(width: 100%, inset: (left: 8pt, y: 3pt), stroke: (left: 2pt + (if c.accepted { ok-color } else { bad-color })), above: 6pt, below: 0pt)[
      #strong(t("complaint.response")) #h(6pt) #text(fill: muted)[#if c.accepted { t("complaint.accepted") } else { t("complaint.rejected") }]
      #if get(c, "respondedAt") != none [ #h(6pt) #text(fill: muted, size: 8.5pt)[#when(c.respondedAt)]]
      #if get(c, "responseText") != none { answer-text(c.responseText) }
    ]
  }
}

#let option-state(selected, correct, invalid) = {
  if invalid { text(fill: muted)[#t("quiz.invalid")] }
  else if correct == none { if selected { t("quiz.selected") } else { "" } }
  else if selected and correct { text(fill: ok-color)[#t("quiz.selectedCorrect")] }
  else if selected { text(fill: bad-color)[#t("quiz.selectedWrong")] }
  else if correct { text(fill: ok-color)[#t("quiz.missed")] }
  else { "" }
}

/// A muted label with the markdown of a key next to it, or nothing.
#let labelled(label, key) = {
  let body = markdown(key)
  if body != none { block(above: 6pt, below: 6pt, grid(columns: (auto, 1fr), column-gutter: 5pt, text(fill: muted)[#label:], body)) }
}

#let quiz-meta(a) = {
  text(fill: muted)[#if get(a, "achievedPoints") != none [#score(a.achievedPoints) / ]#num(a.maxPoints) #t("exercise.pointsShort")#if get(a, "scoringType") != none [ · #if get(a, "singleChoice", default: false) { t("quiz.singleChoice") } else { t("quiz.scoring." + a.scoringType) }]]
  if get(a, "invalid", default: false) { block(above: 4pt, below: 2pt, text(fill: bad-color)[#t("quiz.invalidQuestion")]) }
}

/// Whether the request says if the parts of an answer are correct. Before the results are published it does not, and the columns about it are left out.
#let evaluated(parts) = parts.any(p => get(p, "correct") != none or get(p, "invalid", default: false))

#let render-quiz(ex, sub) = {
  if sub.resultState == "MISSING" { block(above: 6pt, strong(t("quiz.missingResult"))) }
  for (i, a) in get(sub, "answers", default: ()).enumerate() {
    let key = "e" + str(ex.exerciseId) + ".q" + str(i)
    block(width: 100%, stroke: 0.5pt + line-color, inset: 8pt, radius: 2pt, above: 8pt, below: 0pt)[
      #block(sticky: true, below: 8pt)[#strong[#(i + 1). #breakable(str-of(a, "questionTitle"))] #h(8pt) #quiz-meta(a)]
      #markdown(key + ".text")
      #labelled(t("quiz.hint"), key + ".hint")
      #if not get(a, "answered", default: false) [#text(fill: muted, style: "italic")[#t("quiz.unanswered")]]
      #if a.kind == "multipleChoice" {
        let options = get(a, "options", default: ())
        let columns = if evaluated(options) { 3 } else { 2 }
        table(columns: (auto, 1fr, auto).slice(0, columns), stroke: (x, y) => (bottom: 0.5pt + line-color), inset: (x: 5pt, y: 3pt), align: (center, left, left).slice(0, columns),
          table.header(..(t("quiz.col.selected"), t("quiz.col.option"), t("quiz.col.result")).slice(0, columns).map(strong)),
          ..options.enumerate().map(((j, o)) => (
            text(font: mono)[#if o.selected { "[x]" } else { "[ ]" }],
            markdown(key + ".o" + str(j)),
            option-state(o.selected, get(o, "correct"), get(o, "invalid", default: false)),
          ).slice(0, columns)).flatten())
      } else if a.kind == "shortAnswer" {
        let spots = get(a, "spots", default: ())
        let columns = if spots.any(s => get(s, "acceptedSolutions", default: ()).len() > 0) { 3 } else { 2 }
        table(columns: (auto, 1fr, 1fr).slice(0, columns), stroke: (x, y) => (bottom: 0.5pt + line-color), inset: (x: 5pt, y: 3pt), align: left,
          table.header(..(t("quiz.col.spot"), t("quiz.col.answer"), t("quiz.col.solutions")).slice(0, columns).map(strong)),
          ..spots.map(s => (
            str(s.spotNumber),
            [#if get(s, "submittedText") != none [#breakable(s.submittedText)] else [#text(fill: muted)[–]] #if get(s, "invalid", default: false) [ #text(fill: muted)[(#t("quiz.invalid"))]] else if get(s, "correct") != none [ #text(fill: if s.correct { ok-color } else { bad-color })[(#if s.correct [#t("quiz.correct")] else [#t("quiz.wrong")])]]],
            get(s, "acceptedSolutions", default: ()).map(breakable).join(" / "),
          ).slice(0, columns)).flatten())
      } else if a.kind == "dragAndDrop" {
        let items = get(a, "dragItems", default: ())
        if key + ".picture" in images { drawing(key + ".picture", t("quiz.pictureAlt") + " " + str-of(a, "questionTitle")) }
        table(columns: (auto, 1fr), stroke: (x, y) => (bottom: 0.5pt + line-color), inset: (x: 5pt, y: 3pt), align: left,
          table.header(..(t("quiz.col.item"), t("quiz.col.text")).map(strong)),
          ..items.map(it => (
            str(it.number),
            (if get(it, "text") != none { breakable(it.text) } else { text(fill: muted)[#t("quiz.pictureItem")] }) + if get(it, "invalid", default: false) { text(fill: muted)[ (#t("quiz.invalid"))] },
          )).flatten())
        v(4pt)
        let locations = get(a, "dropLocations", default: ())
        let columns = if evaluated(locations) { 4 } else { 2 }
        table(columns: if columns == 4 { (auto, auto, auto, 1fr) } else { (auto, 1fr) }, stroke: (x, y) => (bottom: 0.5pt + line-color), inset: (x: 5pt, y: 3pt), align: left,
          table.header(..(t("quiz.col.dropLocation"), t("quiz.col.placed"), t("quiz.col.result"), t("quiz.col.correctItems")).slice(0, columns).map(strong)),
          ..locations.map(d => (
            str(d.number),
            if get(d, "placedItem") != none { t("quiz.item") + " " + str(d.placedItem) } else { text(fill: muted)[–] },
            if get(d, "invalid", default: false) { text(fill: muted)[#t("quiz.invalid")] } else if get(d, "correct") == none { "" } else if d.correct { text(fill: ok-color)[#t("quiz.correct")] } else { text(fill: bad-color)[#t("quiz.wrong")] },
            if get(d, "correct") == none { "" } else if get(d, "correctItems", default: ()).len() == 0 { text(fill: muted)[#t("quiz.staysEmpty")] } else { d.correctItems.map(n => t("quiz.item") + " " + str(n)).join(", ") },
          ).slice(0, columns)).flatten())
      }
      #labelled(t("quiz.explanation"), key + ".explanation")
    ]
  }
}

#for ex in doc.exercises {
  let sub = get(ex, "submission")
  pagebreak(weak: true)
  [#heading(level: 1)[#str(ex.position). #breakable(str-of(ex, "title"))] #exercise-label(ex.position)]
  let facts = (t("exerciseType." + ex.type),)
  if get(ex, "groupTitle") != none { facts.push(breakable(ex.groupTitle)) }
  if get(ex, "difficulty") != none { facts.push(t("difficulty." + ex.difficulty)) }
  facts.push(t("exercise.maxPoints") + ": " + num(get(ex, "maxPoints")) + if get(ex, "bonusPoints", default: 0) > 0 { " (+" + num(ex.bonusPoints) + " " + t("exercise.bonus") + ")" } else { "" })
  text(fill: muted)[#facts.join("  ·  ")]
  if get(ex, "achievedPoints") != none {
    v(2pt)
    strong[#t("exercise.achieved"): #score(ex.achievedPoints) / #num(get(ex, "maxPoints")) (#pct(get(ex, "percentage")))]
    if get(ex, "resultCompletedAt") != none { text(fill: muted)[ · #t("exercise.assessed") #when(ex.resultCompletedAt)] }
  }

  let problem = markdown("e" + str(ex.exerciseId) + ".problem")
  if problem != none {
    heading(level: 2)[#t("exercise.problemStatement")]
    problem
  }

  heading(level: 2)[#t("exercise.answer")]
  if ex.notSubmitted {
    text(fill: muted, style: "italic")[#t("exercise.notSubmitted")]
  } else if sub != none {
    if sub.kind == "text" {
      if get(sub, "segments", default: ()).len() > 0 { answer-segments(sub.segments) } else { answer-text(get(sub, "text", default: "")) }
      omission(get(sub, "truncation"), t("omitted.characters"))
      text(fill: muted, size: 8pt)[#str(sub.wordCount) #t("text.words") · #str(sub.characterCount) #t("text.characters")]
    } else if sub.kind == "fileUpload" {
      key-value((
        (t("file.name"), if get(sub, "fileName") != none { breakable(sub.fileName) } else { "–" }),
        ..if get(sub, "extension") != none { ((t("file.type"), breakable(sub.extension)),) } else { () },
        (t("file.uploaded"), when(get(sub, "uploadedAt"))),
        (t("file.size"), if get(sub, "sizeBytes") != none { str(sub.sizeBytes) + " B" } else { "–" }),
        (t("file.sha256"), if get(sub, "sha256") != none { raw(sub.sha256) } else { "–" }),
      ))
      text(fill: muted, size: 8pt)[#t("file.note")]
    } else if sub.kind == "programming" {
      key-value((
        (t("programming.commit"), if get(sub, "commitHash") != none { raw(sub.commitHash) } else { "–" }),
        ..if get(sub, "repositoryUri") != none { ((t("programming.repository"), breakable(sub.repositoryUri)),) } else { () },
        (t("programming.submitted"), when(get(sub, "submissionDate"))),
        ..if sub.buildFailed { ((t("programming.build"), t("programming.buildFailed")),) } else { () },
        ..if get(sub, "testCaseCount") != none { ((t("programming.tests"), str(get(sub, "passedTestCaseCount", default: 0)) + " / " + str(sub.testCaseCount)),) } else { () },
        ..if get(sub, "codeIssueCount") != none { ((t("programming.codeIssues"), str(sub.codeIssueCount)),) } else { () },
      ))
      text(fill: muted, size: 8pt)[#t("programming.note")]
    } else if sub.kind == "modeling" {
      let key = "e" + str(ex.exerciseId) + ".diagram"
      if key in images {
        drawing(key, t("modeling.diagramAlt") + " " + str-of(ex, "title"))
      } else {
        text(fill: muted)[#t("modeling.diagramUnavailable")]
      }
      key-value((
        ..if get(sub, "diagramType") != none { ((t("modeling.type"), t("diagramType." + sub.diagramType)),) } else { () },
        (t("modeling.sha256"), if get(sub, "modelSha256") != none { raw(sub.modelSha256) } else { "–" }),
      ))
      if get(sub, "outline", default: ()).len() > 0 {
        v(4pt)
        caption(t("modeling.outline"))
        list(..sub.outline.map(line => text(size: 8.5pt, breakable(line))))
        if get(sub, "outlineTruncated", default: false) { text(fill: muted, size: 8pt)[#t("modeling.outlineTruncated")] }
      }
      if get(sub, "explanationText") != none {
        v(4pt)
        caption(t("modeling.explanation"))
        answer-text(sub.explanationText)
        omission(get(sub, "truncation"), t("omitted.characters"))
      }
    } else if sub.kind == "quiz" {
      render-quiz(ex, sub)
    }
  }

  feedback-list(get(ex, "feedback", default: ()), get(ex, "omittedFeedback"))
  complaint-block(get(ex, "complaint"))
}
