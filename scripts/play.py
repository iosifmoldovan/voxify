#!/usr/bin/env python3
"""Sends the bundle to Google Play. Usage: play.py bundle.aab [track]. The key of the service account is in PLAY_ACCOUNT.

Google wants the first bundle to be uploaded by hand in Play Console; after that this script can do it.
"""
import json, os, pathlib, sys
import requests
from google.auth.transport.requests import Request
from google.oauth2 import service_account

APP = "ro.voxify.app"
bundle, track = sys.argv[1], sys.argv[2] if len(sys.argv) > 2 else "internal"
account = service_account.Credentials.from_service_account_info(json.loads(os.environ["PLAY_ACCOUNT"]), scopes=["https://www.googleapis.com/auth/androidpublisher"])
account.refresh(Request())
head = {"Authorization": f"Bearer {account.token}"}
base = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{APP}/edits"

def call(method, url, **more):
    answer = requests.request(method, url, headers=head | more.pop("headers", {}), timeout=600, **more)
    if not answer.ok:
        raise RuntimeError(f"{answer.status_code}: {answer.text[:1500]}")
    return answer.json()

def send(status):
    """A change is seen by nobody until it is committed, so a failed one leaves nothing behind."""
    edit = call("POST", base, json={})["id"]
    upload = base.replace("/androidpublisher/v3", "/upload/androidpublisher/v3")
    with open(bundle, "rb") as file:
        code = call("POST", f"{upload}/{edit}/bundles?uploadType=media", data=file, headers={"Content-Type": "application/octet-stream"})["versionCode"]
    store = pathlib.Path(__file__).parent.parent / "store"
    notes = [{"language": l, "text": (store / l / "whatsnew.txt").read_text().strip()} for l in ("ro-RO", "en-US")]
    call("PUT", f"{base}/{edit}/tracks/{track}", json={"track": track, "releases": [{"versionCodes": [str(code)], "status": status, "releaseNotes": notes}]})
    call("POST", f"{base}/{edit}:commit")
    print(f"Version {code} is on the track {track} ({status}).")

try:
    send("completed")
except RuntimeError as problem:
    # Until the app is set up in Play Console, only drafts are taken; they are then sent out by hand.
    if "draft" not in str(problem).lower():
        raise
    send("draft")
