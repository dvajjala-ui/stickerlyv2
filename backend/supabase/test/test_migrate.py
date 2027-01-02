"""migrate.py without a database: order, once each, and refusing an edited file. Run: python -m unittest test_migrate"""
import importlib.util
import os
import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest.mock import MagicMock, patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from migrate import MIGRATIONS, connection_settings, pending, with_dotenv  # noqa: E402


class Migrate(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.folder = Path(folder.name)

    def test_files_apply_in_order_once_and_an_edited_one_is_refused(self):
        (self.folder / "002_b.sql").write_text("select 2;", encoding="utf-8")
        (self.folder / "001_a.sql").write_text("select 1;", encoding="utf-8")
        todo = pending({}, self.folder)
        self.assertEqual([name for name, _, _ in todo], ["001_a.sql", "002_b.sql"])
        self.assertEqual([name for name, _, _ in pending({todo[0][0]: todo[0][1]}, self.folder)], ["002_b.sql"])
        with self.assertRaisesRegex(RuntimeError, "changed after it was applied"):
            pending({"001_a.sql": "0" * 64}, self.folder)

    def test_the_real_folder_starts_with_the_core(self):
        self.assertEqual([name for name, _, _ in pending({}, MIGRATIONS)][:2],
                         ["20261105000001_core.sql", "20261105000002_pack_versions.sql"])

    def test_settings_come_from_the_environment_then_the_file(self):
        with self.assertRaisesRegex(RuntimeError, "SUPABASE_DB_HOST"):
            connection_settings({})
        file = self.folder / ".env"
        file.write_text('# note\nSUPABASE_DB_HOST=file\nSUPABASE_DB_USER="u"  # who\nSUPABASE_DB_PASSWORD=p\nSUPABASE_DB_NAME=\n', encoding="utf-8")
        settings = connection_settings(with_dotenv({"SUPABASE_DB_HOST": "environment"}, file))
        self.assertEqual((settings["host"], settings["user"], settings["dbname"]), ("environment", "u", "postgres"))

    def test_gmail_vault_setup_can_run_from_the_database_repo(self):
        setup_file = Path(__file__).resolve().parents[3] / "tools" / "gmail-sender" / "setup.py"
        spec = importlib.util.spec_from_file_location("gmail_setup", setup_file)
        setup = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(setup)
        connection = MagicMock()
        connection.__enter__.return_value = connection
        connection.execute.return_value.fetchone.side_effect = [("existing",), None]
        driver = types.SimpleNamespace(connect=MagicMock(return_value=connection))
        env = {"SUPABASE_DB_HOST": "example.invalid", "SUPABASE_DB_PORT": "5432", "SUPABASE_DB_NAME": "postgres",
               "SUPABASE_DB_USER": "fixture", "SUPABASE_DB_PASSWORD": "fixture"}
        with patch.dict(os.environ, env, clear=True), patch.dict(sys.modules, {"psycopg": driver}):
            setup.connect("https://script.google.com/macros/s/fixture/exec", "fixture")
        driver.connect.assert_called_once_with(host="example.invalid", port=5432, dbname="postgres", user="fixture",
                                               password="fixture", sslmode="require", connect_timeout=15)
        statements = [call.args[0] for call in connection.execute.call_args_list]
        self.assertIn("vault.update_secret", statements[1])
        self.assertIn("vault.create_secret", statements[3])


if __name__ == "__main__":
    unittest.main()
