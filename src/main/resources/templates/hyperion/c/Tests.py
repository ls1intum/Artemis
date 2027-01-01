"""GCC exercise tests. Edit cases.json to adjust inputs and expected output."""

import json
from pathlib import Path
import resource
import subprocess
import tempfile
import xml.etree.ElementTree as ET


def limit_output():
    resource.setrlimit(resource.RLIMIT_FSIZE, (65536, 65536))


def check(example):
    with tempfile.TemporaryFile() as output:
        try:
            result = subprocess.run(
                ["./main.out"], cwd="../assignment", input=example["input"].encode("utf-8"),
                stdout=output, stderr=subprocess.DEVNULL, timeout=1, preexec_fn=limit_output,
            )
        except subprocess.TimeoutExpired:
            return "Program timed out"
        if result.returncode:
            return f"Program exited with code {result.returncode}"
        output.seek(0)
        actual = output.read().decode("utf-8", errors="replace").rstrip()
        expected = example["expected"].rstrip()
        if actual != expected:
            return f"Output mismatch for {example['input'][:200]!r}. Expected {expected[:200]!r}, got {actual[:200]!r}"
    return None


def main():
    examples = json.loads(Path("cases.json").read_text(encoding="utf-8"))
    compilation = subprocess.run(["gcc", "-std=c11", "-Wall", "-Wextra", "../assignment/main.c",
                                  "testUtils/c/shadow_exec.c", "-o", "../assignment/main.out"])
    if compilation.returncode:
        return 2
    suite = ET.Element("testsuite", name="CProgram", tests=str(len(examples)))
    failures = 0
    for example in examples:
        case = ET.SubElement(suite, "testcase", classname="CProgram", name=example["name"])
        message = check(example)
        if message:
            failures += 1
            ET.SubElement(case, "failure", message=message).text = message
    suite.set("failures", str(failures))
    ET.ElementTree(suite).write("../test-reports/results.xml", encoding="utf-8", xml_declaration=True)
    return int(failures > 0)


if __name__ == "__main__":
    raise SystemExit(main())
