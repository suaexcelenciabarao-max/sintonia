#!/bin/sh
# roda todos os testes (telas em app/build/shots) e resume só o que falhou
gradle :app:testTvDebugUnitTest -Proborazzi.test.record=true --console=plain "$@" 2>&1 | grep -E '^e:|BUILD|tests completed'
python3 - <<'P'
import xml.etree.ElementTree as E,glob
n=0
for x in glob.glob('app/build/test-results/testTvDebugUnitTest/*.xml'):
  for t in E.parse(x).getroot().iter('testcase'):
    n+=1; f=t.find('failure')
    if f is not None: print('FALHA',t.get('name'),f.text[:600],[l.strip() for l in f.text.splitlines() if 'Test.kt' in l][:4])
print(n,'testes')
P
