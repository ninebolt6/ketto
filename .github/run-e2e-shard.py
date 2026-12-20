import argparse
import os
from pathlib import Path
from xml.etree import ElementTree


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("shard", type=int, choices=range(1, 5))
    parser.add_argument("gradle_args", nargs=argparse.REMAINDER)
    args = parser.parse_args()
    methods = set()
    for report in Path("build/test-results/e2eTest").glob("TEST-*.xml"):
        for case in ElementTree.parse(report).iter("testcase"):
            method = case.attrib["name"]
            if method.endswith(")"):
                method = method.rsplit("(", 1)[0]
            methods.add((case.attrib["classname"], method))

    selected = sorted(methods)[args.shard - 1 :: 4]
    if not selected:
        raise SystemExit(f"No E2E methods discovered for shard {args.shard}")
    command = ["./gradlew", "e2eTest", *args.gradle_args]
    for classname, method in selected:
        print(f"Shard {args.shard}: {classname}.{method}", flush=True)
        command.extend(("--tests", f"{classname}.{method}"))
    os.execv(command[0], command)


if __name__ == "__main__":
    main()
