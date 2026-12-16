#!/usr/bin/env bash
# 메이플스토리 스타포스 계산(frontend/src/starforce.ts)을 고쳤을 때 돌린다:
#  1) 넥슨 공지에 찍힌 확률표와 같은지  2) 무작위 계획 여러 개의 평균이 따로 짠 계산(oracle.py)과 같은지
#  3) 운 분석(starforceLuck.ts)이 무작위 강화 기록 묶음에서 따로 짠 계산(luck-oracle.py)과 같은지
# node 22 이상과 python3가 있으면 된다. 저장소 안에는 아무것도 만들지 않는다
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
src=$here/../../frontend/src
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
# node가 읽게 import에 .ts를 붙여서 복사한다
for f in starforce starforceMath starforceLuck; do sed -E "s#from '\./(starforce|starforceMath|accountData)'#from './\1.ts'#" "$src/$f.ts" > "$tmp/$f.ts"; done
# 계정에 같이 저장하는 부분(accountData.ts)은 계산과 상관없어서 저장소에 쓰기만 하는 것으로 바꿔 둔다
echo "export function writeStored(key: string, value: string) { localStorage.setItem(key, value) }" > "$tmp/accountData.ts"
cp "$here/dump.mjs" "$here/official.mjs" "$here/luck-dump.mjs" "$tmp/"
cd "$tmp"
node --experimental-strip-types --no-warnings official.mjs
for seed in ${SEEDS:-1 2 3}; do
  node --experimental-strip-types --no-warnings dump.mjs "$seed" "${PLANS:-400}" > "dump$seed.json"
  python3 "$here/oracle.py" "dump$seed.json"
done
for seed in ${SEEDS:-1 2 3}; do
  node --experimental-strip-types --no-warnings luck-dump.mjs "$seed" > "luck$seed.json"
  python3 "$here/luck-oracle.py" "luck$seed.json"
done
