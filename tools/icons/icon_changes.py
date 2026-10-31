#!/usr/bin/env python3
"""build_icons.py로 다시 만든 아이콘이 저장소(HEAD)와 비교해 무엇이 바뀌었는지 본다 (GitHub Actions icons.yml이 쓴다).

- 새 아이콘(id)·이름이 생겼거나 그림이 바뀌었으면 changed=true와 요약을 GITHUB_OUTPUT에 남긴다
- 출처(source)만 바뀌었으면(자료 저장소에 다른 커밋만 생김) 아무것도 넣지 않도록 그 변경을 되돌린다
- 아이콘이 사라졌으면 자료가 깨졌을 수 있어서 넣지 않고 실패한다 (사람이 확인)

    python3 tools/icons/build_icons.py --latest && python3 tools/icons/icon_changes.py
"""
from __future__ import annotations

import json
import os
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
ICONS = "frontend/public/icons"
LABELS = {"genshin": "원신", "starrail": "스타레일", "zzz": "젠레스", "wuwa": "명조", "bluearchive": "블루 아카이브"}


def git(*args: str) -> str:
    return subprocess.run(["git", *args], cwd=ROOT, check=True, capture_output=True, text=True).stdout


def committed_index(game: str) -> dict:
    try:
        return json.loads(git("show", f"HEAD:{ICONS}/{game}/index.json"))
    except subprocess.CalledProcessError:
        return {"ids": [], "names": {}}


def main() -> int:
    parts: list[str] = []
    removed_any = False
    images_changed = False
    for game, label in LABELS.items():
        path = ROOT / ICONS / game / "index.json"
        if not path.exists():
            continue
        new = json.loads(path.read_text(encoding="utf-8"))
        old = committed_index(game)
        added = sorted(set(new["ids"]) - set(old["ids"]), key=int)
        removed = sorted(set(old["ids"]) - set(new["ids"]), key=int)
        renamed = sum(1 for key, value in new["names"].items() if old["names"].get(key) != value)
        # 그림 파일 변경 (새 파일 포함, index.json 제외)
        status = git("status", "--porcelain", "--untracked-files=all", "--", f"{ICONS}/{game}")
        changed_images = [line for line in status.splitlines() if line.endswith(".webp")]
        if removed:
            removed_any = True
            print(f"{game}: 아이콘 {len(removed)}개가 사라졌어요 ({', '.join(removed[:10])}). 자료를 확인해 주세요", file=sys.stderr)
        if changed_images:
            images_changed = True
        if added or renamed or changed_images:
            detail = f"+{len(added)}" if added else "그림·이름 갱신"
            parts.append(f"{label} {detail}")
            print(f"{game}: 새 아이콘 {len(added)} {added[:20]}, 이름 변경 {renamed}, 그림 파일 변경 {len(changed_images)}")
        else:
            print(f"{game}: 바뀐 것 없음")

    if removed_any:
        return 2
    changed = bool(parts) or images_changed
    if not changed:
        # 출처(자료 저장소 커밋)만 바뀐 index.json은 넣지 않는다
        git("checkout", "--", ICONS)
    summary = ", ".join(parts)
    output = os.environ.get("GITHUB_OUTPUT")
    if output:
        with open(output, "a", encoding="utf-8") as file:
            file.write(f"changed={'true' if changed else 'false'}\nsummary={summary}\n")
    print(f"changed={changed} {summary}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
