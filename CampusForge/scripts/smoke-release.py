"""Check a running CampusForge release with two disposable demo accounts."""

import argparse
from http import HTTPStatus
import json
import re
import secrets
from urllib.error import HTTPError
from urllib.parse import urljoin
from urllib.request import Request, urlopen


def smoke(base):
    def request(path, expected=HTTPStatus.OK, *, method="GET", payload=None, token=None):
        headers = {}
        if token:
            headers["Authorization"] = f"Bearer {token}"
        if payload is not None:
            headers["Content-Type"] = "application/json"
        target = Request(urljoin(base, path), headers=headers, method=method,
                         data=None if payload is None else json.dumps(payload).encode())
        try:
            response = urlopen(target, timeout=12)
        except HTTPError as error:
            response = error
        with response:
            if response.status != expected:
                raise RuntimeError(f"{method} {path}: expected {expected}, got {response.status}")
            data = response.read()
            content_type = response.headers.get_content_type()
            if content_type == "application/json" or content_type.endswith("+json"):
                data = json.loads(data)
            return data, response.headers

    home, headers = request("/")
    if not isinstance(home, bytes) or b"CampusForge" not in home:
        raise RuntimeError("The release did not serve the frontend")
    if "default-src 'self'" not in headers.get("Content-Security-Policy", ""):
        raise RuntimeError("The production content security policy was missing")
    assets = re.findall(rb'(?:src|href)="(/assets/[^"]+\.(?:js|css))"', home)
    if len(assets) < 2:
        raise RuntimeError("The release did not reference its frontend assets")
    for asset in assets:
        request(asset.decode())
    health, _ = request("/actuator/health")
    if health["status"] != "UP":
        raise RuntimeError("CampusForge is not healthy")
    request("/api/v1/me/profile", HTTPStatus.UNAUTHORIZED)

    run_id = secrets.token_hex(5)
    password = secrets.token_urlsafe(24)

    def account(name):
        credentials = {"email": f"release-{name}-{run_id}@example.test", "password": password}
        request("/api/v1/auth/register", HTTPStatus.CREATED, method="POST", payload=credentials)
        login, _ = request("/api/v1/auth/login", method="POST", payload=credentials)
        return login["accessToken"]

    owner, applicant = account("owner"), account("applicant")
    projects = "/api/v1/projects"
    repo_url = "https://github.com/example/release-demo"
    draft, _ = request(projects, HTTPStatus.CREATED, method="POST", token=owner, payload={
        "title": f"Release smoke {run_id}",
        "description": "A disposable project for verifying the release candidate.",
        "capacity": 3,
        "repositoryUrl": repo_url + "/",
        "roles": [{"title": "Developer", "slots": 1}],
        "requiredSkills": ["TypeScript"],
    })
    project = f"{projects}/{draft['id']}"
    request(project, HTTPStatus.NOT_FOUND, token=applicant)
    request(project, method="PATCH", token=owner, payload={"status": "OPEN"})
    published, _ = request(project, token=applicant)
    if published["repositoryUrl"] != repo_url:
        raise RuntimeError("The saved GitHub repository link was missing")
    request(project, HTTPStatus.FORBIDDEN, method="PATCH", token=applicant, payload={"repositoryUrl": ""})
    request(project, HTTPStatus.BAD_REQUEST, method="PATCH", token=owner,
            payload={"repositoryUrl": "https://github.com.example.test/example/project"})

    request(f"{project}/tasks", HTTPStatus.NOT_FOUND, token=applicant)
    application, _ = request(f"{project}/applications", HTTPStatus.CREATED, method="POST", token=applicant,
                             payload={"pitch": "I can add frontend tests.", "roleOpeningId": draft["roles"][0]["id"]})
    request(f"{project}/applications/{application['id']}", method="PATCH", token=owner,
            payload={"status": "ACCEPTED"})
    request(f"{project}/tasks", token=applicant)
    request(f"{project}/tasks", HTTPStatus.CREATED, method="POST", token=applicant,
            payload={"title": "Check the release"})
    notifications, _ = request("/api/v1/me/notifications", token=applicant)
    if not any(item["type"] == "APPLICATION_ACCEPTED" for item in notifications["items"]):
        raise RuntimeError("The accepted applicant did not receive a notification")
    print("Release smoke passed: site, health, auth, GitHub link, membership, tasks, and notification.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", help="Base URL of a disposable release test instance")
    smoke(parser.parse_args().base)
