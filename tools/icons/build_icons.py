#!/usr/bin/env python3
"""워프 기록에 쓰는 캐릭터·무기 아이콘을 만든다.

genshin-optimizer 저장소(MIT, 게임 이미지 저작권은 HoYoverse)에서 원신·붕괴: 스타레일·젠레스 존 제로의
아이콘과 item_id·이름 매핑을 받아서, 작은 webp와 게임별 index.json으로 바꿔 frontend/public/icons/ 아래에 둔다.
붕괴: 스타레일은 genshin-optimizer 자료가 3.2(미미)에서 멈춰 있어서, 그 뒤에 나온 캐릭터·광추는 StarRailRes
(코드는 AGPL-3.0, 게임 이미지 저작권은 HoYoverse)의 아이콘과 이름으로 채운다.

명조는 쿠로 게임즈 게임이라 따로 모은다. 그림은 wuthering-waves-assets(영어 이름 파일), 공명자·무기 번호와 등급은
WutheringWaves_Data(3.7), 한국어·영어 이름은 WutheringData(3.1까지)에서 가져온다 (게임 이미지 저작권은 Kuro Games).

블루 아카이브(미래시의 학생 그림)는 SchaleDB 사이트의 한국어 학생 목록과 학생 목록 그림(collection)을 받는다
(SchaleDB 코드는 MIT, 게임 이미지 저작권은 NEXON Games·Yostar). SchaleDB GitHub 저장소는 2024년에 멈춰서 사이트에서 받는다.

    python3 tools/icons/build_icons.py            # 저장소들을 임시 폴더에 받아서 만든다
    python3 tools/icons/build_icons.py --source DIR --starrail-source DIR  # 이미 받아 둔 저장소를 쓴다
    python3 tools/icons/build_icons.py --games wuwa  # 명조만 다시 만든다
    python3 tools/icons/build_icons.py --games bluearchive  # 블루 아카이브만 다시 만든다 (새 학생이 나오면)
    python3 tools/icons/build_icons.py --latest  # 적어 둔 커밋 대신 각 저장소의 최신 커밋으로 만든다

필요한 것: git, Pillow(webp 지원). 새 캐릭터가 나오면 --latest로 다시 실행하거나, SOURCE_COMMIT·STARRAIL_EXTRA_COMMIT·
WUWA_*_COMMIT을 최신 커밋으로 바꾸고 다시 실행하면 된다. GitHub Actions(.github/workflows/icons.yml)가 화·목요일마다
--latest로 다시 만들어서, 새 아이콘이 생겼을 때만 main에 넣는다.
"""
from __future__ import annotations

import argparse
import json
import subprocess
import sys
import tempfile
import time
import unicodedata
import urllib.error
import urllib.request
from pathlib import Path

from PIL import Image

SOURCE_REPO = "https://github.com/frzyc/genshin-optimizer"
SOURCE_COMMIT = "cbee3af79d465735736cfbfbeaa6a9f89bea46dd"
SIZE = 128
QUALITY = 82
OUT = Path(__file__).resolve().parents[2] / "frontend" / "public" / "icons"

SPARSE = [
    "/libs/gi/dm/src/dm/character/AvatarExcelConfigData_idmap_gen.json",
    "/libs/gi/dm/src/dm/weapon/WeaponExcelConfigData_idmap_gen.json",
    "/libs/sr/dm/src/dm/character/AvatarConfig_idmap_gen.json",
    "/libs/sr/dm/src/dm/lightCone/EquipmentConfig_idmap_gen.json",
    "/libs/zzz/dm/src/dm/character/characterIdMap.json",
    "/libs/zzz/dm/src/dm/wengine/wengineIdMap.json",
    "/libs/*/dm-localization/assets/locales/ko/charNames_gen.json",
    "/libs/*/dm-localization/assets/locales/en/charNames_gen.json",
    "/libs/gi/dm-localization/assets/locales/*/weaponNames_gen.json",
    "/libs/sr/dm-localization/assets/locales/*/lightConeNames_gen.json",
    "/libs/zzz/dm-localization/assets/locales/en/wengineNames_gen.json",
    "/libs/gi/assets/src/gen/chars/*/UI_AvatarIcon_*.png",
    "!/libs/gi/assets/src/gen/chars/*/UI_AvatarIcon_Side_*.png",
    "/libs/gi/assets/src/gen/weapons/*/UI_EquipIcon_*.png",
    "!/libs/gi/assets/src/gen/weapons/*/UI_EquipIcon_*_Awaken.png",
    "/libs/sr/assets/src/gen/chars/*/icon.png",
    "/libs/sr/assets/src/gen/lightCones/*/icon.png",
    "/libs/zzz/assets/src/gen/chars/*/circle.png",
    "/libs/zzz/assets/src/gen/wengines/*/icon.png",
]

