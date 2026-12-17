#!/usr/bin/env bash
# Gradle 보고서 경로가 겹치지 않도록 두 작업을 순서대로 실행한다.
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ ${OSTYPE:-} == darwin* ]]; then
    export JAVA_HOME="$(/usr/libexec/java_home -v 21)"
fi
./gradlew test --rerun-tasks
./scripts/test-postgres.sh
python3 - <<'PY'
from pathlib import Path
from xml.etree import ElementTree as ET
import json

report = {}
for task, required in [
    ('test', {'CrashRecoveryTest','LostResponseTest','DurableBatchTest'}),
    ('postgresTest', {'PostgresRecoveryTest'}),
]:
    suites = [ET.parse(path).getroot() for path in sorted(Path('build/test-results', task).glob('TEST-*.xml'))]
    by_name = {suite.get('name').split('.')[-1]: suite for suite in suites}
    missing = required - by_name.keys()
    if missing:
        raise SystemExit(f"Missing suites: {missing}")
    counts = {k: sum(int(s.get(k)) for s in suites) for k in ('tests','failures','errors','skipped')}
    if any(counts[k] for k in ('failures','errors','skipped')):
        raise SystemExit(str(counts))
    report[task] = {**counts,'evidence':{}}
    for name in sorted(required):
        suite = by_name[name]
        if not int(suite.get('tests')):
            raise SystemExit('No tests in ' + name)
        report[task]['evidence'][name] = {
            'cases': [t.attrib['name'] for t in suite.findall('testcase')],
            'output': (suite.findtext('system-out') or '').strip().splitlines(),
        }
    print(task, counts)
Path('build/recovery-report.json').write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n')
print('build/recovery-report.json')
PY
