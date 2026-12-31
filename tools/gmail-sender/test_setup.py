"""setup.py connect without a network, a key or a database. Run: python -m unittest discover tools/gmail-sender"""
import importlib.util
import os
import sys
import types
import unittest
from pathlib import Path
from unittest import mock

spec = importlib.util.spec_from_file_location("gmail_setup", Path(__file__).with_name("setup.py"))
gmail = importlib.util.module_from_spec(spec)
spec.loader.exec_module(gmail)


class FakeDatabase:
    """Answers like psycopg, with one of the two names in Vault already."""

    def __init__(self):
        self.settings, self.calls = None, []

    def connect(self, **settings):
        self.settings = settings
        return self

    def __enter__(self):
        return self

    def __exit__(self, *_):
        return False

    def execute(self, sql, params):
        self.calls.append((sql, params))
        known = sql.startswith("select id") and params == ("gmail_sender_url",)
        return types.SimpleNamespace(fetchone=lambda: ("id-1",) if known else None)


class Connect(unittest.TestCase):
    def test_saves_the_address_and_the_key_with_the_migration_runners_settings(self):
        db = FakeDatabase()
        env = {"SUPABASE_DB_HOST": "db.example.test", "SUPABASE_DB_USER": "u", "SUPABASE_DB_PASSWORD": "p",
               "SUPABASE_DB_PORT": "5432", "SUPABASE_DB_NAME": "postgres"}
        with mock.patch.dict(sys.modules, {"psycopg": types.SimpleNamespace(connect=db.connect)}), \
                mock.patch.dict(os.environ, env):
            gmail.connect("https://script.example.test/exec", "test-key")
        self.assertEqual(db.settings["host"], "db.example.test")
        self.assertEqual([call for call in db.calls if not call[0].startswith("select id")], [
            ("select vault.update_secret(%s, %s)", ("id-1", "https://script.example.test/exec")),
            ("select vault.create_secret(%s, %s)", ("test-key", "gmail_sender_secret"))])


if __name__ == "__main__":
    unittest.main()
