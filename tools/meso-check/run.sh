#!/usr/bin/env bash
# 메이플스토리 메소 계획의 계산(frontend/src/mesoPlan.ts)을 고쳤을 때 돌린다: 무작위 계획의 결과가 따로 짠 계산(oracle.py)과 같은지 본다.
# node 22 이상과 python3가 있으면 된다. 저장소 안에는 아무것도 만들지 않는다
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
src=$here/../../frontend/src
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT
for f in mapleBosses mesoPlan; do sed -E "s#from '\./(mapleBosses|mesoPlan)'#from './\1.ts'#" "$src/$f.ts" > "$tmp/$f.ts"; done
cp "$here/dump.mjs" "$tmp/"
cd "$tmp"
for seed in ${SEEDS:-1 2 3}; do
  node --experimental-strip-types --no-warnings dump.mjs "$seed" "${PLANS:-300}" > "dump$seed.json"
  python3 "$here/oracle.py" "dump$seed.json"
done
