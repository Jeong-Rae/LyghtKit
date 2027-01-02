"""Read Guidebook activity locally or export a self-contained HTML report."""

import argparse
import json
import os
import sqlite3
from collections import defaultdict
from contextlib import closing
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path


def history(db):
    # Each session receives an ID at most once. Do not count its provision twice.
    events = []
    recorded = set()
    sessions = {}

    def add(at, session, origin, ids):
        timestamp = datetime.fromisoformat(at).timestamp()
        alias = sessions.setdefault(session, f"S{len(sessions) + 1:04}")
        events.append([int(timestamp * 1000), alias, origin, ids])

    db.execute("BEGIN")
    tables = {row[0] for row in db.execute("SELECT name FROM sqlite_master WHERE type='table'")}
    if "guidebook_activity" in tables:
        for at, session, origin, raw in db.execute(
            "SELECT occurred_at, session_id, origin, guideline_ids FROM guidebook_activity ORDER BY rowid"
        ):
            ids = json.loads(raw)
            add(at, session, origin, ids)
            recorded.update((session, item) for item in ids)

    legacy = defaultdict(list)
    if "provision" in tables:
        for at, session, item in db.execute("SELECT provided_at, session_id, guideline_id FROM provision"):
            if (session, item) not in recorded:
                legacy[at, session].append(item)
    for (at, session), ids in legacy.items():
        add(at, session, "UNKNOWN", ids)
    return sorted(events, key=lambda row: row[0], reverse=True)


def report(path):
    with closing(sqlite3.connect(path.resolve().as_uri() + "?mode=ro", uri=True)) as db:
        events = history(db)
    payload = json.dumps({"now": int(datetime.now(timezone.utc).timestamp() * 1000), "events": events})
    template = Path(__file__).with_name("dashboard.html").read_text(encoding="utf-8")
    return template.replace("<!--DATA-->", payload.replace("<", r"\u003c")).encode()


def serve(path, port):
    class Handler(BaseHTTPRequestHandler):
        def do_GET(self):
            if self.path != "/" or self.headers.get("Host") != f"127.0.0.1:{self.server.server_port}":
                self.send_error(404)
                return
            try:
                body = report(path)
            except (sqlite3.Error, ValueError, OSError):
                self.send_error(503, "Cannot read Guidebook history")
                return
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Frame-Options", "DENY")
            self.send_header("Cross-Origin-Resource-Policy", "same-origin")
            self.end_headers()
            self.wfile.write(body)

    with HTTPServer(("127.0.0.1", port), Handler) as server:
        print(f"http://127.0.0.1:{server.server_port}/", flush=True)
        server.serve_forever()


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--db", type=Path, default=Path.home() / ".adaptive-guidebook/adaptive-guidebook.db")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--port", type=int, default=8790)
    mode.add_argument("--export", type=Path, help="Create a new HTML file")
    args = parser.parse_args()
    try:
        if args.export:
            body = report(args.db)
            os.umask(0o077)
            with args.export.open("xb") as output:
                output.write(body)
        else:
            serve(args.db, args.port)
    except KeyboardInterrupt:
        pass
    except (sqlite3.Error, OSError, ValueError) as error:
        parser.error(str(error))