# 매핑 파일과 이름·이미지 폴더의 키가 다른 것
KEY_ALIASES = {"starrail": {"TopazNumby": "TopazAndNumby"}}

# genshin-optimizer에 없는 붕괴: 스타레일 캐릭터·광추를 채우는 저장소 (id가 같은 것은 genshin-optimizer 것을 쓴다)
STARRAIL_EXTRA_REPO = "https://github.com/Mar-7th/StarRailRes"
STARRAIL_EXTRA_COMMIT = "dbe8cdfcfb0bf657b9fe1cf92d5537f118ccb487"
STARRAIL_EXTRA_SPARSE = [
    "/index_new/kr/characters.json",
    "/index_new/en/characters.json",
    "/index_new/kr/light_cones.json",
    "/index_new/en/light_cones.json",
    "/icon/character/*.png",
    "/icon/light_cone/*.png",
]


# 명조
WUWA_DATA_REPO = "https://github.com/Arikatsu/WutheringWaves_Data"
WUWA_DATA_COMMIT = "9218d612ad815e398e064e577e42aaf878899968"
WUWA_DATA_SPARSE = ["/BinData/role/roleinfo.json", "/BinData/weapon/weaponconf.json"]
WUWA_TEXT_REPO = "https://github.com/Dimbreath/WutheringData"
WUWA_TEXT_COMMIT = "e9234ffe094b2d944d16b222d31102e8ab32d954"
WUWA_TEXT_SPARSE = ["/TextMap/ko/MultiText.json", "/TextMap/en/MultiText.json"]
WUWA_IMAGE_REPO = "https://github.com/ryanbenson/wuthering-waves-assets"
WUWA_IMAGE_COMMIT = "e69260313edc04ca9b8ca1d52fec1bb485c6c1b1"
WUWA_IMAGE_SPARSE = ["/images/*.png", "/images/weapons/*.png"]
# 이름표(WutheringData)가 3.1에서 멈춰 있어서, 그 뒤에 나온 공명자는 게임 데이터의 그림 파일 이름
# (예: T_IconRole_Pile_Xigelika_UI → Sigrika, Feixue(绯雪) → Hiyuki)으로 찾은 영어 이름을 적어 둔다.
# 3.2 이후 5성 무기 12개는 이름을 확실히 알 수 없어서 넣지 않는다 (화면에서는 글자 아이콘)
WUWA_NEW_ROLES = {
    "1108": "Hiyuki", "1109": "Lucilla", "1110": "Suisui", "1211": "Denia", "1212": "Jingran", "1308": "Rebecca",
    "1311": "Hsin", "1312": "Suoming", "1412": "Sigrika", "1413": "Qingxiao", "1511": "Lucy", "1610": "Yangyang Xuanling",
}


def normalize(name: str) -> str:
    """대소문자·띄어쓰기·문장부호를 무시하고 비교한다. 프론트엔드 icons.ts의 normalizeName과 같아야 한다."""
    text = unicodedata.normalize("NFKC", name).lower()
    return "".join(ch for ch in text if unicodedata.category(ch)[0] in "LN")


# --latest면 적어 둔 커밋 대신 각 저장소의 지금 HEAD를 쓴다 (한 번 실행하는 동안은 같은 커밋)
LATEST = False
_heads: dict[str, str] = {}


def commit_of(repo: str, pinned: str) -> str:
    if not LATEST:
        return pinned
    if repo not in _heads:
        output = subprocess.run(["git", "ls-remote", repo, "HEAD"], check=True, capture_output=True, text=True).stdout.split()
        if not output or len(output[0]) != 40:
            raise SystemExit(f"{repo}: HEAD 커밋을 알 수 없어요")
        _heads[repo] = output[0]
    return _heads[repo]


