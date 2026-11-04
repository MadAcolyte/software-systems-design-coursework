"""Configuration tests only: never start the backend or call real providers."""
import importlib.util
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch


LAUNCHER_PATH = Path(__file__).resolve().parents[2] / ".mvp-local" / "run_real_mvp.py"
SPEC = importlib.util.spec_from_file_location("run_real_mvp", LAUNCHER_PATH)
launcher = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(launcher)


class RealMvpEnvironmentTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory(prefix="mvp environment ")
        self.addCleanup(self.directory.cleanup)
        self.root = Path(self.directory.name)
        self.environ_patch = patch.dict(os.environ, {}, clear=True)
        self.environ_patch.start()
        self.addCleanup(self.environ_patch.stop)
        self.root_patch = patch.object(launcher, "ROOT", self.root)
        self.root_patch.start()
        self.addCleanup(self.root_patch.stop)
        self.saved_patch = patch.object(launcher, "load_saved_gmail_credentials", return_value={})
        self.saved_credentials = self.saved_patch.start()
        self.addCleanup(self.saved_patch.stop)

    def write_env(self, text, filename=".env"):
        path = self.root / filename
        path.write_text(text, encoding="utf-8")
        return path

    def test_terminal_values_override_dotenv_without_modifying_parent_environment(self):
        self.write_env("GEMINI_API_KEY=file-value\nGEMINI_MODEL=file-model\n")
        os.environ["GEMINI_API_KEY"] = "terminal-value"

        environment = launcher.build_environment()

        self.assertEqual("terminal-value", environment["GEMINI_API_KEY"])
        self.assertEqual("file-model", environment["GEMINI_MODEL"])
        self.assertNotIn("GEMINI_MODEL", os.environ)

    def test_dotenv_is_optional_and_defaults_to_real_mode(self):
        environment = launcher.build_environment()
        self.assertEqual("real", environment["MVP_PROVIDER_MODE"])
        self.assertNotIn("GMAIL_CLIENT_ID", environment)

    def test_literal_quotes_comments_and_windows_paths(self):
        path = self.write_env(r'''# Comment
export GEMINI_API_KEY="a=b#$value" # Keep the literal dollar sign.
MVP_DB_PASSWORD='pa$$#word'
GMAIL_CLIENT_ID_FILE=C:\private folder\client-id.txt
GEMINI_MODEL=model-id # A comment.
''')
        settings = launcher.read_env_file(path)
        self.assertEqual("a=b#$value", settings["GEMINI_API_KEY"])
        self.assertEqual("pa$$#word", settings["MVP_DB_PASSWORD"])
        self.assertEqual(r"C:\private folder\client-id.txt", settings["GMAIL_CLIENT_ID_FILE"])
        self.assertEqual("model-id", settings["GEMINI_MODEL"])

    def test_complete_environment_credentials_skip_windows_store(self):
        for name in launcher.GMAIL_SETTINGS:
            os.environ[name] = "terminal-credential"
        environment = launcher.build_environment()
        self.saved_credentials.assert_not_called()
        self.assertEqual("terminal-credential", environment["GMAIL_CLIENT_ID"])

    def test_credential_file_paths_skip_windows_store(self):
        for name in launcher.GMAIL_SETTINGS:
            os.environ[name + "_FILE"] = "private credential.txt"
        launcher.build_environment()
        self.saved_credentials.assert_not_called()

    def test_saved_credentials_only_fill_missing_entries(self):
        os.environ["GMAIL_CLIENT_ID"] = "terminal-client"
        os.environ["GMAIL_CLIENT_SECRET_FILE"] = "private secret.txt"
        self.saved_credentials.return_value = {
            "client_id": "saved-client", "client_secret": "saved-secret",
            "sender_token": "saved-sender", "report_token": "saved-reporter",
        }
        environment = launcher.build_environment()
        self.assertEqual("terminal-client", environment["GMAIL_CLIENT_ID"])
        self.assertNotIn("GMAIL_CLIENT_SECRET", environment)
        self.assertEqual("saved-sender", environment["GMAIL_SENDER_REFRESH_TOKEN"])
        self.assertEqual("saved-reporter", environment["GMAIL_REPORT_REFRESH_TOKEN"])

    def test_explicit_missing_env_file_fails_before_saved_credentials_are_read(self):
        with self.assertRaisesRegex(launcher.ConfigurationError, "--env-file"):
            launcher.build_environment(Path("missing.env"))
        self.saved_credentials.assert_not_called()

    def test_invalid_entries_never_echo_the_value(self):
        for entry in ('bad key=private-secret', 'MVP_DB_PASSWORD="private-secret',
                      'GEMINI_API_KEY="private-secret" trailing', 'private-secret'):
            with self.subTest(entry=entry):
                path = self.write_env(entry)
                with self.assertRaises(launcher.ConfigurationError) as result:
                    launcher.read_env_file(path)
                self.assertNotIn("private-secret", str(result.exception))

    def test_missing_optional_oauth_helper_allows_psd1_fallback(self):
        self.saved_patch.stop()
        self.assertEqual({}, launcher.load_saved_gmail_credentials())

    def test_main_forwards_paths_flags_environment_and_child_exit_code(self):
        self.write_env("MVP_TEST_RECIPIENT=recipient@example.invalid\n", "private environment.env")
        with patch.object(launcher.subprocess, "call", return_value=17) as call:
            exit_code = launcher.main([
                "--env-file", "private environment.env", "--config", "private settings.psd1", "--check-gemini",
            ])
        command = call.call_args.args[0]
        self.assertEqual(17, exit_code)
        self.assertIn("-PreferEnvironment", command)
        self.assertIn("-PrepareRecipient", command)
        self.assertIn("-CheckGemini", command)
        self.assertIn(str(self.root / "private settings.psd1"), command)
        self.assertEqual(self.root, call.call_args.kwargs["cwd"])
        self.assertEqual("recipient@example.invalid", call.call_args.kwargs["env"]["MVP_TEST_RECIPIENT"])
        self.assertNotIn("recipient@example.invalid", command)


if __name__ == "__main__":
    unittest.main()
