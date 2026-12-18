import contextlib
import io
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "Android/app/src/main/python"))
import blue_star_auto as bot


class DaemonTimeTests(unittest.TestCase):
    def test_invalid_time_stops_before_initialization(self):
        for value in ("25:00", "12:60", "-1:00", "abc", "", "12:30:00"):
            with self.subTest(value=value), patch.object(bot, "BlueStarBot") as factory, \
                    patch.object(sys, "argv", ["bot", "--daemon=" + value]), \
                    contextlib.redirect_stderr(io.StringIO()) as errors:
                with self.assertRaises(SystemExit) as result:
                    bot.main()
                self.assertEqual(result.exception.code, 2)
                self.assertIn("HH:MM", errors.getvalue())
                factory.assert_not_called()

    def test_valid_times_and_default(self):
        for args, expected in [([], "04:10"), (["00:00"], "00:00"),
                               (["23:59"], "23:59"), (["4:10"], "4:10")]:
            with self.subTest(args=args), patch.object(bot, "BlueStarBot"), \
                    patch.object(sys, "argv", ["bot", "--daemon", *args]), \
                    patch.object(bot, "next_daily_time", side_effect=KeyboardInterrupt) as schedule:
                with self.assertRaises(KeyboardInterrupt):
                    bot.main()
                schedule.assert_called_once_with(expected)
