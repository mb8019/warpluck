"""Pretendard Variable 조각(woff2)에서 화면에 쓰는 굵기(400 이상)만 남긴 웹 글꼴을 만든다.

Pretendard Variable은 굵기 45~930을 담고 있어서, 가장 가는 쪽(45) 모양 정보만큼 파일이 크다.
화면은 400~900만 쓰므로 그 아래를 잘라 내면 글꼴 파일이 약 27% 작아진다 (400~920에서는 모양이 같다).

OFL-1.1의 예약 글꼴 이름(Pretendard)은 고친 글꼴에 쓸 수 없어서, 글꼴 안의 이름을 WarpLuck Sans로 바꾼다.
저작권·라이선스 항목(name ID 0, 13, 14)은 그대로 둔다.

쓰는 법 (fonttools·brotli 필요):
    pip install fonttools brotli
    python tools/fonts/make_web_font.py <Pretendard woff2-dynamic-subset 폴더> <원본 CSS> frontend/src/assets/fonts/warpluck-sans
원본은 https://github.com/orioncactus/pretendard 의 dist/web/variable/woff2-dynamic-subset 과
pretendardvariable-dynamic-subset.css 이다.
"""
import re
import sys
from pathlib import Path

from fontTools.ttLib import TTFont
from fontTools.varLib import instancer

FAMILY = 'WarpLuck Sans'
POSTSCRIPT = 'WarpLuckSans'
# CSS에 밝히는 굵기 범위 (원본 CSS도 920까지). 글꼴의 위쪽 끝(930)은 그대로 둬야 400~920 모양이 원본과 픽셀까지 같다
# (위쪽 끝을 920으로 줄이면 새 끝 모양을 정수 좌표로 다시 만들면서 반 픽셀씩 어긋난다)
WEIGHT = (400, 920)
FONT_MAX = 930
# 바꾸지 않는 이름: 저작권(0), 라이선스 설명(13), 라이선스 주소(14)
KEEP_NAME_IDS = {0, 13, 14}


def rename(font: TTFont) -> None:
    for record in font['name'].names:
        if record.nameID in KEEP_NAME_IDS:
            continue
        text = record.toUnicode()
        if 'Pretendard' not in text:
            continue
        # PostScript 이름(6, 25)에는 띄어쓰기를 쓸 수 없다
        replacement = POSTSCRIPT if record.nameID in (6, 25) else FAMILY
        record.string = text.replace('Pretendard', replacement)


def main(source_dir: str, source_css: str, out_dir: str) -> None:
    out = Path(out_dir)
    (out / 'woff2').mkdir(parents=True, exist_ok=True)
    before = after = 0
    names = {}
    for path in sorted(Path(source_dir).glob('*.woff2')):
        font = TTFont(path)
        # 기본 굵기(400)는 그대로 두고 아래쪽만 자른다: 400 아래(가는 쪽)의 모양 정보가 빠진다
        font = instancer.instantiateVariableFont(font, {'wght': (WEIGHT[0], 400, FONT_MAX)}, inplace=False)
        rename(font)
        font.flavor = 'woff2'
        target_name = path.name.replace('PretendardVariable', 'WarpLuckSans')
        target = out / 'woff2' / target_name
        font.save(target)
        names[path.name] = target_name
        before += path.stat().st_size
        after += target.stat().st_size

    css = Path(source_css).read_text(encoding='utf-8')
    css = css.replace("font-family: 'Pretendard Variable'", f"font-family: '{FAMILY}'")
    css = re.sub(r'font-weight: 45 920;', f'font-weight: {WEIGHT[0]} {WEIGHT[1]};', css)
    for old, new in names.items():
        css = css.replace(f'./woff2-dynamic-subset/{old}', f'./woff2/{new}')
    header = (f'/*\n{FAMILY}: Pretendard Variable(OFL-1.1)의 굵기 {WEIGHT[0]}~{WEIGHT[1]}만 남기고 이름을 바꾼 글꼴.\n'
              'tools/fonts/make_web_font.py로 만든다. 원래 저작권 표시와 라이선스는 아래와 LICENSE.txt에 있다.\n*/\n')
    (out / 'warpluck-sans.css').write_text(header + css, encoding='utf-8')
    print(f'{len(names)} files {before / 1024:.0f}KB -> {after / 1024:.0f}KB ({(1 - after / before) * 100:.0f}% smaller)')


if __name__ == '__main__':
    main(*sys.argv[1:4])
