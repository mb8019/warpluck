#!/usr/bin/env python3
"""홈 화면 아이콘 만들기. 브라우저 탭 아이콘(index.html의 SVG)과 같은 그림을 PNG로 그린다:
먹색 바탕에 10회 마디로 끊은 천장 막대 (금색 두 칸, 아직 안 찬 칸 하나).

  python3 tools/app-icon/build.py     (Pillow 필요)

frontend/public/ 에 네 장을 만든다:
- app-icon-192.png, app-icon-512.png: 매니페스트의 기본 아이콘 (탭 아이콘처럼 모서리를 둥글게, 바깥은 투명)
- app-icon-maskable-512.png: 기기가 원·둥근 네모로 잘라 쓰는 아이콘 (바탕을 꽉 채우고, 그림은 가운데 안전 영역 안에 둔다)
- apple-touch-icon.png (180): iOS 홈 화면 (투명한 곳이 검게 나오므로 바탕을 꽉 채운다. 모서리는 iOS가 깎는다)
"""
import pathlib

from PIL import Image, ImageDraw

OUT = pathlib.Path(__file__).resolve().parents[2] / 'frontend' / 'public'
INK = (0x15, 0x13, 0x0F)
GOLD = (0xE2, 0xB6, 0x5C)
# 탭 아이콘의 마지막 칸(#eee7d7, 35%)을 바탕에 섞은 색
EMPTY = (0x61, 0x5D, 0x55)
# 32칸 눈금: 6×6 네모 세 개가 x=5, 13, 21, y=13에 있다
UNIT = 32
SQUARES = [(5, GOLD), (13, GOLD), (21, EMPTY)]


def draw(size: int, scale: float = 1.0, rounded: bool = False) -> Image.Image:
    """scale: 그림 크기 (1 = 탭 아이콘과 같은 비율, 작게 하면 가운데로 모인다). rounded: 모서리를 둥글게 깎고 바깥을 투명하게"""
    # 가장자리가 매끈하게 4배로 그린 뒤 줄인다
    big = size * 4
    image = Image.new('RGBA', (big, big), (0, 0, 0, 0) if rounded else INK + (255,))
    pen = ImageDraw.Draw(image)
    if rounded:
        # 탭 아이콘의 rx=3 (32칸 눈금)
        pen.rounded_rectangle([0, 0, big - 1, big - 1], radius=big * 3 / UNIT, fill=INK + (255,))
    step = big / UNIT * scale
    offset = (big - UNIT * step) / 2
    for x, color in SQUARES:
        left = offset + x * step
        top = offset + 13 * step
        pen.rectangle([left, top, left + 6 * step, top + 6 * step], fill=color + (255,))
    image = image.resize((size, size), Image.LANCZOS)
    return image if rounded else image.convert('RGB')


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for name, size, scale, rounded in [
        ('app-icon-192.png', 192, 1.0, True),
        ('app-icon-512.png', 512, 1.0, True),
        # 안전 영역은 가운데 지름 80% 원: 0.85배면 그림의 가장 먼 모서리가 중심에서 30%쯤이라 여유가 있다
        ('app-icon-maskable-512.png', 512, 0.85, False),
        ('apple-touch-icon.png', 180, 1.0, False),
    ]:
        draw(size, scale, rounded).save(OUT / name, optimize=True)
        print(name, (OUT / name).stat().st_size, 'bytes')


if __name__ == '__main__':
    main()