def checkout(repo: str, commit: str, sparse: list[str], target: Path) -> None:
    subprocess.run(["git", "clone", "--filter=blob:none", "--no-checkout", repo, str(target)], check=True)
    subprocess.run(["git", "-C", str(target), "sparse-checkout", "set", "--no-cone", *sparse], check=True)
    subprocess.run(["git", "-C", str(target), "-c", "advice.detachedHead=false", "checkout", commit], check=True)


def load(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8")) if path.exists() else {}


def image_of(folder: Path, pattern: str, exclude: str | None = None) -> Path | None:
    if not folder.is_dir():
        return None
    found = sorted(p for p in folder.glob(pattern) if not (exclude and exclude in p.name))
    return found[0] if found else None


def collect(source: Path) -> dict[str, list[dict]]:
    libs = source / "libs"

    def names(game: str, file: str, lang: str) -> dict:
        return load(libs / game / "dm-localization" / "assets" / "locales" / lang / file)

    games = {
        "genshin": [
            ("gi/dm/src/dm/character/AvatarExcelConfigData_idmap_gen.json", "gi", "charNames_gen.json",
             lambda key: image_of(libs / "gi/assets/src/gen/chars" / key, "UI_AvatarIcon_*.png", "_Side_")),
            ("gi/dm/src/dm/weapon/WeaponExcelConfigData_idmap_gen.json", "gi", "weaponNames_gen.json",
             lambda key: image_of(libs / "gi/assets/src/gen/weapons" / key, "UI_EquipIcon_*.png", "_Awaken")),
        ],
        "starrail": [
            ("sr/dm/src/dm/character/AvatarConfig_idmap_gen.json", "sr", "charNames_gen.json",
             lambda key: image_of(libs / "sr/assets/src/gen/chars" / key, "icon.png")),
            ("sr/dm/src/dm/lightCone/EquipmentConfig_idmap_gen.json", "sr", "lightConeNames_gen.json",
             lambda key: image_of(libs / "sr/assets/src/gen/lightCones" / key, "icon.png")),
        ],
        "zzz": [
            ("zzz/dm/src/dm/character/characterIdMap.json", "zzz", "charNames_gen.json",
             lambda key: image_of(libs / "zzz/assets/src/gen/chars" / key, "circle.png")),
            ("zzz/dm/src/dm/wengine/wengineIdMap.json", "zzz", "wengineNames_gen.json",
             lambda key: image_of(libs / "zzz/assets/src/gen/wengines" / key, "icon.png")),
        ],
    }

    result: dict[str, list[dict]] = {}
    for game, groups in games.items():
        items = []
        for idmap, lib, names_file, image in groups:
            ko = names(lib, names_file, "ko")
            en = names(lib, names_file, "en")
            for item_id, raw_key in load(libs / idmap).items():
                key = KEY_ALIASES.get(game, {}).get(raw_key, raw_key)
                # 이름이 없는 키는 시험용·체험용 캐릭터라 뽑기에서 나오지 않는다
                if not key or (key not in ko and key not in en):
                    continue
                path = image(key)
                if path is None:
                    continue
                items.append({
                    "id": item_id,
                    "names": [n for n in (ko.get(key), en.get(key)) if n],
                    "image": path,
                })
        result[game] = items
    return result


def collect_starrail_extra(source: Path, known: set[str]) -> list[dict]:
    """genshin-optimizer에 없는 스타레일 캐릭터·광추. 개척자({NICKNAME})는 뽑기에서 나오지 않아서 뺀다"""
    items = []
    for file, folder in (("characters.json", "character"), ("light_cones.json", "light_cone")):
        ko = load(source / "index_new" / "kr" / file)
        en = load(source / "index_new" / "en" / file)
        for item_id, info in ko.items():
            name = info.get("name") or ""
            if item_id in known or not name or "{NICKNAME}" in name:
                continue
            path = source / "icon" / folder / f"{item_id}.png"
            if not path.exists():
                continue
            items.append({
                "id": item_id,
                "names": [n for n in (name, en.get(item_id, {}).get("name")) if n],
                "image": path,
            })
    return items


def collect_wuwa(data: Path, text: Path, images: Path) -> list[dict]:
    """명조 공명자(4·5성)와 무기(3·4·5성). 방랑자는 뽑기에서 나오지 않아서 뺀다"""
    ko = load(text / "TextMap" / "ko" / "MultiText.json")
    en = load(text / "TextMap" / "en" / "MultiText.json")
    files = {normalize(p.stem): p for p in (images / "images").glob("*.png")}
    weapon_files = {normalize(p.stem): p for p in (images / "images" / "weapons").glob("*.png")}
    roles = json.loads((data / "BinData" / "role" / "roleinfo.json").read_text(encoding="utf-8"))
    weapons = json.loads((data / "BinData" / "weapon" / "weaponconf.json").read_text(encoding="utf-8"))
    items = []
    for role in roles:
        item_id = str(role["Id"])
        if role.get("IsTrial") or role.get("RoleType") != 1 or role.get("QualityId") not in (4, 5):
            continue
        english = en.get(role["Name"]) or WUWA_NEW_ROLES.get(item_id)
        korean = ko.get(role["Name"])
        if not english or english.startswith("Rover") or (korean or "").startswith("방랑자"):
            continue
        path = files.get(normalize(english))
        if path:
            items.append({"id": item_id, "names": [n for n in (korean, english) if n], "image": path})
    for weapon in weapons:
        item_id = str(weapon["ItemId"])
        if weapon.get("QualityId") not in (3, 4, 5):
            continue
        english = en.get(weapon["WeaponName"])
        path = weapon_files.get(normalize(english)) if english else None
        if path:
            items.append({"id": item_id, "names": [n for n in (ko.get(weapon["WeaponName"]), english) if n], "image": path})
    return items


BLUEARCHIVE_SITE = "https://schaledb.com"


def download(url: str) -> bytes:
    request = urllib.request.Request(url, headers={"User-Agent": "warpluck-icons (github.com/mb8019/devops)"})
    with urllib.request.urlopen(request, timeout=30) as response:
        return response.read()


def collect_bluearchive(folder: Path) -> list[dict]:
    """블루 아카이브 학생 전부 (일본 서버에만 있는 학생 포함: 미래시에 나온다). 그림을 못 받은 학생은 뺀다"""
    folder.mkdir(parents=True, exist_ok=True)
    students = json.loads(download(f"{BLUEARCHIVE_SITE}/data/kr/students.min.json"))
    if isinstance(students, dict):
        students = list(students.values())
    items = []
    for student in students:
        item_id = str(student["Id"])
        path = folder / f"{item_id}.webp"
        if not path.exists():
            try:
                path.write_bytes(download(f"{BLUEARCHIVE_SITE}/images/student/collection/{item_id}.webp"))
            except urllib.error.HTTPError as error:
                print(f"bluearchive: no image for {item_id} {student.get('Name')} ({error.code})", file=sys.stderr)
                continue
            # 사이트에 부담을 주지 않게 천천히 받는다
            time.sleep(0.1)
        items.append({"id": item_id, "names": [student["Name"]], "image": path, "portrait": True})
    return items


def portrait(path: Path) -> Image.Image:
    """세로로 긴 초상화(블루 아카이브 200×226)를 얼굴이 가운데 오도록 위쪽에서 정사각형으로 자른다"""
    with Image.open(path) as opened:
        image = opened.convert("RGBA")
    side = min(image.size)
    left = (image.width - side) // 2
    top = (image.height - side) // 3
    return image.crop((left, top, left + side, top + side)).resize((SIZE, SIZE), Image.Resampling.LANCZOS)


def square(path: Path) -> Image.Image:
    with Image.open(path) as opened:
        image = opened.convert("RGBA")
    # 투명한 여백을 잘라 낸 뒤 정사각형 가운데에 둔다 (무기 아이콘은 여백이 커서 작게 보인다)
    box = image.getchannel("A").getbbox()
    if box:
        image = image.crop(box)
    side = max(image.size)
    canvas = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    canvas.paste(image, ((side - image.width) // 2, (side - image.height) // 2))
    return canvas.resize((SIZE, SIZE), Image.Resampling.LANCZOS)


def write(game: str, items: list[dict], sources: list[str]) -> None:
    folder = OUT / game
    folder.mkdir(parents=True, exist_ok=True)
    for old in folder.glob("*.webp"):
        old.unlink()

    ids: list[str] = []
    names: dict[str, str] = {}
    shared = 0
    # 이름이 같은 아이템(체험용 캐릭터, 퀘스트용 복제 무기, 개척 퀘스트판 캐릭터 등)은 id가 가장 작은 원래 아이템으로 찾는다.
    # 기록에 item_id가 있으면 그걸로 먼저 찾으므로 이름은 원신 API처럼 item_id가 빈 기록에만 쓰인다
    for item in sorted(items, key=lambda i: int(i["id"])):
        icon = portrait(item["image"]) if item.get("portrait") else square(item["image"])
        icon.save(folder / f"{item['id']}.webp", "WEBP", quality=QUALITY, method=6)
        ids.append(item["id"])
        for name in item["names"]:
            key = normalize(name)
            if not key:
                continue
            if key in names and names[key] != item["id"]:
                shared += 1
            names.setdefault(key, item["id"])

    index = {"source": sources, "ids": ids, "names": dict(sorted(names.items()))}
    (folder / "index.json").write_text(json.dumps(index, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    print(f"{game}: {len(ids)} icons, {len(names)} names ({shared} shared names kept for the smallest id)", file=sys.stderr)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--source", type=Path, help="이미 받아 둔 genshin-optimizer 저장소")
    parser.add_argument("--starrail-source", type=Path, help="이미 받아 둔 StarRailRes 저장소")
    parser.add_argument("--games", default="genshin,starrail,zzz,wuwa,bluearchive", help="만들 게임 (쉼표로 구분)")
    parser.add_argument("--latest", action="store_true", help="적어 둔 커밋 대신 각 저장소의 최신 커밋을 쓴다")
    args = parser.parse_args()
    global LATEST
    LATEST = args.latest
    games = set(args.games.split(","))
    with tempfile.TemporaryDirectory() as temp:
        if games & {"genshin", "starrail", "zzz"}:
            source = args.source
            if not source:
                source = Path(temp) / "genshin-optimizer"
                checkout(SOURCE_REPO, commit_of(SOURCE_REPO, SOURCE_COMMIT), SPARSE, source)
            starrail = args.starrail_source
            if not starrail:
                starrail = Path(temp) / "StarRailRes"
                checkout(STARRAIL_EXTRA_REPO, commit_of(STARRAIL_EXTRA_REPO, STARRAIL_EXTRA_COMMIT), STARRAIL_EXTRA_SPARSE, starrail)
            build(source, starrail, games)
        if "wuwa" in games:
            folders = {}
            for name, repo, commit, sparse in (("data", WUWA_DATA_REPO, WUWA_DATA_COMMIT, WUWA_DATA_SPARSE),
                                               ("text", WUWA_TEXT_REPO, WUWA_TEXT_COMMIT, WUWA_TEXT_SPARSE),
                                               ("images", WUWA_IMAGE_REPO, WUWA_IMAGE_COMMIT, WUWA_IMAGE_SPARSE)):
                folders[name] = Path(temp) / f"wuwa-{name}"
                checkout(repo, commit_of(repo, commit), sparse, folders[name])
            write("wuwa", collect_wuwa(folders["data"], folders["text"], folders["images"]),
                  [f"{repo}/tree/{commit_of(repo, commit)}" for repo, commit in ((WUWA_IMAGE_REPO, WUWA_IMAGE_COMMIT),
                                                                                 (WUWA_DATA_REPO, WUWA_DATA_COMMIT),
                                                                                 (WUWA_TEXT_REPO, WUWA_TEXT_COMMIT))])
        if "bluearchive" in games:
            # 출처에 날짜를 넣지 않는다: 같은 학생 목록이면 index.json이 그대로라서 자동 업데이트가 헛커밋을 만들지 않는다
            write("bluearchive", collect_bluearchive(Path(temp) / "bluearchive"), [f"{BLUEARCHIVE_SITE}/data/kr/students.min.json"])


def build(source: Path, starrail: Path, games: set[str]) -> None:
    main_source = f"{SOURCE_REPO}/tree/{commit_of(SOURCE_REPO, SOURCE_COMMIT)}"
    for game, items in collect(source).items():
        if game not in games:
            continue
        sources = [main_source]
        if game == "starrail":
            extra = collect_starrail_extra(starrail, {item["id"] for item in items})
            print(f"starrail: {len(extra)} icons added from StarRailRes", file=sys.stderr)
            items = items + extra
            sources.append(f"{STARRAIL_EXTRA_REPO}/tree/{commit_of(STARRAIL_EXTRA_REPO, STARRAIL_EXTRA_COMMIT)}")
        write(game, items, sources)


if __name__ == "__main__":
    main()
