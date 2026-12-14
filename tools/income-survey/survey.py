#!/usr/bin/env python3
"""스타레일 한 버전에 새로 생긴 성옥을 위키에서 모아 보여 준다 (버전 재화 화면의 자료를 넣을 때 쓴다).

쓰는 법: python3 tools/income-survey/survey.py 4.8 [4.7 …]

위키(honkai-star-rail.fandom.com)의 공개 API만 읽는다. 받은 글은 임시 폴더에 두어 다시 돌릴 때 또 받지 않는다
(새로 받으려면 --fresh). 여기서 나온 숫자를 눈으로 확인한 뒤 backend/src/main/resources/income/starrail.json에 손으로 넣는다.
"""
import hashlib
import json
import os
import re
import sys
import tempfile
import time
import urllib.parse
import urllib.request

API = 'https://honkai-star-rail.fandom.com/api.php?format=json&'
CACHE = os.path.join(tempfile.gettempdir(), 'warpluck-income-survey')
FRESH = '--fresh' in sys.argv


def api(query, post=None):
    """위키 API를 한 번 부른다 (받은 답은 임시 폴더에 둔다)"""
    os.makedirs(CACHE, exist_ok=True)
    path = os.path.join(CACHE, hashlib.sha256((query + '|' + (post or '')).encode()).hexdigest() + '.json')
    if os.path.exists(path) and not FRESH:
        with open(path, encoding='utf-8') as file:
            return json.load(file)
    request = urllib.request.Request(API + query, data=post.encode() if post else None, headers={'User-Agent': 'warpluck-income-survey'})
    with urllib.request.urlopen(request, timeout=30) as response:
        data = json.load(response)
    with open(path, 'w', encoding='utf-8') as file:
        json.dump(data, file)
    time.sleep(0.5)
    return data


def wikitext(title):
    try:
        return api('action=parse&prop=wikitext&redirects=1&page=' + urllib.parse.quote(title))['parse']['wikitext']['*']
    except KeyError:
        return ''


def released(version):
    """그 버전에 나온 문서 (Category:Released in Version X)의 제목 → 글"""
    titles, more = [], ''
    while True:
        data = api('action=query&list=categorymembers&cmlimit=500&cmtitle=' + urllib.parse.quote('Category:Released in Version ' + version) + more)
        titles += [member['title'] for member in data['query']['categorymembers']]
        if 'continue' not in data:
            break
        more = '&cmcontinue=' + urllib.parse.quote(data['continue']['cmcontinue'])
    texts = {}
    for start in range(0, len(titles), 40):
        data = api('action=query&prop=revisions&rvprop=content&rvslots=main', 'titles=' + urllib.parse.quote('|'.join(titles[start:start + 40])))
        for page in data['query']['pages'].values():
            try:
                texts[page['title']] = page['revisions'][0]['slots']['main']['*']
            except (KeyError, IndexError):
                texts[page['title']] = ''
    return texts


def section(text, name, level=3):
    mark = '=' * level
    found = re.search(r'^%s%s%s\s*$' % (mark, re.escape(name), mark), text, re.M)
    if not found:
        return ''
    rest = text[found.end():]
    end = re.search(r'^={2,%d}[^=]' % level, rest, re.M)
    return rest[:end.start()] if end else rest


def links(text):
    return [found.group(1).split('|')[0] for found in re.finditer(r'\[\[([^\]]+)\]\]', text)]


def field(text, name):
    found = re.search(r'\|\s*%s\s*=\s*(.*)' % name, text)
    return found.group(1).strip() if found else '?'


def survey(version):
    page = wikitext('Version/' + version)
    print(f'===== {version} 버전 (나온 날 {field(page, "release_date")})')
    print('-- 이벤트: 이름 | 종류, 시작, 끝 | 보상 합계(성옥, 전용티켓)')
    for title in links(section(page, 'Events')):
        text = wikitext(title)
        totals = []
        for block in re.finditer(r'\{\{Event Rewards(.*?)\}\}', text, re.S):
            jade = re.search(r'\|\s*Stellar Jade\s*=\s*([\d,]+)', block.group(1))
            passes = re.search(r'\|\s*Special Star Rail Pass\s*=\s*([\d,]+)', block.group(1))
            totals.append((jade.group(1) if jade else '0', passes.group(1) if passes else '0'))
        print(f'  {title} | {field(text, "type")}, {field(text, "time_start")}, {field(text, "time_end")} | {totals}')
    texts = released(version)
    achievements, achievement_jade, missions, others = 0, 0, {}, {}
    for title, text in texts.items():
        boxes = re.findall(r'\{\{([A-Z][\w ]*Infobox)', text)
        kind = boxes[0] if boxes else '-'
        jade = sum(int(number.replace(',', '')) for number in re.findall(r'Stellar Jade\*([\d,]+)', text))
        if kind == 'Achievement Infobox':
            reward = re.search(r'\|\s*reward\w*\s*=\s*(\d+)', text) or re.search(r'Stellar Jade[^\d\n]{0,8}(\d+)', text)
            achievements += 1
            achievement_jade += int(reward.group(1)) if reward else 0
        elif kind == 'Mission Infobox':
            missions.setdefault(field(text, 'type'), []).append((title, jade))
        elif jade:
            others[title] = (kind, jade)
    # 업적 문서에 성옥이 안 적힌 버전이 많다: 그때는 업적 목록 문서의 등급(5·10·20)으로 따로 센다
    print(f'-- 업적 {achievements}개, 문서에 적힌 성옥 {achievement_jade}')
    print('-- 임무: 종류 | 개수 | 성옥 합계 | 성옥이 있는 임무')
    for kind, found in missions.items():
        print(f'  {kind} | {len(found)} | {sum(jade for _, jade in found)} | {[(title, jade) for title, jade in found if jade]}')
    print('-- 그 밖에 성옥이 적힌 문서 (지역의 보물·놀이, 캐릭터 체험 등): 종류, 성옥')
    for title, found in others.items():
        print(f'  {title} | {found[0]}, {found[1]}')


if __name__ == '__main__':
    versions = [argument for argument in sys.argv[1:] if not argument.startswith('--')]
    if not versions:
        sys.exit(__doc__)
    for version in versions:
        survey(version)
