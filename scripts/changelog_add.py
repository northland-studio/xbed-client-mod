#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""把一条变更条目插入 CHANGELOG.md 的 [Unreleased] 对应分组（供 commit-step.sh 调用）。

用法: changelog_add.py "<type>(<scope>): <摘要>" "<条目文本>"
"""

import pathlib
import re
import sys

TYPE_SECTION = {
    'feat': 'Added',
    'fix': 'Fixed',
    'perf': 'Changed',
    'refactor': 'Changed',
    'style': 'Changed',
    'revert': 'Removed',
    'docs': 'Docs',
    'test': 'Tests',
    'ci': 'CI',
    'build': 'Build',
    'chore': 'Chore',
}

CHANGELOG = pathlib.Path('CHANGELOG.md')


def main() -> int:
    if len(sys.argv) < 3:
        print('用法: changelog_add.py "<commit msg>" "<entry>"', file=sys.stderr)
        return 2

    msg, entry = sys.argv[1], sys.argv[2]
    m = re.match(r'^([A-Za-z]+)(\([^)]*\))?!?:', msg.strip())
    change_type = m.group(1).lower() if m else 'chore'
    section = TYPE_SECTION.get(change_type, 'Changed')

    if not CHANGELOG.exists():
        print('CHANGELOG.md 不存在', file=sys.stderr)
        return 1

    lines = CHANGELOG.read_text(encoding='utf-8').splitlines()

    try:
        start = next(i for i, line in enumerate(lines)
                     if line.strip().startswith('## [Unreleased]'))
    except StopIteration:
        print('CHANGELOG.md 缺少 "## [Unreleased]" 段落', file=sys.stderr)
        return 1

    end = len(lines)
    for i in range(start + 1, len(lines)):
        if lines[i].startswith('## '):
            end = i
            break

    bullet = '- ' + entry.strip()
    if bullet in (line.strip() for line in lines[start:end]):
        print('条目已存在，跳过 changelog 写入')
        return 0

    heading = '### ' + section
    for i in range(start + 1, end):
        if lines[i].strip().lower() == heading.lower():
            j = i + 1
            while j < end and lines[j].strip() == '':
                j += 1
            lines.insert(j, bullet)
            break
    else:
        k = end
        while k > start + 1 and lines[k - 1].strip() == '':
            k -= 1
        block = ['', heading, '', bullet]
        if k < len(lines):
            block.append('')
        lines[k:k] = block

    CHANGELOG.write_text('\n'.join(lines) + '\n', encoding='utf-8')
    print('CHANGELOG: [%s] %s' % (section, entry))
    return 0


if __name__ == '__main__':
    sys.exit(main())
