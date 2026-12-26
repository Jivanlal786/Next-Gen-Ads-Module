"""Lists what SonarQube Cloud found, most serious first. The project is public, so it needs no token.

Usage: sonar_findings.py pullRequest=12, or sonar_findings.py branch=main
"""
import json
import sys
import urllib.parse
import urllib.request

PROJECT = "Jivanlal786_Next-Gen-Ads-Module"
SEVERITIES = ["BLOCKER", "HIGH", "MEDIUM", "LOW", "INFO"]
where = dict([sys.argv[1].split("=", 1)])


def ask(path, **parameters):
    query = urllib.parse.urlencode({**parameters, **where})
    with urllib.request.urlopen(f"https://sonarcloud.io/api/{path}?{query}", timeout=30) as answer:
        return json.load(answer)


def place(finding):
    return f"{finding['component'].split(':')[-1]}:{finding.get('line', 0)}"


gate = ask("qualitygates/project_status", projectKey=PROJECT)["projectStatus"]
print(f"### SonarQube quality gate: {gate['status']}\n")
for condition in gate["conditions"]:
    print(f"- {condition['status']}: {condition['metricKey']} = {condition.get('actualValue')}")

issues = ask("issues/search", componentKeys=PROJECT, resolved="false", ps=500)
lines = []
for issue in issues["issues"]:
    for impact in issue.get("impacts", []):
        text = f"{impact['severity']} {impact['softwareQuality']} {issue['rule']} {place(issue)} {issue['message']}"
        lines.append((SEVERITIES.index(impact["severity"]), text))
hotspots = ask("hotspots/search", projectKey=PROJECT, status="TO_REVIEW", ps=500)["hotspots"]
lines += [(0, f"HOTSPOT {spot['securityCategory']} {place(spot)} {spot['message']}") for spot in hotspots]

print(f"\nOpen findings: {issues['total']}, security hotspots to review: {len(hotspots)}\n\n```")
print("\n".join(text for _, text in sorted(lines)) or "None.")
print("```")
