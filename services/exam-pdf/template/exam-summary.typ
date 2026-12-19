// The exam summary of one student exam.
//
// This template reads one file, data.json (the render request), and prints it. It has no text of its own: every label comes
// from `labels`, every date is already local, and nothing a student or an instructor wrote is ever evaluated as markup or code.
// Strings are inserted as values (`#x` of a string is text, not markup), and `eval`, `read` and `image` of a path are not used.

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

/// A string that may be longer than a line gets break opportunities. Typst cannot break a word without a space and would clip it.
#let breakable(s) = s.replace(regex("[^\s\u{200B}]{30}"), m => m.text + "\u{200B}")

#let is-de = meta.language == "de"

#let num(x) = {
  if x == none { return "–" }
  let s = str(calc.round(x, digits: 2))
  if is-de { s.replace(".", ",") } else { s }
}

#let pct(x) = if x == none { "–" } else { num(x) + " %" }

#let points(x) = if x == none { "–" } else { num(x) }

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

#let key-value(rows) = {
  let cells = ()
  for (k, v) in rows {
    cells.push(text(fill: muted)[#k])
    cells.push(v)
  }
  grid(columns: (auto, 1fr), column-gutter: 10pt, row-gutter: 5pt, ..cells)
}

// ---------------------------------------------------------------------------------------------------------------------------
// Markdown trees

/// One inline node. Formulas and code are printed as the source they were written as.
#let render-inline(n) = {
  let k = n.type
  if k == "text" { breakable(n.text) }
  else if k == "code" { text(font: mono, size: 0.92em, fill: luma(40), raw(breakable(n.text))) }
  else if k == "emphasis" { emph(get(n, "content", default: ()).map(render-inline).join()) }
  else if k == "strong" { strong(get(n, "content", default: ()).map(render-inline).join()) }
  else if k == "strikethrough" { strike(get(n, "content", default: ()).map(render-inline).join()) }
  else if k == "link" {
    get(n, "content", default: ()).map(render-inline).join()
    if get(n, "destination") != none { text(fill: muted, size: 0.9em)[ (#breakable(n.destination))] }
  }
  else if k == "image" { text(fill: muted)[\[#t("md.image")#if get(n, "alt") != none [: #breakable(n.alt)]\]] }
  else if k == "formula" { text(font: mono, size: 0.92em, fill: luma(40), raw((if n.display { "$$" } else { "$" }) + breakable(n.source) + (if n.display { "$$" } else { "$" }))) }
  else if k == "break" { linebreak() }
  else { none }
}

#let render-inlines(nodes) = nodes.map(render-inline).join()

#let render-code(b) = {
  let lines = get(b, "lines", default: ())
  block(width: 100%, fill: panel, stroke: 0.5pt + line-color, inset: 6pt, radius: 2pt, above: 8pt, below: 8pt, breakable: true)[
    #set text(font: mono, size: 8pt)
    #set par(leading: 0.45em, spacing: 0.45em)
    #for l in lines {
      grid(columns: (9pt, 1fr),
        text(fill: muted)[#if get(l, "continuation", default: false) [»]],
        raw(if l.text == "" { " " } else { l.text }))
    }
    #if get(b, "omittedLines", default: 0) > 0 {
      text(font: sans, fill: muted, style: "italic")[#t("md.omittedLines").replace("{0}", str(b.omittedLines))]
    }
  ]
}

/// One block node. Headings are all level 3, whatever the author wrote, so that the outline of the document stays valid; their size shows the author's level.
#let render-block(b) = {
  let k = b.type
  if k == "paragraph" { par(render-inlines(b.content)) }
  else if k == "heading" {
    let sizes = (1.35em, 1.2em, 1.1em, 1.0em, 0.95em, 0.9em)
    block(above: 1em, below: 0.6em, sticky: true)[
      #heading(level: 3, outlined: false, text(size: sizes.at(b.level - 1), render-inlines(b.content)))
    ]
  }
  else if k == "code" { render-code(b) }
  else if k == "quote" {
    block(inset: (left: 10pt), stroke: (left: 2pt + line-color), above: 8pt, below: 8pt)[
      #get(b, "content", default: ()).map(render-block).join()
    ]
  }
  else if k == "list" {
    let items = get(b, "items", default: ()).map(item => item.map(render-block).join())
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
        let content = render-inlines(get(c, "content", default: ()))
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
  if tree != none { get(tree, "blocks", default: ()).map(render-block).join() }
}

// ---------------------------------------------------------------------------------------------------------------------------
// Document

#set document(title: t("title") + ": " + doc.exam.title, author: doc.student.name + " (" + doc.student.login + ")", keywords: (doc.exam.title,))
#set text(font: sans, size: 9.5pt, lang: meta.language, fallback: true)
#set par(justify: false, leading: 0.62em, spacing: 0.9em)
#set page(
  paper: "a4",
  margin: (x: 18mm, top: 26mm, bottom: 24mm),
  header: context {
    set text(size: 8pt, fill: muted)
    grid(columns: (1fr, auto), breakable(doc.exam.title + " · " + doc.student.name + " (" + doc.student.login + ")"), t("profile." + meta.viewProfile) + " · " + t("header.exam") + " " + str(doc.exam.examId) + " · " + t("header.studentExam") + " " + str(doc.student.studentExamId))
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
#show heading.where(level: 1): set text(size: 14pt)
#show heading.where(level: 1): set block(above: 1.6em, below: 0.8em)
#show heading.where(level: 2): set text(size: 11pt)
#show heading.where(level: 2): set block(above: 1.2em, below: 0.6em)
#show heading.where(level: 3): set text(size: 10pt)
#show table: set table(inset: 5pt)
#show link: set text(fill: accent)

#title[#t("title")]

#text(size: 13pt, weight: "semibold")[#breakable(doc.exam.title)]

#v(2pt)
#key-value((
  (t("exam.course"), breakable(doc.exam.courseTitle)),
  ..if get(doc.exam, "moduleNumber") != none { ((t("exam.module"), breakable(doc.exam.moduleNumber)),) } else { () },
  ..if get(doc.exam, "examiner") != none { ((t("exam.examiner"), breakable(doc.exam.examiner)),) } else { () },
  (t("exam.mode"), t("examMode." + doc.exam.examMode)),
  (t("exam.start"), when(get(doc.exam, "startDate"))),
  (t("exam.end"), when(get(doc.exam, "endDate"))),
))

#v(6pt)
#line(length: 100%, stroke: 0.5pt + line-color)
#v(2pt)

#key-value((
  (t("student.name"), breakable(doc.student.name)),
  (t("student.login"), breakable(doc.student.login)),
  ..if get(doc.student, "registrationNumber") != none { ((t("student.registrationNumber"), breakable(doc.student.registrationNumber)),) } else { () },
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

#let result = get(doc, "result")
#if result != none {
  heading(level: 1)[#t("result.title")]
  let summary = ()
  summary.push((t("result.points"), points(get(result, "achievedPoints")) + " / " + points(get(result, "maxPoints"))))
  summary.push((t("result.score"), pct(get(result, "achievedScore"))))
  if get(result, "grade") != none { summary.push((t("result.grade"), strong(breakable(result.grade)))) }
  if get(result, "passed") != none { summary.push((t("result.passed"), if result.passed { t("result.passedYes") } else { t("result.passedNo") })) }
  if get(result, "gradeBeforeBonus") != none { summary.push((t("result.gradeBeforeBonus"), breakable(result.gradeBeforeBonus))) }
  key-value(summary)

  let bonus = get(result, "bonus")
  if bonus != none {
    v(4pt)
    key-value((
      (t("result.bonusSource"), breakable(get(bonus, "bonusFromTitle", default: "–"))),
      (t("result.bonusGrade"), breakable(get(bonus, "bonusGrade", default: "–"))),
      (t("result.finalPoints"), points(get(bonus, "finalPoints"))),
      (t("result.finalGrade"), breakable(get(bonus, "finalGrade", default: "–"))),
    ))
  }

  heading(level: 2)[#t("result.exercises")]
  let rows = get(result, "exercises", default: ())
  table(columns: (auto, 1fr, auto, auto, auto), align: (right, left, left, right, right), stroke: (x, y) => (bottom: 0.5pt + line-color), inset: (x: 5pt, y: 4pt),
    table.header(..(t("result.col.number"), t("result.col.title"), t("result.col.type"), t("result.col.points"), t("result.col.percentage")).map(strong)),
    ..rows.map(r => (
      str(r.position),
      breakable(r.title) + if r.included != "INCLUDED_COMPLETELY" { text(fill: muted, size: 0.9em)[ (#t("included." + r.included))] },
      t("exerciseType." + r.type),
      points(get(r, "achievedPoints")) + " / " + points(get(r, "maxPoints")),
      pct(get(r, "percentage")),
    )).flatten())

  let gradeKey = get(result, "gradeKey", default: ())
  if gradeKey.len() > 0 {
    heading(level: 2)[#t("result.gradeKey")]
    table(columns: (1fr, auto, auto), align: (left, right, left), stroke: (x, y) => (bottom: 0.5pt + line-color), inset: (x: 5pt, y: 4pt),
      table.header(..(t("gradeKey.col.grade"), t("gradeKey.col.range"), t("gradeKey.col.passing")).map(strong)),
      ..gradeKey.map(g => (
        if g.achieved { strong(breakable(g.gradeName) + " (" + t("gradeKey.yours") + ")") } else { breakable(g.gradeName) },
        num(g.lowerBound) + " % " + (if g.lowerInclusive { "≤" } else { "<" }) + " … " + (if g.upperInclusive { "≤" } else { "<" }) + " " + num(g.upperBound) + " %",
        if g.passing { t("gradeKey.passing") } else { t("gradeKey.failing") },
      )).flatten())
  }
}

// Exercises

#let feedback-list(items) = {
  if items.len() > 0 {
    heading(level: 2)[#t("exercise.feedback")]
    for f in items {
      block(width: 100%, inset: (left: 8pt, y: 3pt), stroke: (left: 2pt + (if get(f, "positive", default: none) == true { ok-color } else if get(f, "positive", default: none) == false { bad-color } else { line-color })), above: 6pt, below: 0pt, breakable: false)[
        #if get(f, "text") != none [#strong(breakable(f.text))]
        #if get(f, "credits") != none [#h(6pt) #text(fill: muted)[#points(f.credits) #t("exercise.pointsShort")]]
        #if get(f, "reference") != none [#h(6pt) #text(fill: muted, size: 0.9em)[(#breakable(f.reference))]]
        #if get(f, "detailText") != none [#linebreak()#breakable(f.detailText)]
      ]
    }
  }
}

/// A drawing, at its own size but not wider than the text and not taller than a page, with the alternative text that PDF/UA requires.
#let diagram(svg, alt) = layout(size => {
  let drawing = image(bytes(svg), format: "svg", alt: alt)
  let natural = measure(drawing)
  let scale = calc.min(1, size.width / natural.width, 20cm / natural.height)
  block(width: 100%, breakable: false, stroke: 0.5pt + line-color, inset: 6pt, radius: 2pt, align(center, image(bytes(svg), format: "svg", alt: alt, width: natural.width * scale)))
})

#let answer-text(s) = {
  block(width: 100%, fill: panel, stroke: 0.5pt + line-color, inset: 8pt, radius: 2pt, breakable: true)[
    #set par(spacing: 0.5em, leading: 0.55em)
    #for (i, l) in s.split("\n").enumerate() {
      if i > 0 { linebreak() }
      breakable(l)
    }
  ]
}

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

#let option-state(selected, correct) = {
  if correct == none { if selected { t("quiz.selected") } else { "" } }
  else if selected and correct { text(fill: ok-color)[#t("quiz.selectedCorrect")] }
  else if selected { text(fill: bad-color)[#t("quiz.selectedWrong")] }
  else if correct { text(fill: ok-color)[#t("quiz.missed")] }
  else { "" }
}

#let quiz-meta(a, key) = {
  text(fill: muted)[#points(get(a, "achievedPoints")) / #points(a.maxPoints) #t("exercise.pointsShort")]
  let hint = markdown(key + ".hint")
  if hint != none { block(above: 4pt, below: 2pt)[#text(fill: muted)[#t("quiz.hint"): ] #hint] }
}

#let render-quiz(ex, sub) = {
  for (i, a) in get(sub, "answers", default: ()).enumerate() {
    let key = "e" + str(ex.exerciseId) + ".q" + str(i)
    block(width: 100%, stroke: 0.5pt + line-color, inset: 8pt, radius: 2pt, above: 8pt, below: 0pt, breakable: false)[
      #strong[#(i + 1). #breakable(a.questionTitle)] #h(8pt) #quiz-meta(a, key)
      #v(3pt)
      #markdown(key + ".text")
      #if not get(a, "answered", default: false) [#text(fill: muted, style: "italic")[#t("quiz.unanswered")]]
      #if a.kind == "multipleChoice" {
        table(columns: (auto, 1fr, auto), stroke: (x, y) => (bottom: 0.5pt + line-color), inset: (x: 5pt, y: 3pt), align: (center, left, left),
          table.header(..(t("quiz.col.selected"), t("quiz.col.option"), t("quiz.col.result")).map(strong)),
          ..get(a, "options", default: ()).enumerate().map(((j, o)) => (
            text(font: mono)[#if o.selected { "[x]" } else { "[ ]" }],
            markdown(key + ".o" + str(j)),
            option-state(o.selected, get(o, "correct")),
          )).flatten())
      } else if a.kind == "shortAnswer" {
        table(columns: (auto, 1fr, 1fr), stroke: (x, y) => (bottom: 0.5pt + line-color), inset: (x: 5pt, y: 3pt), align: left,
          table.header(..(t("quiz.col.spot"), t("quiz.col.answer"), t("quiz.col.solutions")).map(strong)),
          ..get(a, "spots", default: ()).map(s => (
            str(s.spotNumber),
            [#if get(s, "submittedText") != none [#breakable(s.submittedText)] else [#text(fill: muted)[–]] #if get(s, "correct") != none [ #text(fill: if s.correct { ok-color } else { bad-color })[(#if s.correct [#t("quiz.correct")] else [#t("quiz.wrong")])]]],
            get(s, "acceptedSolutions", default: ()).map(breakable).join(" / "),
          )).flatten())
      } else if a.kind == "dragAndDrop" {
        let items = get(a, "dragItems", default: ())
        table(columns: (auto, 1fr), stroke: (x, y) => (bottom: 0.5pt + line-color), inset: (x: 5pt, y: 3pt), align: left,
          table.header(..(t("quiz.col.item"), t("quiz.col.text")).map(strong)),
          ..items.map(it => (str(it.number), if get(it, "text") != none { breakable(it.text) } else { text(fill: muted)[#t("quiz.pictureItem")] })).flatten())
        v(4pt)
        table(columns: (auto, auto, auto), stroke: (x, y) => (bottom: 0.5pt + line-color), inset: (x: 5pt, y: 3pt), align: left,
          table.header(..(t("quiz.col.dropLocation"), t("quiz.col.placed"), t("quiz.col.result")).map(strong)),
          ..get(a, "dropLocations", default: ()).map(d => (
            str(d.number),
            if get(d, "placedItem") != none { t("quiz.item") + " " + str(d.placedItem) } else { text(fill: muted)[–] },
            if get(d, "correct") == none { "" } else if d.correct { text(fill: ok-color)[#t("quiz.correct")] } else { text(fill: bad-color)[#t("quiz.wrong") #if get(d, "correctItem") != none [(#t("quiz.item") #d.correctItem)]] },
          )).flatten())
      }
      #if get(a, "explanation") != none [
        #v(4pt)
        #text(fill: muted)[#t("quiz.explanation"):] #markdown(key + ".explanation")
      ]
    ]
  }
}

#pagebreak(weak: true)

#for ex in doc.exercises {
  let sub = get(ex, "submission")
  heading(level: 1)[#str(ex.position). #breakable(ex.title)]
  let facts = (t("exerciseType." + ex.type),)
  if get(ex, "groupTitle") != none { facts.push(breakable(ex.groupTitle)) }
  if get(ex, "difficulty") != none { facts.push(t("difficulty." + ex.difficulty)) }
  facts.push(t("exercise.maxPoints") + ": " + points(get(ex, "maxPoints")) + if get(ex, "bonusPoints", default: 0) > 0 { " (+" + points(ex.bonusPoints) + " " + t("exercise.bonus") + ")" } else { "" })
  text(fill: muted)[#facts.join("  ·  ")]
  if get(ex, "achievedPoints") != none {
    v(2pt)
    strong[#t("exercise.achieved"): #points(ex.achievedPoints) / #points(get(ex, "maxPoints")) (#pct(get(ex, "percentage")))]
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
      answer-text(get(sub, "text", default: ""))
      text(fill: muted, size: 8pt)[#str(sub.wordCount) #t("text.words") · #str(sub.characterCount) #t("text.characters")]
    } else if sub.kind == "fileUpload" {
      key-value((
        (t("file.name"), if get(sub, "fileName") != none { breakable(sub.fileName) } else { "–" }),
        (t("file.size"), if get(sub, "sizeBytes") != none { str(sub.sizeBytes) + " B" } else { "–" }),
        (t("file.sha256"), if get(sub, "sha256") != none { raw(sub.sha256) } else { "–" }),
      ))
      text(fill: muted, size: 8pt)[#t("file.note")]
    } else if sub.kind == "programming" {
      key-value((
        (t("programming.commit"), if get(sub, "commitHash") != none { raw(sub.commitHash) } else { "–" }),
        (t("programming.submitted"), when(get(sub, "submissionDate"))),
        (t("programming.build"), if sub.buildFailed { t("programming.buildFailed") } else { t("programming.buildOk") }),
        ..if get(sub, "testCaseCount") != none { ((t("programming.tests"), str(get(sub, "passedTestCaseCount", default: 0)) + " / " + str(sub.testCaseCount)),) } else { () },
        ..if get(sub, "codeIssueCount") != none { ((t("programming.codeIssues"), str(sub.codeIssueCount)),) } else { () },
      ))
      text(fill: muted, size: 8pt)[#t("programming.note")]
    } else if sub.kind == "modeling" {
      let drawing = images.at("e" + str(ex.exerciseId) + ".diagram", default: none)
      if drawing != none {
        diagram(drawing, t("modeling.diagramAlt") + " " + ex.title)
      } else {
        text(fill: muted)[#t("modeling.diagramUnavailable")]
      }
      key-value((
        (t("modeling.sha256"), if get(sub, "modelSha256") != none { raw(sub.modelSha256) } else { "–" }),
      ))
      if get(sub, "outline", default: ()).len() > 0 {
        v(4pt)
        text(fill: muted)[#t("modeling.outline")]
        list(..sub.outline.map(line => text(size: 8.5pt, breakable(line))))
        if get(sub, "outlineTruncated", default: false) { text(fill: muted, size: 8pt)[#t("modeling.outlineTruncated")] }
      }
      if get(sub, "explanationText") != none {
        v(4pt)
        text(fill: muted)[#t("modeling.explanation")]
        answer-text(sub.explanationText)
      }
    } else if sub.kind == "quiz" {
      render-quiz(ex, sub)
    }
  }

  feedback-list(get(ex, "feedback", default: ()))
  complaint-block(get(ex, "complaint"))
}
