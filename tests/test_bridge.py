import sys
import unittest
from pathlib import Path
from unittest.mock import Mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "Android/app/src/main/python"))
from app_bot import AppBot, NeedHuman, RunCancelled


class BridgeTests(unittest.TestCase):
    def setUp(self):
        self.bot = AppBot.__new__(AppBot)
        self.bot.actual_w, self.bot.actual_h = 1400, 630
        self.bridge = self.bot.bridge = Mock()
        self.bridge.isCancelled.return_value = False
        self.bridge.isGameForeground.return_value = True

    def test_cancel_blocks_tap(self):
        self.bridge.isCancelled.return_value = True
        with self.assertRaises(RunCancelled):
            self.bot.tap(100, 100, wait=0)
        self.bridge.tap.assert_not_called()

    def test_foreground_check_failure_blocks_tap(self):
        self.bridge.isGameForeground.side_effect = RuntimeError()
        self.bot.need_human = Mock(side_effect=NeedHuman("test"))
        with self.assertRaises(NeedHuman):
            self.bot.tap(100, 100, wait=0)
        self.bridge.tap.assert_not_called()

    def test_scaled_tap(self):
        self.bot.tap(1400, 630, wait=0)
        self.bridge.tap.assert_called_once_with(700, 315)

    def test_swipe_clamped_to_display(self):
        self.bot.swipe(-10, -10, 2800, 1260, wait=0)
        self.bridge.swipe.assert_called_once_with(0, 0, 1399, 629, 500)
