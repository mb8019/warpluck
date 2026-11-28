"""사이트에서 실제로 쓰는 글자만 담은 "핵심 조각" 글꼴 하나를 만든다 (화면마다 받는 글꼴을 줄인다).

WarpLuck Sans는 글자 묶음 92개로 나뉘어 있고, 브라우저는 화면에 나온 글자가 든 묶음을 통째로 받는다.
한글은 묶음마다 흩어져 있어서 화면 하나에 묶음 14개(약 270KB)쯤을 받았다.
사이트에 나오는 글자는 900자 남짓이라, 그 글자만 한 파일에 담으면 어느 화면이든 이 파일 하나(약 125KB)로 끝난다.

담는 글자:
- 화면 글: 빌드된 스크립트와 index.html에 든 글자 (주석이 빠져 있어 화면에 나올 수 있는 글만 남는다)
- 캐릭터·무기·학생 이름: frontend/public/icons/*/index.json
- 서버에서 오는 글(공지 제목, 보상 이름 등): tools/fonts/extra-chars.txt (collect_live_chars.mjs가 라이브 화면에서 모은다)
여기 없는 글자는 지금처럼 92개 묶음에서 받는다: 그래서 화면 글이 바뀐 뒤 이 조각을 다시 만들지 않아도
글자가 깨지지는 않고, 그 글자가 든 묶음을 더 받을 뿐이다.
묶음들이 맡던 글자만 담는다: 묶음에 없던 글자(예: ✓)는 지금까지처럼 기기의 글꼴로 그려져서 모양이 바뀌지 않는다.

CSS에서는 이 조각의 @font-face를 맨 뒤에 둔다. unicode-range가 겹치면 나중에 적은 규칙을 먼저 쓴다.

하는 김에 묶음의 unicode-range도 다듬는다: 원본 CSS는 글꼴에 없는 글자(한자, 옛 자모, 기호 1,100자쯤)까지
묶음의 범위에 적어 둬서, 그런 글자가 화면에 나오면 그릴 글자도 없는 묶음(약 30KB)을 받았다.
범위에서 그 글자를 빼면 받지 않고, 그 글자는 전과 똑같이 기기의 글꼴로 그려진다.

쓰는 법 (fonttools·brotli 필요):
    pip install fonttools brotli
    cd frontend && npm run build && cd ..          # 화면 글자를 빌드 결과에서 읽는다
    python tools/fonts/make_core_subset.py <PretendardVariable.woff2> frontend
    cd frontend && npm run build                   # 새 조각을 담아 다시 빌드
원본은 https://github.com/orioncactus/pretendard (묶음과 같은 판, 지금은 v1.3.9)의
packages/pretendard/dist/web/variable/woff2/PretendardVariable.woff2 이다.
"""
import re
import sys
from pathlib import Path

from fontTools import subset
from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

from make_web_font import FAMILY, FONT_MAX, WEIGHT, rename

CORE_NAME = 'WarpLuckSans.core.woff2'
START = '/* [core] 화면 글자만 담은 핵심 조각: tools/fonts/make_core_subset.py가 만든다. 맨 뒤에 있어야 먼저 쓰인다 */'
END = '/* [/core] */'


def characters_in(text: str) -> set[int]:
    return {ord(ch) for ch in text if ord(ch) > 0x7F and not ch.isspace()}


def site_characters(frontend: Path) -> set[int]:
    """화면 글, 아이콘 목록의 이름, 모아 둔 서버 글의 글자, 그리고 아스키 전부"""
    built = sorted((frontend / 'dist' / 'assets').glob('*.js')) + [frontend / 'dist' / 'index.html']
    if len(built) < 2:
        raise SystemExit('frontend/dist가 없어요. 먼저 cd frontend && npm run build')
    wanted = set(range(0x20, 0x7F))
    for path in built + sorted((frontend / 'public' / 'icons').glob('*/index.json')):
        wanted |= characters_in(path.read_text(encoding='utf-8'))
    extra = Path(__file__).with_name('extra-chars.txt')
    if extra.exists():
        wanted |= characters_in(''.join(line for line in extra.read_text(encoding='utf-8').splitlines() if not line.startswith('#')))
    return wanted


