"""Prints how many unit tests ran and how much of the module they cover. Fails when a report is missing."""
import glob
import sys
import xml.etree.ElementTree as ET

suites = [ET.parse(f).getroot() for f in glob.glob("ads/build/test-results/testDebugUnitTest/*.xml")]
reports = glob.glob("ads/build/reports/coverage/test/debug/**/*.xml", recursive=True)
if not suites or not reports:
    sys.exit(f"Missing: {len(suites)} test results, coverage reports: {reports}")

total = {key: sum(int(s.get(key, 0)) for s in suites) for key in ("tests", "failures", "errors", "skipped")}
print("### Unit tests of the module\n")
print(", ".join(f"{key}: {count}" for key, count in total.items()) + "\n")
for counter in ET.parse(reports[0]).getroot().findall("counter"):
    if counter.get("type") in ("LINE", "BRANCH"):
        covered, missed = int(counter.get("covered")), int(counter.get("missed"))
        print(f"- {counter.get('type').lower()} coverage: {100 * covered / (covered + missed):.1f} %")

missed_by_file = {}
for package in ET.parse(reports[0]).getroot().findall("package"):
    for source in package.findall("sourcefile"):
        for counter in source.findall("counter"):
            if counter.get("type") == "LINE":
                missed_by_file[source.get("name")] = (int(counter.get("missed")), int(counter.get("covered")))
print("\nMost untested lines:\n")
for name, (missed, covered) in sorted(missed_by_file.items(), key=lambda item: -item[1][0])[:40]:
    print(f"- {name}: {missed} of {missed + covered}")
print(f"\nReport: {reports[0]}")
