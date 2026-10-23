"""Pin both images to a tested commit without expanding deployment secrets."""
import argparse
from pathlib import Path
import re

def render(source: str, repository: str, revision: str) -> str:
    if not re.fullmatch(r"[a-z0-9][a-z0-9_.-]*/[a-z0-9][a-z0-9_.-]*", repository):
        raise ValueError("Expected a lowercase owner/repository")
    if not re.fullmatch(r"[0-9a-f]{40}", revision):
        raise ValueError("Expected a full source commit SHA")
    if source.count("${WARPLUCK_IMAGE_TAG:-latest}") != 2:
        raise ValueError("Expected exactly two application image references")
    return source.replace("ghcr.io/mb8019/devops-", f"ghcr.io/{repository}-").replace(
        "${WARPLUCK_IMAGE_TAG:-latest}", f"sha-{revision}")

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--repository", required=True)
    parser.add_argument("--revision", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    template = Path(__file__).with_name("docker-compose.yml").read_text(encoding="utf-8")
    args.output.write_text(render(template, args.repository, args.revision), encoding="utf-8")
