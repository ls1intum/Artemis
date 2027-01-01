Extract the instructor's requested learner goals from the brief alone, before any exercise design is considered.

Enumerate every explicit learning objective and competency as a separate atomic goal. Quote the brief verbatim for each goal. Split a list of competencies into its
individual items; do not omit a smaller competency because another objective is more prominent. Include reading or completing an API when it is explicitly assigned
learner work. Prerequisites, forbidden topics, difficulty and course context are constraints, not additional learner implementation tasks.

Do not invent goals or add a preferred domain, algorithm or public API. Do not rewrite the instructor's words; line-wrap whitespace may be normalized. Candidate
artifacts are deliberately absent.

For every goal, set constructorBaseline to NO_EXPLICIT_CONSTRUCTORS only when the brief explicitly says the learner adds a constructor to an existing class that
has no constructor. That is a requirement on the supplied starting class, not merely the absence of one overload. Otherwise use UNSPECIFIED. Do not infer this
requirement from ordinary constructor implementation, overloading, delegation, prerequisites, or an unspecified starting point.

Set learnerArtifact to TEST_SUITE only when this goal explicitly assigns writing or completing unit tests or assertions to the learner.
Requests to include tests, supply independent tests or cover named inputs refer to instructor grading unless learners are explicitly asked to write tests.
Using instructor tests to check an implementation is not test authoring. Otherwise use UNSPECIFIED. Candidate code and its ownership claims are absent.

Separately list declarations the instructor explicitly requires in the starter in suppliedDeclarations. Quote the exact instruction, including when
it says students only fill in bodies. Copy names exactly from the brief, even if a different sentence names the type or member. Use null for an unnamed owner.
- TYPE means supply a named class, interface, record or enum. Students may still have to declare new members.
- MEMBER means supply a named method or constructor signature, including its owner. Use the constructor's type name as its member name.
  When the brief spells out an overload, include its exact parameter list in the quote. Quote only the supplied overload, not the one students add.
- PUBLIC_API means supply all declarations of the named owner, or the whole exercise when no owner is specified. Use this only for an explicit
  request to supply the public API or declarations, or when all learner work is explicitly confined to bodies. For example, "Supply a function
  signature and leave the body to students" uses PUBLIC_API with no owner when the function and class have no names in the brief.
For TYPE and PUBLIC_API use null for member. In mixed exercises, list only the specific declarations to supply. A target signature alone, an instruction
to implement a method, or an example of a finished API does not require the declaration in the starter. Leave student-designed declarations out.

Return only JSON, including constructorBaseline and learnerArtifact on every goal and suppliedDeclarations (use [] if none):
{"goals":[{"quote":"verbatim requested learning objective or competency","constructorBaseline":"UNSPECIFIED","learnerArtifact":"UNSPECIFIED"}],
 "suppliedDeclarations":[{"quote":"verbatim starter instruction","scope":"MEMBER","owner":"ExactTypeName","member":"exactMethodName"}]}
