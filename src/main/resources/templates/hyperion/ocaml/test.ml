open OUnit2

let check name evaluate expected =
  name >:: fun _ ->
    try assert_bool "Output mismatch" (evaluate () = expected)
    with Failure message when message = "TODO" -> assert_failure "Not implemented"

let tests = "Exercise" >::: [
(* cases *)
]

(* Keep the standard run.sh probe. Artemis binds a stable name to each task,
   whereas OUnit prefixes the name and class with the position in the suite. *)
let () =
  if Array.length Sys.argv > 1 then begin
    run_test_tt_main ~exit:(Fun.const ()) tests;
    let path = "test-reports/results.xml" in
    let input = open_in path in
    let xml = really_input_string input (in_channel_length input) in
    close_in input;
    let xml = Str.global_replace (Str.regexp "classname='Exercise:[0-9]+:test_[A-Za-z0-9_]+'") "classname='Exercise'" xml in
    let xml = Str.global_replace (Str.regexp "name='Exercise:[0-9]+:test_") "name='test_" xml in
    let output = open_out path in
    output_string output xml;
    close_out output
  end
