#!/usr/bin/env python3
"""Build a LocalCI image with a read-only Gradle configuration cache for a stock plain Java exercise."""
import argparse
import re
import shutil
import subprocess
import tempfile
from pathlib import Path

from exercise_images.assembly import EXERCISE_TITLE, Variant, assemble
from exercise_images.images import REPO_ROOT, TEMPLATES_DIR, configured_images
from exercise_images.phases import load_phases


def prepare_context(work: Path, title: str) -> Path:
    variant = Variant("java", "plain_gradle")
    project = work / "project"
    assemble(TEMPLATES_DIR, variant, project, exercise_title=title)
    context = work / "context"
    context.mkdir()
    for name in ("build.gradle", "settings.gradle", "gradlew"):
        shutil.copy2(project / name, context / name)
    shutil.copytree(project / "gradle", context / "gradle")
    phases = load_phases(TEMPLATES_DIR, variant.language, variant.phases_file)
    (context / "grade.sh").write_text("set -e\n" + "\n".join(phase.script for phase in phases) + "\n", encoding="utf-8")
    shutil.copy2(REPO_ROOT / "deployment/docker/gradle-grading/Dockerfile", context)
    return context


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag", required=True, help="Output Docker image tag")
    parser.add_argument("--exercise-title", default=EXERCISE_TITLE, help="Title used when Artemis generated the grading repository")
    args = parser.parse_args()
    if not re.fullmatch(r"[A-Za-z0-9 _-]+", args.exercise_title):
        parser.error("Use letters, digits, spaces, hyphens or underscores for the seed title.")
    with tempfile.TemporaryDirectory() as temp:
        context = prepare_context(Path(temp), args.exercise_title)
        image = configured_images()["java"]["default"]
        subprocess.run(["docker", "build", "--build-arg", f"BASE_IMAGE={image}", "--tag", args.tag, str(context)], check=True)


if __name__ == "__main__":
    main()
