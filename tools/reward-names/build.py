#!/usr/bin/env python3
"""리딤코드 보상 이름 사전 만들기 (영어 → 게임의 한국어 표기).

리딤코드 목록은 영어로 오는데(hoyo-codes, hoyoverse-api), 화면과 디스코드 알림에는 게임 안 한국어 이름으로 보여 준다.
이 스크립트가 공개 자료에서 영어·한국어 이름을 짝지어 backend/src/main/resources/reward-names/*.tsv 를 다시 만든다.

  python3 tools/reward-names/build.py

- 원신: dvaJi/genshin-data (음식·재료·육성 재료의 언어별 이름)
- 스타레일: Mar-7th/StarRailRes (index_new/{en,kr}/items.json)
- 젠레스: 공개 자료가 없어서 extra.tsv 에 직접 적는다 (HoYoLAB 한국어 공식 공지의 표기와 대조한 것만)
extra.tsv 의 줄은 자료에 없는 재화(원석, 모라 등)를 더하거나 자료의 이름을 덮어쓴다.
새 아이템이 생겨 영어로 보이면 다시 돌려서 커밋하면 된다. 사전에 없는 이름은 받은 그대로 보여 준다.
"""
import collections
import json
import pathlib
import re
import subprocess
import sys
import tempfile
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parents[2]
OUT = ROOT / 'backend' / 'src' / 'main' / 'resources' / 'reward-names'
EXTRA = pathlib.Path(__file__).with_name('extra.tsv')

GENSHIN_REPO = 'https://github.com/dvaJi/genshin-data'
# 보상으로 나올 만한 것만: 음식·재료·육성 재료 (가구·책·몬스터 등은 뺀다)
GENSHIN_FOLDERS = [
    'food', 'ingredients', 'potions', 'character_exp_material', 'weapon_enhancement_material', 'common_materials',
    'local_materials', 'talent_lvl_up_materials', 'weapon_primary_materials', 'weapon_secondary_materials',
    'jewels_materials', 'elemental_stone_materials', 'fish', 'bait',
]
STARRAIL_ITEMS = 'https://raw.githubusercontent.com/Mar-7th/StarRailRes/master/index_new/{lang}/items.json'
# 보상으로 나오지 않는 종류 (책, 음반, 스티커, 보여 주기용 유물 등)
STARRAIL_SKIP = {'Book', 'MusicAlbum', 'TravelBrochurePaster', 'RelicSetShowOnly', 'ChessRogueDiceSurface', 'Formula',
                 'ChatBubble', 'PhoneTheme', 'PersonalCard', 'HeadIconFrame'}
STARRAIL_ORDER = {'Virtual': 0, 'Material': 1, 'Usable': 2, 'Mission': 3}


def clean(name):
    """이름 속 꾸밈 태그를 떼고 공백을 정리한다. 자리표시자({NICKNAME})가 있는 이름은 쓰지 않는다"""
    name = re.sub(r'<[^>]+>', '', name or '')
    name = re.sub(r'\s+', ' ', name).strip()
    return '' if '{' in name or '\t' in name else name


def genshin():
    names = {}
    with tempfile.TemporaryDirectory() as tmp:
        subprocess.run(['git', 'clone', '-q', '--depth', '1', '--filter=blob:none', '--sparse', GENSHIN_REPO, tmp], check=True)
        subprocess.run(['git', '-C', tmp, 'sparse-checkout', 'set', 'src/data/english', 'src/data/korean'], check=True)
        base = pathlib.Path(tmp) / 'src' / 'data'
        for folder in GENSHIN_FOLDERS:
            for english in sorted((base / 'english' / folder).glob('*.json')):
                korean = base / 'korean' / folder / english.name
                if not korean.exists():
                    continue
                en = clean(json.loads(english.read_text(encoding='utf-8')).get('name'))
                kr = clean(json.loads(korean.read_text(encoding='utf-8')).get('name'))
                if en and kr and en != kr:
                    names.setdefault(en, kr)
    return names


def starrail():
    def items(lang):
        with urllib.request.urlopen(STARRAIL_ITEMS.format(lang=lang), timeout=120) as response:
            return json.load(response)
    english, korean = items('en'), items('kr')
    found = collections.defaultdict(list)
    for key, item in english.items():
        if item.get('sub_type') in STARRAIL_SKIP or key not in korean:
            continue
        en, kr = clean(item.get('name')), clean(korean[key].get('name'))
        if en and kr and en != kr:
            found[en].append((STARRAIL_ORDER.get(item.get('type'), 9), kr))
    # 같은 영어 이름이 여러 아이템이면 재화·재료 쪽 이름을 쓴다
    return {en: sorted(candidates)[0][1] for en, candidates in found.items()}


def extra():
    """extra.tsv: 게임<TAB>영어<TAB>한국어"""
    out = collections.defaultdict(dict)
    for line in EXTRA.read_text(encoding='utf-8').splitlines():
        if not line.strip() or line.startswith('#'):
            continue
        game, en, kr = line.split('\t')
        out[game][en] = kr
    return out


def write(game, names):
    lines = [f'{en}\t{kr}' for en, kr in sorted(names.items(), key=lambda pair: pair[0].lower())]
    (OUT / f'{game}.tsv').write_text('\n'.join(lines) + '\n', encoding='utf-8')
    print(f'{game}: {len(lines)}')


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    more = extra()
    only = set(sys.argv[1:])
    sources = {'genshin': genshin, 'starrail': starrail, 'zzz': dict}
    for game, source in sources.items():
        if only and game not in only:
            continue
        names = source()
        names.update(more.get(game, {}))
        write(game, names)


if __name__ == '__main__':
    main()
