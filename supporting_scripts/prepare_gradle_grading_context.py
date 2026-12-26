#!/usr/bin/env python3
"""Export the public LocalCI build inputs used by artemis-maven-docker to prepare the Gradle grading image."""
import argparse
import shutil
import tempfile
from pathlib import Path

from exercise_images.assembly import Variant, assemble
from exercise_images.images import TEMPLATES_DIR
from exercise_images.phases import load_phases


REPOSILITE = "https://reposilite.aet.cit.tum.de/releases"


def prepare_context(context: Path) -> None:
    variant = Variant("java", "plain_gradle")
    context.mkdir()
    with tempfile.TemporaryDirectory() as temp:
        project = Path(temp) / "project"
        assemble(TEMPLATES_DIR, variant, project, mirror_url=REPOSILITE)
        for name in ("build.gradle", "settings.gradle", "gradlew"):
            shutil.copy2(project / name, context / name)
        shutil.copytree(project / "gradle", context / "gradle")
    phases = load_phases(TEMPLATES_DIR, variant.language, variant.phases_file)
    (context / "grade.sh").write_text("set -e\n" + "\n".join(phase.script for phase in phases) + "\n", encoding="utf-8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, help="New directory for the Docker build context")
    prepare_context(parser.parse_args().output)
