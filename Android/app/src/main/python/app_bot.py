"""把 ADB 控制层替换成 App 内的无障碍桥，自动化流程仍复用原脚本。"""

from __future__ import annotations

import io
import time
import traceback
from datetime import datetime

import numpy as np
from PIL import Image

import blue_star_auto as base
from blue_star_auto import BlueStarBot, NeedHuman, OcrItem, RunCancelled

REF_W, REF_H = 2800, 1260


class AppBot(BlueStarBot):
    def __init__(self, engine, bridge):
        super().__init__(
            ocr_engine=engine,
            resume_hint="处理完回到蓝色 App 点「继续未完成任务」即可，会跳过已完成任务；如果这一项不想做了，可以点「跳过卡住的任务」。",
            failure_title="蓝色需要你接管",
        )
        self.bridge = bridge
        self.actual_w = REF_W
        self.actual_h = REF_H

    # ------------------------------------------------------------------ bridge helpers
    def _check_cancel(self):
        if self.bridge.isCancelled():
            raise RunCancelled()

    def _refresh_state(self):
        try:
            if self.status == "running":
                self.bridge.setState("运行中：" + self.progress_line())
            elif self.status == "failed":
                reason = self.failure or "需要人工处理"
                self.bridge.setState("需要你接管：" + reason)
            elif self.status == "done":
                self.bridge.setState("今日已完成")
            elif self.status == "cancelled":
                self.bridge.setState("已停止")
            else:
                self.bridge.setState("空闲")
        except Exception:
            pass

    def _save_state(self):
        super()._save_state()
        self._refresh_state()

    def log(self, message: str):
        super().log(message)
        try:
            self.bridge.addLog(f"[{datetime.now():%H:%M:%S}] {message}")
        except Exception:
            pass

    def notify(self, title: str, message: str):
        try:
            self.bridge.notify(title, message)
        except Exception as exc:
            self.log(f"发送通知失败: {exc!r}")

    # ------------------------------------------------------------------ OCR
    def ocr(self, image: np.ndarray, crop=None, scale: float = 1.0) -> list[OcrItem]:
        target = image
        ox, oy = 0, 0
        if crop is not None:
            x1, y1, x2, y2 = crop
            target = image[y1:y2, x1:x2]
            ox, oy = x1, y1
        if scale != 1.0:
            h, w = target.shape[:2]
            target = np.array(
                Image.fromarray(target).resize(
                    (max(1, int(w * scale)), max(1, int(h * scale))),
                    Image.Resampling.LANCZOS,
                )
            )
        result = self.ocr_engine(target)
        data = result.to_json() if hasattr(result, "to_json") else (result or [])
        items: list[OcrItem] = []
        for entry in data or []:
            box = entry.get("box")
            text = entry.get("txt", "")
            score = float(entry.get("score", 0.0))
            if not box or not str(text).strip():
                continue
            xs = [p[0] / scale + ox for p in box]
            ys = [p[1] / scale + oy for p in box]
            x1, y1, x2, y2 = min(xs), min(ys), max(xs), max(ys)
            items.append(
                OcrItem(
                    text=str(text).strip(),
                    cx=int((x1 + x2) / 2),
                    cy=int((y1 + y2) / 2),
                    box=(int(x1), int(y1), int(x2), int(y2)),
                    score=score,
                )
            )
        return items

    # ------------------------------------------------------------------ device layer
    def check_device(self):
        if not self.bridge.serviceReady():
            raise RuntimeError("无障碍服务未开启")

    def screenshot(self) -> np.ndarray:
        self._check_cancel()
        path = self.bridge.captureToFile()
        with Image.open(str(path)) as image:
            image = image.convert("RGB")
            self.actual_w, self.actual_h = image.size
            if image.size != (REF_W, REF_H):
                image = image.resize((REF_W, REF_H), Image.Resampling.LANCZOS)
            arr = np.array(image)
        self._last_image = arr
        return arr

    def _foreground_check(self):
        if not self._game_foreground():
            pkg = ""
            try:
                pkg = str(self.bridge.currentPackage())
            except Exception:
                pass
            self.need_human(
                "游戏不在前台，脚本已停止，没有操作其他应用"
                + (f"（当前前台：{pkg}）" if pkg else "")
            )

    def tap(self, x: int, y: int, wait: float = 0.25):
        self._check_cancel()
        self._foreground_check()
        ax = int(round(x * self.actual_w / REF_W))
        ay = int(round(y * self.actual_h / REF_H))
        ax = max(0, min(self.actual_w - 1, ax))
        ay = max(0, min(self.actual_h - 1, ay))
        self.bridge.tap(ax, ay)
        if wait:
            time.sleep(wait)

    def swipe(self, x1, y1, x2, y2, duration_ms=500, wait: float = 0.5):
        self._check_cancel()
        self._foreground_check()
        def sx(v):
            return max(0, min(self.actual_w - 1, int(round(v * self.actual_w / REF_W))))
        def sy(v):
            return max(0, min(self.actual_h - 1, int(round(v * self.actual_h / REF_H))))
        self.bridge.swipe(sx(x1), sy(y1), sx(x2), sy(y2), int(duration_ms))
        if wait:
            time.sleep(wait)

    def long_press_drag(self, x1: int, y1: int, x2: int, y2: int, hold_ms: int = 950, move_ms: int = 750, wait: float = 0.6):
        self._check_cancel()
        self._foreground_check()
        sx = lambda v: max(0, min(self.actual_w - 1, int(round(v * self.actual_w / REF_W))))
        sy = lambda v: max(0, min(self.actual_h - 1, int(round(v * self.actual_h / REF_H))))
        self.bridge.longPressDrag(sx(x1), sy(y1), sx(x2), sy(y2), int(hold_ms), int(move_ms))
        if wait:
            time.sleep(wait)

    def keyevent(self, key: str, wait: float = 0.5):
        self._check_cancel()
        self._foreground_check()
        if str(key) in ("4", "KEYCODE_BACK"):
            self.bridge.back()
        else:
            raise RuntimeError(f"App 不支持按键: {key}")
        if wait:
            time.sleep(wait)

    def press_back(self):
        self.keyevent("4", wait=0.8)

    def _game_foreground(self) -> bool:
        try:
            return bool(self.bridge.isGameForeground())
        except Exception:
            return False

    def launch_game(self, restart: bool = True):
        self._check_cancel()
        self.log("准备启动游戏")
        if not self.bridge.launchGame():
            self.need_human("没有安装《蓝色星原：旅谣》，或系统不允许启动游戏")
        time.sleep(4)
        self.log("等待游戏启动")
        try:
            self.bridge.setPhase("launch")
        except Exception:
            pass
        deadline = time.time() + 420
        last_text = ""
        while time.time() < deadline:
            self._check_cancel()
            res = self.read()
            last_text = res.text
            if "进入游戏" in res.text:
                btn = res.find_one("进入游戏")
                if btn is not None:
                    self.log("点击进入游戏")
                    self.tap(btn.cx, btn.cy, wait=3)
                    time.sleep(8)
                    continue
            if "开始旅程" in res.text:
                self.log("点击开始旅程")
                self.tap(1400, 958, wait=3)
                time.sleep(12)
                continue
            if "UID" in res.text:
                self.log("游戏已进入可操作界面")
                try:
                    self.bridge.onGameReady()
                except Exception as exc:
                    self.log(f"通知游戏就绪失败: {exc!r}")
                return
            if "需要更新" in res.text and "确定" in res.text:
                btn = res.find_one("确定", exact=True)
                if btn is not None:
                    self.log("确认游戏资源更新")
                    self.tap(btn.cx, btn.cy, wait=3)
                    time.sleep(8)
                    continue
            if "发生错误" in res.text or ("更新" in res.text and "确认" in res.text):
                self.need_human("游戏启动时出现更新/错误弹窗，需要手动处理")
            time.sleep(6)
        snippet = " ".join(last_text.split())[:60]
        self.need_human(
            "等待游戏启动超时，需要人工检查登录/更新/网络"
            + (f"（最后画面文字：{snippet}）" if snippet else "（最后画面没有可读文字）")
        )