def parse_range(text: str) -> set[int]:
    """U+ac00-ac01, U+ac04 → 코드 집합"""
    points: set[int] = set()
    for part in text.split(','):
        part = part.strip().lower().removeprefix('u+')
        if not part:
            continue
        first, _, last = part.partition('-')
        points |= set(range(int(first, 16), int(last or first, 16) + 1))
    return points


# 묶음 하나의 @font-face에서 파일 이름과 unicode-range 값
SLICE_FACE = re.compile(r"(url\(\./woff2/(WarpLuckSans\.subset\.\d+\.woff2)\)[^}]*?unicode-range:\s*)([^;]+);")


def trim_slices(out: Path, css: str) -> tuple[str, set[int], int]:
    """묶음마다 unicode-range에서 그 글꼴에 없는 글자를 뺀다. (고친 CSS, 묶음들이 맡는 글자, 뺀 글자 수)"""
    covered: set[int] = set()
    dropped = 0

    def trimmed(match: re.Match) -> str:
        nonlocal dropped
        listed = parse_range(match.group(3))
        present = listed & set(TTFont(out / 'woff2' / match.group(2)).getBestCmap())
        covered.update(present)
        if present == listed or not present:
            return match.group(0)
        dropped += len(listed - present)
        return f'{match.group(1)}{unicode_range(sorted(present))};'

    return SLICE_FACE.sub(trimmed, css), covered, dropped


def unicode_range(points: list[int]) -> str:
    """이어진 코드는 범위로 묶는다: U+ac00-ac01, U+ac04, ..."""
    parts = []
    start = previous = points[0]
    for point in points[1:] + [None]:
        if point is not None and point == previous + 1:
            previous = point
            continue
        parts.append(f'U+{start:x}' if start == previous else f'U+{start:x}-{previous:x}')
        if point is not None:
            start = previous = point
    return ', '.join(parts)


def main(source_font: str, frontend_dir: str) -> None:
    frontend = Path(frontend_dir)
    out = frontend / 'src' / 'assets' / 'fonts' / 'warpluck-sans'
    wanted = site_characters(frontend)

    css_path = out / 'warpluck-sans.css'
    css, covered, dropped = trim_slices(out, css_path.read_text(encoding='utf-8'))

    font = TTFont(source_font)
    points = sorted(wanted & set(font.getBestCmap()) & covered)
    options = subset.Options()
    # 숫자 폭 맞춤(tnum) 같은 글꼴 기능을 그대로 둔다. 묶음에 있는 표만 남는다
    options.layout_features = ['*']
    options.name_IDs = ['*']
    options.notdef_outline = True
    subsetter = subset.Subsetter(options)
    subsetter.populate(unicodes=points)
    subsetter.subset(font)
    # 묶음들과 똑같이: 굵기 400 아래를 자르고 이름을 바꾼다 (모양은 묶음과 같다).
    # 글자를 먼저 고른 뒤에 자른다: 자른 뒤에는 모양 변화가 없는 글자의 정보가 빠져서 고르는 도구가 멈춘다
    font = instancer.instantiateVariableFont(font, {'wght': (WEIGHT[0], 400, FONT_MAX)}, inplace=False)
    rename(font)
    font.flavor = 'woff2'
    # 만든 시각을 새로 적지 않는다: 글자가 그대로면 다시 만들어도 파일이 바이트까지 같다
    font.recalcTimestamp = False
    target = out / 'woff2' / CORE_NAME
    font.save(target)

    css = re.sub(re.escape(START) + r'.*?' + re.escape(END) + r'\n?', '', css, flags=re.S).rstrip('\n') + '\n'
    face = (f"{START}\n@font-face {{\n\tfont-family: '{FAMILY}';\n\tfont-style: normal;\n\tfont-display: swap;\n"
            f"\tfont-weight: {WEIGHT[0]} {WEIGHT[1]};\n\tsrc: url(./woff2/{CORE_NAME}) format('woff2-variations');\n"
            f"\tunicode-range: {unicode_range(points)};\n}}\n{END}\n")
    css_path.write_text(css + face, encoding='utf-8')
    missing = len(wanted) - len(points)
    print(f'{len(points)} characters -> {target.stat().st_size / 1024:.0f}KB ({target})' + (f', {missing} not in the slices' if missing else ''))
    if dropped:
        print(f'{dropped} code points that no slice really has were removed from the slice ranges')


if __name__ == '__main__':
    main(*sys.argv[1:3])
