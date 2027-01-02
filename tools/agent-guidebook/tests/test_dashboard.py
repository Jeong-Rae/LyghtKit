import json
import sqlite3
import tempfile
import unittest
from pathlib import Path

import dashboard


class DashboardTest(unittest.TestCase):
    def test_report_combines_old_and_new_records_without_exposing_session_ids(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "guidebook.db"
            db = sqlite3.connect(path)
            at = "2027-01-01T00:00:00.123456789Z"
            db.execute("CREATE TABLE provision (session_id, guideline_id, provided_at)")
            db.executemany(
                "INSERT INTO provision VALUES ('private-session', ?, ?)",
                [(item, at) for item in ["old", "</script>", "new"]],
            )
            db.commit()
            self.assertNotIn(b"private-session", dashboard.report(path))
            db.execute("CREATE TABLE guidebook_activity (session_id, origin, occurred_at, guideline_ids)")
            db.executemany(
                "INSERT INTO guidebook_activity VALUES ('private-session', ?, ?, ?)",
                [("BASH", at, '["new"]'), ("APPLY_PATCH", at, "[]")],
            )
            db.commit()
            db.close()
            html = dashboard.report(path).decode()
            self.assertNotIn("private-session", html)
            payload = html.split('id="data">', 1)[1].split("</script>", 1)[0]
            events = json.loads(payload)["events"]
            self.assertEqual([event[2:] for event in events], [
                ["BASH", ["new"]], ["APPLY_PATCH", []], ["UNKNOWN", ["old", "</script>"]]
            ])
            self.assertEqual(len({event[1] for event in events}), 1)

    def test_missing_database_is_not_created(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "missing.db"
            with self.assertRaises(sqlite3.OperationalError):
                dashboard.report(path)
            self.assertFalse(path.exists())
