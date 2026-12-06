#!/usr/bin/env python3
"""P0-B 无头录制验收断言。

读取 run/xbed/testmode/report.json 与 run/replay_recordings/recording/ 下的产物，
校验「三场比赛 → 三份独立 .mcpr」以及每份切片可独立解析。

失败时以非零码退出，并打印人可读的原因。
"""
import json
import os
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REPORT = os.path.join(ROOT, "run", "xbed", "testmode", "report.json")
RECORDING_DIR = os.path.join(ROOT, "run", "replay_recordings", "recording")

def fail(msg):
    print("::error::" + msg)
    sys.exit(1)

def main():
    if not os.path.isfile(REPORT):
        fail("没有找到测试报告: %s（客户端可能未启动或崩溃）" % REPORT)

    with open(REPORT, "r", encoding="utf-8") as fh:
        report = json.load(fh)

    print(json.dumps(report, indent=2, ensure_ascii=False))

    if report.get("result") != "ok":
        fail("测试模式结果不是 ok：%s" % report.get("result"))

    tasks = report.get("tasks", [])
    if len(tasks) != 3:
        fail("期望 3 场任务，实际 %d 场" % len(tasks))

    expected = ["test-m1", "test-m2", "test-m3"]
    for task, match_id in zip(tasks, expected):
        if task.get("matchId") != match_id:
            fail("任务顺序/ID 不符：期望 %s，实际 %s" % (match_id, task.get("matchId")))
        if task.get("quality") != "FULL":
            fail("%s 采集质量为 %s，期望 FULL" % (match_id, task.get("quality")))
        path = task.get("replayPath")
        if not path or not os.path.isfile(path):
            fail("%s 没有绑定回放文件" % match_id)
        if task.get("markerStart", -1) < 0 or task.get("markerEnd", -1) <= task.get("markerStart", -1):
            fail("%s 标记区间非法: %s..%s" % (match_id, task.get("markerStart"), task.get("markerEnd")))

        # 每份切片必须能独立打开，且带有正向时长
        try:
            with zipfile.ZipFile(path) as zf:
                meta = json.loads(zf.read("metaData.json").decode("utf-8"))
                names = zf.namelist()
        except Exception as exc:  # noqa: BLE001
            fail("%s 的 .mcpr 无法解析: %s" % (match_id, exc))
        if "recording.tmcpr" not in names:
            fail("%s 的 .mcpr 缺少 recording.tmcpr" % match_id)
        if int(meta.get("duration", -1)) <= 0:
            fail("%s 的 .mcpr duration 非法: %s" % (match_id, meta.get("duration")))

    # 文件层面再核一次：三份互不相同的文件，且都在 recording/ 目录内
    paths = [t["replayPath"] for t in tasks]
    if len(set(paths)) != 3:
        fail("三场比赛绑定到了重复的回放文件")
    for p in paths:
        if os.path.dirname(os.path.abspath(p)) != os.path.abspath(RECORDING_DIR):
            fail("回放不在 recording/ 目录: %s" % p)

    print("P0-B 断言全部通过：3 场比赛 → 3 份独立且可解析的 .mcpr")

if __name__ == "__main__":
    main()
