#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
蓝色星原：旅谣 - ADB 日常自动脚本

功能：
  1. 家园中枢一键收取
  2. 栗栗花小铺购买金麦种子 / 月麻种子（当天限购，已售罄跳过）
  3. 种子仓库手动排序（长按拖动）
  4. 日常委托·结晶萃取 IV 自动清体力：
     够三倍就三倍领取，不够三倍就两倍，不够两倍就一倍；
     连一倍都不够用凝萃原初水滴，绝不使用红色秘虹晶
  5. 日常活跃：领取已完成任务奖励和宝箱，进度到 100 即完成
  6. 任何条件失败：立即停手、发系统通知、保存进度；接管后重跑可继续

只通过 ADB 截图 + 点击工作，不修改游戏数据。
用法：
  python3 blue_star_auto.py
  python3 blue_star_auto.py --tasks buy,plant,stamina
  python3 blue_star_auto.py --tasks all --no-restart
  python3 blue_star_auto.py --daemon 04:10
"""
from __future__ import annotations

import argparse
import io
import json
import re
import shlex
import subprocess
import time
from dataclasses import dataclass, field
from datetime import datetime, timedelta
from pathlib import Path
from typing import Iterable, Optional

import numpy as np
from PIL import Image

try:
    from rapidocr_onnxruntime import RapidOCR
except Exception as exc:  # pragma: no cover
    RapidOCR = None
    _rapidocr_import_error = exc

PKG = "com.manjuu.promilia"
SCREEN_W = 2800
SCREEN_H = 1260

# 页面上通用按钮。布局基于 2800x1260 横屏。
X_CLOSE = (2600, 66)
HOME_HUB_X = (2600, 66)
SCENE_LEAVE_HOUSE = (503, 331)
CONFIRM_POPUP = (1811, 817)
MENU_SPIRAL = (230, 68)

# 主菜单图标
MENU_ACTIVITY = (2308, 92)
MENU_HOME_HUB = (930, 1180)
MENU_HOME = (1177, 1181)
MENU_COMMISSION = (2349, 938)
MENU_HANDBOOK = (2122, 92)  # 主菜单右上「游记」图标

# 普罗米利亚游记页面底部页签
HANDBOOK_TAB_REWARD = (1098, 1217)
HANDBOOK_TAB_TASK = (1627, 1217)

# 家园中枢
HUB_BASKET = (669, 748)
HUB_RANCH_BASKET = (2302, 960)
HUB_FARM = (1754, 1157)
FARM_SEED_MANAGE = (2310, 1204)
SEED_ONE_CLICK_ADD = (2539, 1103)
# 种子仓库队列：行优先，1-6 在上排，7-12 在下排（参考分辨率 2800x1260）
SEED_QUEUE_COLS = (835, 1061, 1288, 1514, 1740, 1965)
SEED_QUEUE_ROWS = (405, 640)
SEED_QUEUE_SLOTS = tuple((x, y) for y in SEED_QUEUE_ROWS for x in SEED_QUEUE_COLS)
# 种子仓库：每个槽位左上角「−」按钮相对槽位中心的偏移；底部背包最左侧种子位置
SEED_MINUS_OFFSET = (-80, -30)
INVENTORY_SEED_ANCHOR = (490, 1060)
# 商店种子（作物在前，果树种子固定排在最后）
SHOP_SEED_ORDER = (
    "月麻种子",
    "金麦种子",
    "新月薯种子",
    "丰盈玉米种子",
    "脆心红萝种子",
    "红茄种子",
    "糖心包菜种子",
    "狼椒种子",
    "水灵瓜种子",
    "金沙南瓜种子",
    "派派种子",
    "云棉种子",
    "因子果树种子",
    "源脉果树种子",
    "星语果树种子",
)

# 家园林
NPC_SEED_SHOP = (1738, 595)
JOYSTICK_FORWARD_RIGHT = ((655, 910), (760, 820), 1200)

# 种子小铺
SHOP_MAX = (2376, 1024)
SHOP_BUY_ALL = (2308, 1153)
SHOP_GRID_UP = ((500, 900), (500, 300), 500)
SHOP_GRID_DOWN = ((500, 300), (500, 550), 500)

# 委托
COMMISSION_DAILY = (1838, 847)
STAGE_CRYSTAL = (867, 780)
STAGE_TAB_BASIC = (867, 1179)
STAGE_DIFFICULTY_4 = (2288, 413)
STAGE_DIFFICULTY_1 = (2001, 413)
STAGE_SINGLE = (2437, 997)
STAGE_START = (2138, 1172)
# 日常委托底部页签 / 左、中、右三个基础委托卡的兜底点击坐标
COMMISSION_TAB_BASE = (867, 1179)
COMMISSION_TAB_WEAPON = (1940, 1135)
STAGE_BASE_CARDS = {
    "银光闪闪": (470, 780),
    "结晶萃取": STAGE_CRYSTAL,
    "千锤百炼": (1250, 760),
}
BASE_QUESTS = ("银光闪闪", "结晶萃取", "千锤百炼")
WEAPON_QUESTS = (
    "苍雷之卫",
    "烈炎之佑",
    "常青之庇",
    "湍流之守",
    "丘薮之睡",
    "长风之护",
    "厚岩之盾",
    "严冬之屏",
    "日月之捍",
    "急炽之御",
)
AUTO_BATTLE = (2612, 80)
AUTO_BATTLE_GEAR = (2501, 85)
# 自动战斗开启时，自动战斗按钮左侧会出现齿轮设置图标。
# 模板取自 1300x585 参考画面中齿轮区域（31x31 灰度）。
AUTO_BATTLE_GEAR_TEMPLATE_B64 = "MCosJR0hGDJJU1dRRT85NTxHTFBSUEo7FRsrGxYbHzAsJx8fKEJUWEUxKSUfJx8hJyYtR2CAbjgYGR0kIB8wKh0cLj5SSj0tIiQnIRsYGh4eHiYwbXFPJRQdJxoeKyMYJ0RQQyoeIiQlJiMfIR0YHSEcFipDUEEnHiAZHh4cJUBORCsjJSwqIiEjHyIaFRwfICUbJkNSPyUcJB8UIDxSRCQbJCcoKSIeJFpFIxUcGRciJxssR0w0GyAfGi5KSy8WHyQfIyoeJ1C8lk4bGyIfISYbHzBMSSQaICY8TDohHSImKTxEMVm408yMQjQ/NiYnJyMiR1s3IiEjUEclGiMlJCnEybjA1NTNzby/yoktKCojNDVUSh8iKVA/IhwiGS8sts3XxKuFlavQ1syHLycmICYtT1UuIDJSMh0gISAsJK/axHItKC9EicnPkCQmKy8iJEJYMB48VCgbIyEhL0O0xWosGyYVGDaezqItGRopGR0yVzYbQ1UjGyUhJGCj3spDHiMdGyEdbtXQmkshIRshI1FEG0ZUJB4jIVWj3tOsOigbISopIEnJ0dKFMhsgJBtLTR1EUichHh8weL3RsUcmFRsdGB9n18qoVxwUGxshUUofQlAqIxseHiVawM9qLyMmHx8kmNelMxkVKiYYL1k6IDVLOh8aHyIoKrrDxmQoJyE0f8rShR8jHRwlIzpUNR0zTUIjGiYkIy7UztG+poSTtNHX0pQiICQkHyVIUicdLElLLBslJh0zy8vIw9bX2cq6wM6WJiEoKBksVkkcHiM7TjsgHCYfIk9DT1W6xtKUT0RHOSUkICQhPFY5HB8bKUlLLxsfKCwqHSgdX8mnTBcfHhgeIxUiOFBJJSEgHB87T0EqKCUZIh4oLRtzSiIfHhkkJyAYLE1VNhoiICQeKD9JQiooJC4kHC8dKh4aJiIdJyIiMEFPQSQeICEsIhksSVI/KiMeKx4aLRUqIRojISEkKEhRRykaJyAhKyYfHiw+V0o2JiMmJSEkIyEdHCAoL11QPCsgHiEkHy8wKCAjLEdVXFA6KSMiGRgZICw8SlNGOy0kISEhIR4yNjAlICMiNUpUU05KSEA/QEZNUVBMLSYfHiIkIBwbMTQwKigqIiMnM0JNT0xST0tJRTwuIyMgHiAkJSAbGzAwLi0vMjArJSEhJCovLSomJCMjIiAiISIjJCMgHhsyMC4tLzEwLi0qJB8fIRoaGhscHyMlICAgICAgHx4ZNDIvLS8xNzMzNjUtJSAiIyMkIyMiIickIiMlJSMhHg=="
_AUTO_GEAR_TEMPLATE = None

# 活跃度宝箱 (阈值, x, y)
ACTIVITY_CHESTS = [
    (20, 1003, 1120),
    (40, 1310, 1120),
    (60, 1617, 1120),
    (80, 1924, 1120),
    (100, 2231, 1120),
]

LOOT_POPUP_TEXTS = ("获得", "点击下方空白处关闭")
LOG_DIR = Path(__file__).resolve().parent / "logs"
STATE_PATH = Path(__file__).resolve().parent / "promilia_state.json"
TASK_LABELS = {
    "home": "家园收取",
    "buy": "买菜",
    "plant": "种菜",
    "stamina": "清体力",
    "handbook": "游记手册",
    "activity": "日常活跃",
}


class NeedHuman(RuntimeError):
    """遇到必须由玩家处理的条件。脚本会停手、发通知并退出，不再做任何输入。"""

    pass


class RunCancelled(RuntimeError):
    """用户在 App 里按了停止。"""

    pass


def _norm_ocr(text: str) -> str:
    """去掉 OCR 文本里的空白和装饰符号，便于匹配卡片/标题文字。"""
    return re.sub(r"[\s·•・．.。\-_—|:：]+", "", text or "")


@dataclass
class OcrItem:
    text: str
    cx: int
    cy: int
    box: tuple[int, int, int, int]
    score: float = 0.0

    @property
    def x1(self):
        return self.box[0]

    @property
    def y1(self):
        return self.box[1]

    @property
    def x2(self):
        return self.box[2]

    @property
    def y2(self):
        return self.box[3]


@dataclass
class OcrResult:
    image: np.ndarray
    items: list[OcrItem] = field(default_factory=list)

    @property
    def text(self) -> str:
        return " ".join(i.text for i in self.items)

    def has(self, word: str) -> bool:
        return word in self.text

    def find_all(self, word: str, region=None, exact=False):
        out = []
        for item in self.items:
            matched = item.text == word if exact else word in item.text
            if not matched:
                continue
            if region and not (
                region[0] <= item.cx <= region[2] and region[1] <= item.cy <= region[3]
            ):
                continue
            out.append(item)
        return out

    def find_one(self, word: str, region=None, exact=False):
        found = self.find_all(word, region=region, exact=exact)
        if not found:
            return None
        # 精确匹配优先，其次识别分数高、靠上的
        found.sort(key=lambda i: (i.text != word, -i.score, i.cy))
        return found[0]


class BlueStarBot:
    def __init__(
        self,
        serial: Optional[str] = None,
        verbose: bool = True,
        ocr_engine=None,
        resume_hint: str = "处理后告诉我“继续”或重跑同一命令，会跳过已完成任务继续做。",
        failure_title: str = "蓝色星原脚本需要你接管",
    ):
        if ocr_engine is None:
            if RapidOCR is None:
                raise RuntimeError(
                    "缺少 RapidOCR，请先执行: pip install rapidocr_onnxruntime"
                ) from _rapidocr_import_error
            ocr_engine = RapidOCR()
        self.serial = serial
        self.verbose = verbose
        self.ocr_engine = ocr_engine
        self.resume_hint = resume_hint
        self.failure_title = failure_title
        LOG_DIR.mkdir(parents=True, exist_ok=True)
        self.started_at = datetime.now()
        self.log_path = LOG_DIR / f"run-{self.started_at.strftime('%Y%m%d-%H%M%S')}.log"
        self._last_image = None
        # 断点/进度信息，用于失败通知和接管后继续
        self.day = self.game_day()
        self.tasks: list[str] = []
        self.completed: list[str] = []
        self.current_task: Optional[str] = None
        self.current_step = ""
        self.status = "idle"
        self.failure = ""
        self.seeds_bought = False

    # ------------------------------------------------------------------ state/progress
    @staticmethod
    def game_day() -> str:
        """游戏每天 04:00 换日，用 04:00 前的 4 小时仍算前一天。"""
        return (datetime.now() - timedelta(hours=4)).strftime("%Y-%m-%d")

    def _save_state(self):
        data = {
            "day": self.day,
            "tasks": self.tasks,
            "completed": self.completed,
            "current_task": self.current_task,
            "current_step": self.current_step,
            "status": self.status,
            "failure": self.failure,
            "seeds_bought": self.seeds_bought,
            "updated": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
        }
        try:
            STATE_PATH.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding="utf-8")
        except Exception:
            pass

    def _load_state(self, requested_tasks: list[str], fresh: bool):
        self.tasks = list(requested_tasks)
        self.completed = []
        self.current_task = None
        self.current_step = ""
        self.status = "idle"
        self.failure = ""
        self.seeds_bought = False
        if fresh or not STATE_PATH.exists():
            return
        try:
            data = json.loads(STATE_PATH.read_text(encoding="utf-8"))
        except Exception:
            return
        if data.get("day") != self.game_day():
            return
        if data.get("status") == "done" and set(requested_tasks).issubset(set(data.get("completed", []))):
            # 同一天重新运行，已经全部完成了也继续跳过
            pass
        self.completed = [t for t in data.get("completed", []) if t in TASK_LABELS]
        self.current_task = data.get("current_task")
        self.current_step = data.get("current_step", "")
        self.status = data.get("status", "idle")
        self.failure = data.get("failure", "")
        self.seeds_bought = bool(data.get("seeds_bought", False))

    def set_step(self, step: str):
        self.current_step = step
        self._save_state()

    def progress_line(self) -> str:
        done = "、".join(TASK_LABELS.get(t, t) for t in self.completed) or "无"
        current = TASK_LABELS.get(self.current_task, self.current_task or "无")
        extra = f"（{self.current_step}）" if self.current_step else ""
        pending = [
            TASK_LABELS.get(t, t)
            for t in self.tasks
            if t not in self.completed and t != self.current_task
        ]
        tail = f"；后续：{'、'.join(pending)}" if pending else ""
        return f"已完成：{done}；当前：{current}{extra}{tail}"

    # ------------------------------------------------------------------ fail fast / notification
    def notify(self, title: str, message: str):
        """发系统通知。只发通知，不点游戏画面。"""
        try:
            shell_cmd = (
                "cmd notification post -S bigtext -t "
                + shlex.quote(title)
                + " promilia-bot "
                + shlex.quote(message)
            )
            self._cmd(["shell", shell_cmd], check=False, text=True, timeout=15)
        except Exception as exc:
            self.log(f"发送通知失败: {exc!r}")

    def need_human(self, reason: str):
        """条件失败：发通知、保存进度、停止一切输入。"""
        if getattr(self, "_soft_need_human", False):
            self.log(f"可跳过步骤失败：{reason}")
            raise NeedHuman(reason)
        if self.status != "failed":
            self.status = "failed"
            self.failure = reason
            self._save_state()
            self.log(f"需要人工接管：{reason} | {self.progress_line()}")
            try:
                image = self.screenshot()
                Image.fromarray(image).save(LOG_DIR / "last_failure.png")
            except Exception:
                pass
            message = (
                f"{reason}\n{self.progress_line()}\n"
                f"脚本已停手，不会再操作游戏。{self.resume_hint}"
            )
            self.notify(self.failure_title, message)
        raise NeedHuman(reason)

    # ------------------------------------------------------------------ adb
    def _cmd(self, args: Iterable[str], timeout=30, check=True, text=False):
        cmd = ["adb"]
        if self.serial:
            cmd += ["-s", self.serial]
        cmd += list(args)
        try:
            proc = subprocess.run(
                cmd,
                stdout=subprocess.PIPE,
                stderr=subprocess.PIPE,
                timeout=timeout,
                check=False,
                text=text,
            )
        except subprocess.TimeoutExpired:
            self.log(f"ADB 超时: {' '.join(cmd)}")
            raise
        if check and proc.returncode != 0:
            err = proc.stderr if text else proc.stderr.decode("utf-8", "ignore")
            raise RuntimeError(f"ADB 失败 ({proc.returncode}): {' '.join(cmd)}: {err[:500]}")
        return proc

    def log(self, message: str):
        line = f"[{datetime.now().strftime('%H:%M:%S')}] {message}"
        print(line, flush=True)
        with self.log_path.open("a", encoding="utf-8") as f:
            f.write(line + "\n")

    def check_device(self):
        proc = self._cmd(["devices"], check=False, text=True)
        lines = [l for l in proc.stdout.splitlines() if "\t" in l]
        usable = [l for l in lines if l.split("\t")[1].strip() == "device"]
        if not usable:
            raise RuntimeError(
                "没有可用的 ADB 设备。请在手机上允许 USB/无线调试授权，或检查 adb devices。"
            )

    def _game_foreground(self) -> bool:
        try:
            proc = self._cmd(
                ["shell", "dumpsys window | grep -E 'mCurrentFocus' | head -1"],
                check=False,
                text=True,
                timeout=10,
            )
            return PKG in (proc.stdout or "")
        except Exception:
            return False

    def _in_foreground(self):
        """任何点击/按键前确认游戏在前台；否则停手并通知。"""
        if not self._game_foreground():
            self.need_human("游戏不在前台，脚本已停止，没有操作其他应用")

    def tap(self, x: int, y: int, wait: float = 0.25):
        self._in_foreground()
        self._cmd(["shell", "input", "tap", str(int(x)), str(int(y))])
        if wait:
            time.sleep(wait)

    def swipe(self, x1, y1, x2, y2, duration_ms=500, wait: float = 0.5):
        self._in_foreground()
        self._cmd(
            [
                "shell",
                "input",
                "swipe",
                str(int(x1)),
                str(int(y1)),
                str(int(x2)),
                str(int(y2)),
                str(int(duration_ms)),
            ]
        )
        if wait:
            time.sleep(wait)

    def long_press_drag(self, x1: int, y1: int, x2: int, y2: int, hold_ms: int = 950, move_ms: int = 750, wait: float = 0.6):
        self._in_foreground()
        self._cmd(
            [
                "shell",
                "input",
                "draganddrop",
                str(int(x1)),
                str(int(y1)),
                str(int(x2)),
                str(int(y2)),
                str(int(hold_ms + move_ms)),
            ]
        )
        if wait:
            time.sleep(wait)

    def keyevent(self, key: str, wait: float = 0.5):
        self._in_foreground()
        self._cmd(["shell", "input", "keyevent", key])
        if wait:
            time.sleep(wait)

    def screenshot(self) -> np.ndarray:
        proc = self._cmd(["exec-out", "screencap", "-p"], timeout=25, check=False)
        if proc.returncode != 0 or not proc.stdout:
            raise RuntimeError("截图失败")
        img = Image.open(io.BytesIO(proc.stdout)).convert("RGB")
        arr = np.array(img)
        self._last_image = arr
        return arr

    # ------------------------------------------------------------------ ocr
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
        result, _ = self.ocr_engine(target)
        items: list[OcrItem] = []
        for box, text, score in result or []:
            xs = [p[0] / scale + ox for p in box]
            ys = [p[1] / scale + oy for p in box]
            x1, y1, x2, y2 = min(xs), min(ys), max(xs), max(ys)
            items.append(
                OcrItem(
                    text=str(text).strip(),
                    cx=int((x1 + x2) / 2),
                    cy=int((y1 + y2) / 2),
                    box=(int(x1), int(y1), int(x2), int(y2)),
                    score=float(score),
                )
            )
        return items

    def read(self, crop=None, scale: float = 1.0) -> OcrResult:
        image = self.screenshot()
        return OcrResult(image=image, items=self.ocr(image, crop=crop, scale=scale))

    def wait_until(
        self,
        predicate,
        timeout: float = 30,
        interval: float = 2.0,
        desc: str = "",
    ) -> OcrResult:
        deadline = time.time() + timeout
        last = None
        while time.time() < deadline:
            last = self.read()
            try:
                if predicate(last):
                    return last
            except Exception:
                pass
            time.sleep(interval)
        if desc:
            self.log(f"等待超时（{desc}）: {last.text[:300] if last else '无画面'}")
        return last if last is not None else self.read()

    # ------------------------------------------------------------------ helpers
    def click_text(
        self,
        result: OcrResult,
        word: str,
        exact: bool = False,
        region=None,
        wait: float = 1.0,
    ) -> bool:
        item = result.find_one(word, region=region, exact=exact)
        if not item:
            return False
        self.log(f"点击「{word}」@({item.cx},{item.cy})")
        self.tap(item.cx, item.cy, wait=wait)
        return True

    def click_required(self, result: OcrResult, word: str, exact=False, region=None, wait=1.0):
        if not self.click_text(result, word, exact=exact, region=region, wait=wait):
            self.need_human(f"找不到「{word}」")
        return True

    @staticmethod
    def _find_label_item(result: OcrResult, label: str, region=None):
        """按去掉装饰符号后的文字精确找按钮，避免把「家园中枢」当「家园」。"""
        best = None
        for it in result.items:
            if _norm_ocr(it.text) != label:
                continue
            if region and not (
                region[0] <= it.cx <= region[2] and region[1] <= it.cy <= region[3]
            ):
                continue
            if best is None or it.score > best.score:
                best = it
        return best

    def _click_until_text(
        self, word: str, expected: str, tap_dy: int = 0, timeout: float = 15,
        attempts: int = 3, desc: str = ""
    ) -> OcrResult:
        """点击按钮并等待目标界面；点了没反应就重新读取再点，避免偶发丢点击。"""
        label = desc or expected
        last = None
        for attempt in range(attempts):
            res = self.read()
            last = res
            if res.has(expected):
                return res
            btn = self._find_label_item(res, word) or res.find_one(word)
            if btn is None:
                self.log(f"没找到「{word}」，重新读取")
                time.sleep(1.5)
                continue
            tx, ty = btn.cx, btn.cy + tap_dy
            self.log(f"点击「{word}」@({tx},{ty})")
            self.tap(tx, ty, wait=2.0)
            res = self.wait_until(
                lambda r: r.has(expected), timeout=timeout, interval=1.0, desc=label
            )
            if res.has(expected):
                return res
            last = res
            self.log(f"点击「{word}」后没有出现「{expected}」，重试（{attempt + 1}/{attempts}）")
        self.need_human(f"进入{label}失败")
        return last

    def dismiss_reward(self) -> bool:
        dismissed = False
        for _ in range(4):
            res = self.read()
            if any(t in res.text for t in LOOT_POPUP_TEXTS):
                self.log("关闭奖励弹窗")
                self.tap(1400, 1000, wait=1.0)
                dismissed = True
                continue
            # 家园收取界面 / 等级提升弹窗
            if "收获物品" in res.text:
                self.tap(2417, 230, wait=1.0)
                dismissed = True
                continue
            if "家园等级提升" in res.text:
                self.tap(2400, 1000, wait=1.0)
                dismissed = True
                continue
            # 已领取的活跃宝箱会打开右下角奖励预览，点空白处关掉
            if "奖励预览" in res.text:
                self.tap(600, 300, wait=0.8)
                dismissed = True
                continue
            break
        return dismissed

    def press_back(self):
        self.keyevent("4", wait=0.8)

    # ------------------------------------------------------------------ launch / normalize
    def launch_game(self, restart: bool = True):
        self.log("准备启动游戏")
        self._cmd(["shell", "input", "keyevent", "KEYCODE_WAKEUP"], check=False, text=True)
        self._cmd(["shell", "wm", "dismiss-keyguard"], check=False, text=True)
        if restart:
            self._cmd(["shell", "am", "force-stop", PKG], check=False, text=True)
            time.sleep(1)
        self._cmd(
            [
                "shell",
                "monkey",
                "-p",
                PKG,
                "-c",
                "android.intent.category.LAUNCHER",
                "1",
            ],
            check=False,
            text=True,
        )
        self.log("等待游戏启动")
        deadline = time.time() + 240
        while time.time() < deadline:
            res = self.read()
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
                return
            if "发生错误" in res.text or ("更新" in res.text and "确认" in res.text):
                self.need_human("游戏启动时出现更新/错误弹窗，需要手动处理")
            time.sleep(6)
        self.need_human("等待游戏启动超时，需要人工检查登录/更新/网络")

    def to_main_menu(self, timeout: float = 300) -> bool:
        """从已知界面返回主菜单。遇到未知界面或需要选择的弹窗，不猜测、不点击，直接通知。"""
        deadline = time.time() + timeout
        unknown_since = None
        while time.time() < deadline:
            res = self.read()
            t = res.text
            # 已经是主菜单
            if (
                "家园中枢" in t
                and "成就" in t
                and ("任务" in t or "编队" in t)
                and "建筑管理" not in t
            ):
                self.log("已到主菜单")
                return True

            # 恢复体力弹窗：只按取消，绝不能误点购买
            if "恢复原初之流" in t:
                if "取消" in t:
                    self.click_text(res, "取消", exact=True, wait=1.5)
                    continue
                self.need_human("恢复原初之流界面没有找到取消按钮")

            # 宝箱结算必须由玩家选择倍率；脚本不会在这里猜
            if "领取结算" in t or "不领取结算" in t or "可能获得的奖励如下" in t:
                self.need_human("宝箱结算界面还没有处理，需要你选择领取倍率")

            # 奖励预览、获得弹窗
            if "奖励预览" in t:
                self.tap(600, 300, wait=1.0)
                continue
            if "点击下方空白处关闭" in t:
                self.tap(1400, 1000, wait=1.0)
                continue

            # 种子仓库/耕作小屋/家园中枢/活跃/关卡/委托/活动
            if "种子仓库" in t:
                self.tap(*X_CLOSE, wait=1.5)
                continue
            if "耕作小屋" in t and "种子管理" in t:
                self.tap(2588, 75, wait=1.5)
                continue
            if "建筑管理" in t and "家园中枢" in t:
                self.tap(*HOME_HUB_X, wait=1.5)
                continue
            if "日常活跃" in t or "周常活跃" in t:
                self.tap(*X_CLOSE, wait=1.5)
                continue
            if "普罗米利亚游记" in t or "游记等级" in t:
                self.tap(*X_CLOSE, wait=1.5)
                continue
            if "基础材料" in t and "单人挑战" in t:
                self.tap(*X_CLOSE, wait=1.5)
                continue
            if "地区委托" in t and "星协集会" in t:
                self.tap(*X_CLOSE, wait=1.5)
                continue
            if "观测前瞻" in t or "启行福利指南" in t or "新露的赠礼" in t:
                self.tap(*X_CLOSE, wait=1.5)
                continue

            # 战斗结算页：只是点返回，不涉及倍率和体力
            if ("返回" in t and ("再次挑战" in t or "结算" in t)) or "ATTLERESULTS" in t:
                item = res.find_one("返回")
                if item:
                    self.tap(item.cx, item.cy, wait=2.0)
                    continue
                self.need_human("战斗结算页找不到返回按钮")

            # 商店/栗栗花交互：都是已知界面，先关商店再关对话
            if "对话" in t and "栗栗花小铺" in t:
                self.log("关闭栗栗花对话菜单")
                self.press_back()
                time.sleep(1)
                continue
            if "全部购买" in t or "本日限购" in t or ("栗栗花小铺" in t and "对话" not in t and "栗栗花" not in t):
                self.log("关闭种子小铺")
                self.tap(*X_CLOSE, wait=1.5)
                continue

            # 家园确认框
            if "是否要离开家园" in t:
                if not self.click_text(res, "确认", wait=1.0):
                    self.need_human("离开家园确认框找不到确认按钮")
                time.sleep(15)
                continue
            if "是否要进入家园" in t:
                if "取消" in t:
                    self.click_text(res, "取消", wait=1.0)
                    continue
                self.need_human("进入家园确认框未处理")

            # 家园 3D 场景：点房子图标离开
            if "星临者的家园" in t and "耕作模式" in t:
                self.log("离开家园场景")
                self.tap(*SCENE_LEAVE_HOUSE, wait=1.5)
                continue

            # 战斗过程中（包括“打开宝箱，领取任务奖励”）脚本不接管，交给玩家
            if "UID" in t and any(k in t for k in ("挑战目标", "击败敌人", "自动战斗中")):
                self.need_human("当前仍在战斗中，脚本已停手")
            # 主世界 HUD
            if "UID" in t and "星临者的家园" in t and "耕作模式" not in t:
                self.log("从主世界打开主菜单")
                self.tap(*MENU_SPIRAL, wait=1.8)
                continue
            if "UID" in t and "星临者的家园" not in t:
                # 世界 HUD 的另一种画面（不在家园时）
                self.log("从主世界打开主菜单")
                self.tap(*MENU_SPIRAL, wait=1.8)
                continue

            # 标题界面
            if "开始旅程" in t:
                self.tap(1400, 958, wait=3)
                time.sleep(10)
                continue

            # 加载中、黑屏、转场等：只等待读取，绝不按键
            if unknown_since is None:
                unknown_since = time.time()
                self.log("界面暂未识别，等待中（不做任何操作）")
            elif time.time() - unknown_since > 180:
                self.need_human("界面无法识别，脚本已停手")
            time.sleep(2)
        self.need_human("返回主菜单超时，脚本已停手")
        return False

    # ------------------------------------------------------------------ home
    def claim_home(self):
        self.log("===== 家园收取 =====")
        self.to_main_menu()
        self.set_step("打开家园中枢")
        res = self.read()
        self.click_required(res, "家园中枢", wait=2.0)
        res = self.wait_until(
            lambda r: r.has("建筑管理") and r.has("家园中枢"), timeout=20, desc="家园中枢"
        )
        if not (res.has("建筑管理") and res.has("家园中枢")):
            self.need_human("进入家园中枢失败")
        # 收取两个篮子
        for name, pos in (("主篮子", HUB_BASKET), ("牧场篮子", HUB_RANCH_BASKET)):
            self.set_step(f"点击{name}")
            self.log(f"点击{name} @{pos[0]},{pos[1]}")
            self.tap(*pos, wait=2.0)
            self.dismiss_reward()
            time.sleep(1.0)
        self.set_step("返回主菜单")
        self.tap(*X_CLOSE, wait=2.0)
        self.dismiss_reward()
        res = self.wait_until(lambda r: r.has("家园中枢") and r.has("成就"), timeout=15, desc="主菜单")
        if not (res.has("家园中枢") and res.has("成就")):
            self.need_human("家园收取后没有回到主菜单")

    # ------------------------------------------------------------------ seeds
    def _find_seed_card(self, res: OcrResult, word: str):
        # 只找店铺左侧的卡片名称，避免误点右侧详情
        candidates = [
            i
            for i in res.find_all(word)
            if i.cx < 1100 and 250 < i.cy < 1150
        ]
        if not candidates:
            return None
        candidates.sort(key=lambda i: (i.cy, i.cx))
        return candidates[0]

    def _shop_menu_from_ocr(self, res: OcrResult) -> bool:
        """识别互动菜单并点“栗栗花小铺”。

        菜单一般有三行：对话 / 栗栗花小铺 / 栗栗花。OCR 经常识别不到“对话”，
        所以用“栗栗花小铺”和它下方约 60~130px 的“栗栗花”来确认是菜单而不是头顶名牌。
        """
        top = [
            it for it in res.find_all("栗栗花小铺") if it.cx > 1450
        ]
        bottoms = [it for it in res.find_all("栗栗花") if it.cx > 1450]
        if not top or not bottoms:
            return False
        candidates = []
        for t in top:
            for b in bottoms:
                if abs(t.cx - b.cx) <= 220 and 55 <= b.cy - t.cy <= 135:
                    candidates.append((t, b))
                    break
        if not candidates:
            # 有“对话”时无条件按菜单处理
            if res.find_one("对话", exact=True):
                candidates = [(t, None) for t in top]
        if not candidates:
            return False
        # 优先选最靠下的那组（菜单通常比头顶名牌低）
        t, _ = max(candidates, key=lambda pair: pair[0].cy)
        self.log(f"点击小铺菜单 @({t.cx},{t.cy})")
        self.tap(t.cx, t.cy, wait=3)
        return True

    def _open_shop(self):
        """从家园入口沿路稍偏右走，接到对话菜单后点“栗栗花小铺”。"""
        def shop_open(r):
            return ("本日限购" in r.text or "批量购买" in r.text or "全部购买" in r.text) and (
                "栗栗花小铺" in r.text
            )

        for attempt in range(7):
            res = self.read()
            if shop_open(res):
                self.log("栗栗花小铺已打开")
                return True
            if self._shop_menu_from_ocr(res):
                continue
            self.log(f"向栗栗花方向走（{attempt + 1}/7）")
            self.swipe(450, 930, 540, 810, 600, wait=1.0)
        # 已到附近但角度不好时，转一圈视角找对话菜单
        for _ in range(8):
            res = self.read()
            if shop_open(res):
                self.log("栗栗花小铺已打开")
                return True
            if self._shop_menu_from_ocr(res):
                time.sleep(2)
                continue
            self.swipe(1400, 600, 1650, 600, 300, wait=0.8)
        self.need_human("没有找到/打开栗栗花小铺，角色位置或对话菜单不对")
        return False

    def _shop_scroll_top(self):
        """小步回滚到顶部，避免一次滑得太狠越过目标卡片。"""
        for _ in range(16):
            self.swipe(500, 420, 500, 620, 350, wait=0.25)

    def _shop_list_sig(self, image):
        import cv2
        h, w = image.shape[:2]
        crop = image[int(280*h/1260):int(1160*h/1260), int(160*w/2800):int(1080*w/2800)]
        gray = cv2.cvtColor(crop, cv2.COLOR_RGB2GRAY)
        return cv2.resize(gray, (80, 120))

    def _shop_find_seed_visible(self, word: str):
        """小步往下找，列表不动就掉头往上找，避免反复扫同一个位置。"""
        import cv2
        prev = None
        for _ in range(22):
            res = self.read()
            card = self._find_seed_card(res, word)
            if card is not None and 250 < card.cy <= 860:
                return res, card
            sig = self._shop_list_sig(res.image)
            if prev is not None and float(cv2.absdiff(prev, sig).mean()) < 2.0:
                break
            prev = sig
            self.swipe(500, 620, 500, 470, 400, wait=0.7)
        prev = None
        for _ in range(18):
            res = self.read()
            card = self._find_seed_card(res, word)
            if card is not None and 250 < card.cy <= 860:
                return res, card
            sig = self._shop_list_sig(res.image)
            if prev is not None and float(cv2.absdiff(prev, sig).mean()) < 2.0:
                break
            prev = sig
            self.swipe(500, 470, 500, 620, 400, wait=0.7)
        return None, None

    def _shop_scroll_to(self, word: str):
        return self._shop_find_seed_visible(word)

    def _card_sold_out(self, res: OcrResult, card: OcrItem) -> bool:
        for sold in res.find_all("售罄"):
            if abs(sold.cx - card.cx) <= 170 and card.cy - 260 <= sold.cy <= card.cy + 80:
                return True
        return False

    def _seed_limit_zero(self, res: OcrResult) -> bool:
        """本日/永久限购显示为 0 时（部分售罄卡片没有“售罄”文字）也视为售罄。"""
        return re.search(r"限购\s*[:：]?\s*0(?:\D|$)", res.text) is not None

    def _shop_buy(self, word: str, card: OcrItem | None = None) -> bool:
        res = self.read()
        if card is None:
            card = self._find_seed_card(res, word)
        if card is None:
            self.need_human(f"商店里找不到「{word}」卡片")
        if self._card_sold_out(res, card):
            self.log(f"「{word}」今天已售罄，跳过")
            return False
        self.log(f"选择种子卡「{word}」")
        # 点图标中部，不要点到卡片下沿或购买切换条。
        tap_y = min(1060, card.cy + 80)
        self.tap(card.cx, tap_y, wait=1.4)
        res = self.read()
        def panel_has_word(r):
            return any(word in it.text for it in r.items if it.cx > 1200)
        if not panel_has_word(res):
            # 部分页面点击文字区域不会选中，再点一次图标中心
            self.tap(card.cx, tap_y, wait=1.4)
            res = self.read()
        if not panel_has_word(res):
            if "售罄" in res.text or self._seed_limit_zero(res):
                self.log(f"「{word}」已售罄，跳过")
                return False
            self.need_human(f"点击「{word}」后没有出现对应购买面板")
        panel_text = res.text
        if "全部购买" not in panel_text:
            # 售罄/限购为 0 时详情页仍会打开，但购买按钮消失；OCR 对“0”和“售罄”都不稳定。
            self.log(f"「{word}」没有购买按钮（已售罄或限购为0），跳过")
            return False
        # 选最大限购
        self.tap(*SHOP_MAX, wait=0.8)
        res = self.read()
        if "全部购买" not in res.text or not panel_has_word(res):
            self.need_human(f"设置「{word}」最大数量后购买面板异常")
        self.log(f"购买 {word}（当天限购）")
        self.tap(*SHOP_BUY_ALL, wait=2.0)
        time.sleep(1)
        res = self.read()
        if "获得" not in res.text and "点击下方空白处关闭" not in res.text:
            self.need_human(f"购买「{word}」后没有出现获得奖励界面，无法确认购买成功")
        self.dismiss_reward()
        self.log(f"「{word}」购买完成")
        return True

    def _goto_home_scene(self):
        """主菜单 → 确认进入家园 → 等家园加载完成。"""
        self.to_main_menu()
        self.set_step("进入家园")
        # 主菜单如果是在家园场景里打开的，点“家园”会弹“是否要离开家园”。
        # 遇到这种状态先确认离开，回到主世界主菜单，再重新点“家园”进入。
        entered = False
        for attempt in range(4):
            res = self.read()
            home_btn = self._find_label_item(res, "家园", region=(1000, 1050, 1450, 1260))
            if home_btn is None:
                home_btn = res.find_one("家园", region=(1000, 1050, 1450, 1260))
            if home_btn is None:
                self.log("主菜单没找到「家园」入口，重新读取")
                time.sleep(1.5)
                continue
            # 主菜单按钮是“图标在上、文字在下”，点图标中心更稳
            self.log(f"点击「家园」@({home_btn.cx},{home_btn.cy - 55})")
            self.tap(home_btn.cx, home_btn.cy - 55, wait=2.0)
            res = self.wait_until(
                lambda r: r.has("是否要进入家园") or r.has("是否要离开家园"),
                timeout=6,
                interval=1.0,
                desc="进入家园确认",
            )
            if res.has("是否要进入家园"):
                self.click_required(res, "确认", wait=1.0)
                entered = True
                break
            if res.has("是否要离开家园"):
                self.log("当前已经在家园里，先确认离开，再重新进入")
                self.click_required(res, "确认", wait=1.0)
                time.sleep(15)
                self.to_main_menu()
                continue
            self.log(f"点「家园」后没有出现确认框，重试（{attempt + 1}/4）")
        if not entered:
            self.need_human("没有出现「是否要进入家园」确认框")
        self.log("等待家园加载")
        self.set_step("等待家园加载")
        res = self.wait_until(
            lambda r: r.has("耕作模式") and r.has("星临者的家园"),
            timeout=70,
            interval=3,
            desc="家园加载",
        )
        if not (res.has("耕作模式") and res.has("星临者的家园")):
            self.need_human("家园场景没有加载完成")
        time.sleep(2)

    def buy_seeds(self):
        self.log("===== 栗栗花小铺买种子 =====")
        self._goto_home_scene()
        self.set_step("寻找并打开栗栗花小铺")
        self._open_shop()
        # 两个种子都从顶部小步往下找，卡片完整露出后再买。
        self.set_step("购买金麦种子")
        self._shop_scroll_top()
        res, gold_card = self._shop_find_seed_visible("金麦种子")
        if gold_card is None:
            self.need_human("找不到金麦种子卡片")
        self._shop_buy("金麦种子", gold_card)

        self.set_step("购买月麻种子")
        res, month_card = self._shop_find_seed_visible("月麻种子")
        if month_card is None:
            self.need_human("找不到月麻种子卡片")
        self._shop_buy("月麻种子", month_card)
        self.set_step("离开家园并返回主菜单")
        self.to_main_menu()

    def _buy_shop_seed(self, word: str) -> bool:
        """在已打开的商店里按名字买一种种子；找不到/售罄/失败只记日志跳过。"""
        self.set_step(f"买种子：{word}")
        res, card = self._shop_scroll_to(word)
        if card is None:
            self.log(f"商店里没有找到「{word}」，跳过")
            return False
        if self._card_sold_out(res, card):
            self.log(f"「{word}」今日已售罄，跳过")
            return False
        try:
            return bool(self._shop_buy(word, card))
        except NeedHuman as exc:
            self.log(f"购买「{word}」失败：{exc}")
            return False

    def _shop_buy_priority(self, names):
        """去家园小铺，按顺序买优先级种子。"""
        self._goto_home_scene()
        self.set_step("寻找并打开栗栗花小铺")
        self._open_shop()
        self._shop_scroll_top()
        for word in names:
            self._buy_shop_seed(word)
        self.to_main_menu()

    def _shop_buy_all(self):
        """去家园小铺，把商店里能买的种子全买下来（果树种子排最后）。"""
        self._goto_home_scene()
        self.set_step("寻找并打开栗栗花小铺")
        self._open_shop()
        self._shop_scroll_top()
        bought = 0
        for word in SHOP_SEED_ORDER:
            if self._buy_shop_seed(word):
                bought += 1
        self.log(f"商店补买完成，共买了 {bought} 种种子")
        self.to_main_menu()

    def _seed_queue_month_index(self, image):
        """根据蓝色花/蓝色种子像素定位月麻所在的队列格（0-11），没有则返回 None。"""
        try:
            import cv2
        except Exception:
            return None
        hsv = cv2.cvtColor(image, cv2.COLOR_RGB2HSV)
        h, w = hsv.shape[:2]
        for idx, (x, y) in enumerate(SEED_QUEUE_SLOTS):
            x1 = max(0, int(x * w / 2800) - 100)
            x2 = min(w, int(x * w / 2800) + 100)
            y1 = max(0, int(y * h / 1260) - 90)
            y2 = min(h, int(y * h / 1260) + 90)
            crop = hsv[y1:y2, x1:x2]
            mask = (
                (crop[:, :, 0] >= 80)
                & (crop[:, :, 0] <= 120)
                & (crop[:, :, 1] > 70)
                & (crop[:, :, 2] > 70)
            )
            if int(mask.sum()) > 700:
                return idx
        return None

    def _inventory_month_hit(self, image):
        """在背包横条里找蓝色月麻图标，返回其中心坐标（参考分辨率），找不到返回 None。"""
        try:
            import cv2
        except Exception:
            return None
        hsv = cv2.cvtColor(image, cv2.COLOR_RGB2HSV)
        h, w = hsv.shape[:2]
        x0 = int(340 * w / 2800)
        x1 = int(2460 * w / 2800)
        y0 = int(810 * h / 1260)
        y1 = int(1195 * h / 1260)
        crop = hsv[y0:y1, x0:x1]
        mask = (
            (crop[:, :, 0] >= 80)
            & (crop[:, :, 0] <= 120)
            & (crop[:, :, 1] > 70)
            & (crop[:, :, 2] > 70)
        ).astype("uint8")
        count, labels, stats, centers = cv2.connectedComponentsWithStats(mask, 8)
        best = None
        for i in range(1, count):
            x, y, cw, ch, area = stats[i]
            if area >= 500 and ch >= 24 and cw >= 24:
                if best is None or area > best[0]:
                    best = (area, centers[i][0] + x0, centers[i][1] + y0)
        if best is None:
            return None
        return int(best[1]), int(best[2])

    def _inventory_strip_sig(self, image):
        import cv2
        h, w = image.shape[:2]
        strip = image[int(980*h/1260):int(1195*h/1260), int(350*w/2800):int(2460*w/2800)]
        return cv2.resize(strip, (120, 40))

    def _inventory_wait_stable(self):
        """等横向滚动停下来，避免截图时月麻在这个位置、手指按下去时它已经滑走。"""
        import cv2
        prev = None
        for _ in range(10):
            image = self.screenshot()
            sig = self._inventory_strip_sig(image)
            if prev is not None and float(cv2.absdiff(prev, sig).mean()) < 1.2:
                return
            prev = sig
            time.sleep(0.35)

    def _inventory_find_month(self):
        """大滑步翻背包横条，寻找月麻。返回 (x, y) 或 None。"""
        import cv2
        # 先回到最左端。背包横条需要较大的滑动距离才会翻动。
        for _ in range(4):
            self.swipe(700, 1180, 2200, 1180, 500, wait=0.45)
        prev = None
        for step in range(9):
            self._inventory_wait_stable()
            image = self.screenshot()
            hit = self._inventory_month_hit(image)
            if hit is not None:
                # 再确认一次位置没变，才交给长按拖动。
                time.sleep(0.4)
                image2 = self.screenshot()
                hit2 = self._inventory_month_hit(image2)
                if hit2 is not None and abs(hit2[0] - hit[0]) <= 25 and abs(hit2[1] - hit[1]) <= 25:
                    self.log(f"背包里找到月麻 @({hit2[0]},{hit2[1]})")
                    return hit2
                continue
            small = self._inventory_strip_sig(image)
            if prev is not None:
                diff = float(cv2.absdiff(prev, small).mean())
                if diff < 1.5:
                    break
            prev = small
            self.swipe(2100, 1180, 600, 1180, 500, wait=0.6)
        return None

    def _seed_queue_empty_indices(self, res):
        """从 OCR 的「待添加」标签定位队列空格（0-11）。"""
        found = set()
        for it in res.find_all("待添加", region=(600, 280, 2400, 900)):
            best = None
            for idx, (sx, sy) in enumerate(SEED_QUEUE_SLOTS):
                if abs(it.cx - sx) <= 180 and abs(it.cy - sy) <= 150:
                    dist = abs(it.cx - sx) + abs(it.cy - sy)
                    if best is None or dist < best[0]:
                        best = (dist, idx)
            if best is not None:
                found.add(best[1])
        return sorted(found)

    @staticmethod
    def _find_max_button(res: OcrResult):
        for it in res.items:
            if "MAX" in _norm_ocr(it.text).upper():
                return it
        return None

    def _press_seed_dialog_confirm(self, labels, res: Optional[OcrResult] = None) -> bool:
        """点弹窗里的 MAX（如果有），再点指定确认按钮。"""
        if res is None:
            res = self.read()
        mx = self._find_max_button(res)
        if mx is not None:
            self.log(f"点击「MAX」@({mx.cx},{mx.cy})")
            self.tap(mx.cx, mx.cy, wait=0.8)
        for label in labels:
            btn = res.find_one(label, exact=True)
            if btn is None:
                btn = res.find_one(label)
            if btn is not None:
                self.log(f"点击「{label}」@({btn.cx},{btn.cy})")
                self.tap(btn.cx, btn.cy, wait=1.5)
                return True
        return False

    def _seed_queue_filled_indices(self, image=None):
        """用颜色判断队列里哪些槽位已经放了种子。

        空槽位是浅米色的「待添加」描边，几乎不饱和；放入了种子后会有彩色图标。
        """
        try:
            import cv2
        except Exception:
            return []
        if image is None:
            image = self.screenshot()
        hsv = cv2.cvtColor(image, cv2.COLOR_RGB2HSV)
        h, w = hsv.shape[:2]
        filled = []
        for idx, (x, y) in enumerate(SEED_QUEUE_SLOTS):
            cx = int(x * w / 2800)
            cy = int(y * h / 1260)
            x1 = max(0, cx - int(80 * w / 2800))
            x2 = min(w, cx + int(80 * w / 2800))
            y1 = max(0, cy - int(75 * h / 1260))
            y2 = min(h, cy + int(50 * h / 1260))
            crop = hsv[y1:y2, x1:x2]
            if crop.size == 0:
                continue
            sat = crop[:, :, 1]
            val = crop[:, :, 2]
            colored = int(((sat > 80) & (val > 60) & (val < 245)).sum())
            if colored > 120:
                filled.append(idx)
        return filled

    def _withdraw_all_queue_seeds(self):
        """把种子仓库队列里所有种子逐个点左上角「−」取下来。

        取下后队列会向左补齐，所以每次都点最靠前的第一个槽位，操作次数等于占用槽位数。
        用图像判断已占用槽位，不依赖「待添加」小字 OCR；每轮后复查，避免漏点。
        """
        time.sleep(1.0)
        for pass_no in range(4):
            image = self.screenshot()
            filled = self._seed_queue_filled_indices(image)
            if not filled:
                self.log("种子仓库队列本来就是空的" if pass_no == 0 else "种子仓库队列已清空")
                return True
            if pass_no == 0:
                self.log(f"种子仓库需要取下 {len(filled)} 组种子")
            else:
                self.log(f"队列里还剩 {len(filled)} 组，继续取下")
            sx, sy = SEED_QUEUE_SLOTS[0]
            for n in range(len(filled)):
                self.tap(sx + SEED_MINUS_OFFSET[0], sy + SEED_MINUS_OFFSET[1], wait=1.2)
                self.log(f"取下第 {n + 1}/{len(filled)} 组")
            time.sleep(0.8)
        filled = self._seed_queue_filled_indices()
        if filled:
            self.need_human("种子仓库队列没有清空")
        self.log("种子仓库队列已清空")
        return True

    def _inventory_reset_left(self):
        """回到背包横条最左端。

        种子卡片本身是可拖拽的（往队列里拖），所以滑动必须从卡片之间的空隙按下。
        """
        for _ in range(3):
            cards = self._inventory_card_centers()
            if len(cards) < 2:
                break
            sx = (cards[0][0] + cards[1][0]) // 2
            sy = cards[0][1]
            self.swipe(sx, sy, 2400, sy, 600, wait=0.7)
        self._inventory_wait_stable()

    def _inventory_drag_scroll(self, right_page: bool, cards=None) -> bool:
        """从卡位空隙按下横向滑动，确认列表确实滚动。right_page=True 往右翻页。"""
        try:
            import cv2
        except Exception:
            return False
        cards = cards or self._inventory_card_centers()
        if len(cards) < 2:
            return False
        gaps = [
            ((cards[i][0] + cards[i + 1][0]) // 2, cards[i][1])
            for i in range(len(cards) - 1)
        ]
        gaps.sort(key=lambda p: p[0])
        sx, sy = gaps[-1] if right_page else gaps[0]
        ex = 550 if right_page else 2400
        before = self._inventory_strip_sig(self.screenshot())
        for dy in (0, -25, 25):
            self.swipe(sx, sy + dy, ex, sy + dy, 600, wait=0.8)
            self._inventory_wait_stable()
            after = self._inventory_strip_sig(self.screenshot())
            diff = float(cv2.absdiff(before, after).mean())
            if diff >= 1.0:
                self.log(f"背包横条已翻页（画面变化 {diff:.1f}）")
                return True
            self.log(f"背包横条没有翻动（画面变化 {diff:.1f}）")
        return False

    def _inventory_card_centers(self, image=None):
        """用背包底部白色种子卡面定位每个卡位，返回卡面点击坐标（从左到右）。"""
        try:
            import cv2
        except Exception:
            return []
        if image is None:
            image = self.screenshot()
        h, w = image.shape[:2]
        x0, x1 = int(300 * w / 2800), int(2500 * w / 2800)
        y0, y1 = int(975 * h / 1260), int(1150 * h / 1260)
        sub = image[y0:y1, x0:x1]
        mask = (sub.min(axis=2) > 200).astype("uint8") * 255
        mask = cv2.morphologyEx(mask, cv2.MORPH_OPEN, np.ones((9, 9), np.uint8))
        mask = cv2.morphologyEx(mask, cv2.MORPH_CLOSE, np.ones((15, 15), np.uint8))
        n, _labels, stats, cent = cv2.connectedComponentsWithStats(mask, 8)
        tap_y = int(round(1062 * h / 1260))
        cards = []
        for i in range(1, n):
            x, y, cw, ch, area = stats[i]
            if cw < 130 or cw > 200 or ch < 100 or ch > 160 or area < 7000:
                continue
            cx = int(round((x + cw / 2 + x0) * 2800 / w))
            cards.append((cx, tap_y))
        cards.sort()
        return cards

    def _inventory_month_card_hit(self, image, cards):
        """月麻图标带青蓝色，只在卡片图标区域内找；命中返回该卡位点击坐标。"""
        try:
            import cv2
        except Exception:
            return None
        hsv = cv2.cvtColor(image, cv2.COLOR_RGB2HSV)
        h, w = hsv.shape[:2]
        for cx, ty in cards:
            x1 = max(0, int((cx - 90) * w / 2800))
            x2 = min(w, int((cx + 90) * w / 2800))
            y1 = max(0, int(995 * h / 1260))
            y2 = min(h, int(1125 * h / 1260))
            if x2 <= x1 or y2 <= y1:
                continue
            crop = hsv[y1:y2, x1:x2]
            mask = (
                (crop[:, :, 0] >= 80)
                & (crop[:, :, 0] <= 120)
                & (crop[:, :, 1] > 70)
                & (crop[:, :, 2] > 70)
            )
            if int(mask.sum()) > 300:
                return cx, ty
        return None

    def _inventory_close_popup(self, selected_xy=None, cards=None) -> bool:
        """尝试点背包卡位间的空白关闭种子详情弹窗，返回是否已看不到弹窗。"""
        res = self.read()
        if not self._seed_popup_visible(res):
            return True
        spots = []
        cards = cards or self._inventory_card_centers()
        if len(cards) >= 2:
            gaps = [
                ((cards[i][0] + cards[i + 1][0]) // 2, cards[i][1])
                for i in range(len(cards) - 1)
            ]
            gaps.sort(key=lambda p: abs(p[0] - 1400))
            spots.extend(gaps[:2])
        if selected_xy:
            spots.append(selected_xy)
        for x, y in spots:
            self.tap(x, y, wait=1.2)
            res = self.read()
            if not self._seed_popup_visible(res):
                return True
        return False

    def _inventory_scroll_right_page(self, selected_xy=None, check_popup: bool = True) -> bool:
        """把背包横条向右翻一页（内容左移）；确实滚动了返回 True。"""
        cards = self._inventory_card_centers()
        if check_popup and self._seed_popup_visible(self.read()):
            closed = self._inventory_close_popup(selected_xy, cards)
            self.log("翻页前关闭种子详情：" + ("已关闭" if closed else "未能关闭"))
        if self._inventory_drag_scroll(True, cards):
            return True
        return self._inventory_drag_scroll(True)

    @staticmethod
    def _seed_popup_visible(res: Optional[OcrResult]) -> bool:
        """种子详情/存入弹窗是否已经显示。"""
        if res is None:
            return False
        text = _norm_ocr(res.text)
        if "存入" in text or "完美成长需水量" in text or "收获时提升品阶" in text:
            return True
        return BlueStarBot._find_max_button(res) is not None

    @staticmethod
    def _seed_popup_title(res: Optional[OcrResult]):
        """尽量从弹窗里读出种子名字，用于日志定位。"""
        if res is None:
            return None
        skip = ("种子仓库", "种子管理", "优先播种", "高星种子", "种子小铺", "种子商店")
        for it in res.items:
            t = _norm_ocr(it.text)
            if "种子" in t and len(t) <= 14 and not any(k in t for k in skip):
                return t
        return None

    def _tap_inventory_seed(self, tx: int, ty: int, timeout: float = 5.0, popup_open: bool = False):
        """点背包里的种子并等详情弹窗出现。没出现就再点一次；仍没有返回 None。

        这个详情弹窗不能靠返回键或点空白关闭，但点击另一个背包种子会直接切换。
        """
        if popup_open:
            # 弹窗开着时第一下点击会被吞掉（关弹窗），先点一下再正式点开
            self.tap(tx, ty, wait=1.0)
        for attempt in range(2):
            self.tap(tx, ty, wait=1.5)
            deadline = time.time() + timeout
            while True:
                res = self.read()
                if self._seed_popup_visible(res):
                    return res
                if time.time() >= deadline:
                    break
                time.sleep(0.4)
            self.log(
                f"点击背包种子 @({tx},{ty}) 没有弹出详情"
                + ("，再点一次" if attempt == 0 else "")
            )
        return None

    def _inventory_count_items(self, res: OcrResult):
        """背包格子下方的库存数字，用来定位每个还能存入的种子。"""
        items = []
        for it in res.items:
            compact = re.sub(r"\s+", "", it.text)
            if not compact.isdigit():
                continue
            if 350 <= it.cx <= 2420 and 1080 <= it.cy <= 1215:
                items.append(it)
        items.sort(key=lambda i: i.cx)
        return items

    @staticmethod
    def _seed_keyword(name: str) -> str:
        n = _norm_ocr(name)
        if n.endswith("种子") and len(n) > 2:
            n = n[:-2]
        return n

    @staticmethod
    def _seed_name_matches(target_keyword: str, popup_text: str, title=None) -> bool:
        """判断弹窗是不是目标种子；除精确包含外，容忍标题个别字的 OCR 误差。"""
        keyword = _norm_ocr(target_keyword)
        if not keyword:
            return False
        text = _norm_ocr(popup_text or "")
        t = _norm_ocr(title or "")
        if title is None:
            # 未单独给标题时，从文字里取一行像种子名的短词
            for line in (popup_text or "").split():
                line = _norm_ocr(line)
                if "种子" in line and len(line) <= 14:
                    t = line
                    break
        for q in ("普通", "优质", "卓越", "完美", "稀有", "传说", "神话"):
            if t.startswith(q):
                t = t[len(q):]
                break
        if t.endswith("种子"):
            t = t[:-2]
        if keyword in text or keyword in t:
            return True
        if len(keyword) < 2 or len(t) < 2:
            return False
        common = sum(1 for ch in keyword if ch in t)
        return common / len(keyword) >= 0.6

    def _store_specific_inventory_seed(self, target_name: str) -> bool:
        """在背包横条里找到指定名字的种子并 MAX→存入；找不到返回 False。"""
        keyword = self._seed_keyword(target_name)
        if not keyword:
            return False
        self._inventory_reset_left()
        if keyword == "月麻":
            # 月麻图标是青蓝色：只按颜色翻页找，不逐个点开其它种子
            for _round in range(10):
                image = self.screenshot()
                cards = self._inventory_card_centers(image)
                if not cards:
                    if not self._inventory_scroll_right_page(check_popup=False):
                        break
                    continue
                hit = self._inventory_month_card_hit(image, cards)
                if hit is not None:
                    self.log(f"按蓝色图标定位月麻 @({hit[0]},{hit[1]})")
                    pop = self._tap_inventory_seed(hit[0], hit[1])
                    if pop is not None and self._seed_name_matches(
                        keyword, pop.text, self._seed_popup_title(pop)
                    ):
                        self.log(
                            f"找到优先种子「{target_name}」@({hit[0]},{hit[1]})，点 MAX 存入"
                        )
                        if not self._press_seed_dialog_confirm(("存入",), pop):
                            self.need_human("种子存入弹窗里找不到「存入」按钮")
                        time.sleep(0.6)
                        return True
                    self.log("蓝色图标点开后不是月麻，继续找")
                    self._inventory_scroll_right_page(hit, cards, check_popup=True)
                    continue
                if not self._inventory_scroll_right_page(check_popup=False):
                    self.log("背包横条已经滑到头")
                    break
            self.log("背包里没找到月麻（蓝色图标）")
            return False
        popup_open = False
        for _round in range(10):
            image = self.screenshot()
            cards = self._inventory_card_centers(image)
            if not cards:
                if not self._inventory_scroll_right_page(check_popup=popup_open):
                    break
                popup_open = False
                continue
            self.log(f"当前页识别到 {len(cards)} 个背包种子卡位")
            selected = None
            for tx, ty in cards:
                pop = self._tap_inventory_seed(tx, ty, popup_open=popup_open)
                if pop is None:
                    popup_open = False
                    continue
                popup_open = True
                selected = (tx, ty)
                title = self._seed_popup_title(pop)
                if self._seed_name_matches(keyword, pop.text, title):
                    self.log(
                        f"找到优先种子「{target_name}」@({tx},{ty})"
                        + (f"（{title}）" if title else "")
                        + "，点 MAX 存入"
                    )
                    if not self._press_seed_dialog_confirm(("存入",), pop):
                        self.need_human("种子存入弹窗里找不到「存入」按钮")
                    time.sleep(0.6)
                    return True
                # 不是目标种子：不尝试关闭弹窗，直接点下一个背包种子切换
                self.log(f"@({tx},{ty}) 是「{title or '其他种子'}」，继续找")
            if not self._inventory_scroll_right_page(selected, check_popup=popup_open):
                self.log("背包横条已经滑到头")
                break
            popup_open = False
        return False

    def _store_inventory_seeds(self, limit: int = 12):
        """按背包顺序（从左到右、可滑动）把剩余种子逐个 MAX→存入，最多存 limit 组。"""
        self._inventory_reset_left()
        stored = 0
        scrolls = 0
        for _ in range(40):
            if stored >= limit:
                self.log("种子仓库槽位已补满，停止存入")
                break
            cards = self._inventory_card_centers()
            if not cards:
                if scrolls >= 6:
                    self.log("背包里没有更多可存入的种子")
                    break
                self._inventory_scroll_right_page()
                scrolls += 1
                continue
            scrolls = 0
            placed = False
            for tx, ty in cards[:3]:
                pop = self._tap_inventory_seed(tx, ty)
                if pop is None:
                    continue
                title = self._seed_popup_title(pop) or "种子"
                self.log(f"点击背包「{title}」@({tx},{ty})，点 MAX 存入")
                if not self._press_seed_dialog_confirm(("存入",), pop):
                    self.need_human("种子存入弹窗里找不到「存入」按钮")
                stored += 1
                placed = True
                time.sleep(0.6)
                break
            if not placed:
                self.log("当前页的种子都点不开存入弹窗，向右滑一页")
                self._inventory_scroll_right_page()
                scrolls += 1
                if scrolls >= 6:
                    break
        self.log(f"补入其余种子 {stored} 组")
        return stored

    def _inventory_go_left(self):
        # 背包横条需要较大的滑动距离。多滑几次，确保回到最左。
        for _ in range(5):
            self.swipe(700, 1180, 2200, 1180, 500, wait=0.4)
        time.sleep(0.3)
        self._inventory_wait_stable()

    def _inventory_drag_leftmost_to_queue(self, target_idx: int):
        """重置到最左后，把第一张种子卡拉到队列目标格。"""
        self._inventory_go_left()
        tx, ty = SEED_QUEUE_SLOTS[target_idx]
        self.long_press_drag(497, 1070, tx, ty, hold_ms=1000, move_ms=800, wait=1.0)
        time.sleep(1.0)

    def _enter_warehouse(self):
        self.to_main_menu()
        self.set_step("打开家园中枢")
        self._click_until_text(
            "家园中枢", "建筑管理", tap_dy=-55, timeout=15, attempts=3, desc="家园中枢"
        )
        self.set_step("打开耕作小屋")
        self._click_until_text("耕作小屋", "种子管理", timeout=15, attempts=3, desc="耕作小屋")
        self.set_step("打开种子仓库")
        res = self._click_until_text(
            "种子管理", "种子仓库", timeout=15, attempts=3, desc="种子仓库"
        )
        return res

    def _leave_warehouse_to_main(self):
        self.set_step("返回主菜单")
        self.tap(*X_CLOSE, wait=1.5)
        time.sleep(1)
        self.to_main_menu()

    def deposit_seeds(self):
        self.log("===== 种菜（种子入库） =====")
        priority = list(getattr(self, "plant_priority", None) or [])
        if priority:
            self.set_step("去商店买优先种子")
            self._soft_need_human = True
            try:
                self._shop_buy_priority(priority)
            except RunCancelled:
                raise
            except Exception as exc:
                self.log(f"去商店买优先种子时出错：{exc}，继续种菜")
                try:
                    self.to_main_menu()
                except RunCancelled:
                    raise
                except Exception:
                    pass
            finally:
                self._soft_need_human = False
        self._enter_warehouse()
        # 1) 先把种子仓库里所有种子点「−」取下
        self.set_step("把种子仓库里的种子全部取下")
        time.sleep(1.2)
        self._withdraw_all_queue_seeds()
        time.sleep(1.2)
        filled = 0
        # 2) 选中的优先种子按顺序先存入
        if priority:
            self.set_step("按优先顺序存入种子")
            time.sleep(0.5)
            for name in priority:
                if filled >= 12:
                    break
                ok = self._store_specific_inventory_seed(name)
                if ok:
                    filled += 1
                self.log(f"优先种子「{name}」" + ("已存入" if ok else "不在背包里/跳过"))
        # 3) 其余种子按背包顺序补满格子
        self.set_step("用背包里其余种子补满")
        time.sleep(0.5)
        filled += self._store_inventory_seeds(limit=max(0, 12 - filled))
        # 4) 还补不满格子：去商店把能买的种子全买下来再补
        if filled < 12:
            self.log(f"目前只存入 {filled}/12 格，去商店把所有能买的种子都买下来")
            self._leave_warehouse_to_main()
            try:
                self._shop_buy_all()
            except Exception as exc:
                self.log(f"商店买光种子时出错：{exc}")
                try:
                    self.to_main_menu()
                except Exception:
                    pass
            self._enter_warehouse()
            self.set_step("用新买的种子补满空格")
            time.sleep(0.5)
            filled += self._store_inventory_seeds(limit=max(0, 12 - filled))
            self.log(f"补种后共存入 {filled}/12 格")
        else:
            self.log("种子仓库 12 格已补满")
        self._leave_warehouse_to_main()

    # ------------------------------------------------------------------ auto battle
    @staticmethod
    def _gear_template():
        global _AUTO_GEAR_TEMPLATE
        if _AUTO_GEAR_TEMPLATE is None:
            import base64
            raw = base64.b64decode(AUTO_BATTLE_GEAR_TEMPLATE_B64)
            _AUTO_GEAR_TEMPLATE = np.frombuffer(raw, dtype=np.uint8).reshape(31, 31)
        return _AUTO_GEAR_TEMPLATE

    def _auto_gear_present(self, image) -> Optional[bool]:
        """检测自动战斗按钮左侧的齿轮。出现=自动战斗开启；检测不可用时返回 None。"""
        try:
            import cv2
            if image is None or getattr(image, "size", 0) == 0:
                return None
            small = cv2.resize(image, (1300, 585), interpolation=cv2.INTER_AREA)
            gray = cv2.cvtColor(small, cv2.COLOR_RGB2GRAY)
            roi = gray[10:70, 1120:1200]
            tpl = self._gear_template()
            if roi.shape[0] < tpl.shape[0] or roi.shape[1] < tpl.shape[1]:
                return None
            score = float(cv2.matchTemplate(roi, tpl, cv2.TM_CCOEFF_NORMED).max())
            if score >= 0.78:
                return True
            return False
        except Exception:
            return None

    def _auto_on(self, res: OcrResult) -> bool:
        if self._auto_gear_present(res.image):
            return True
        return res.has("自动战斗中")

    @staticmethod
    def _battle_hud_present(res: OcrResult) -> bool:
        return any(
            k in res.text
            for k in ("挑战目标", "击败敌人", "剩余", "打开宝箱", "开启宝箱", "自动战斗中")
        )

    def _ensure_auto_battle_on(self, res: Optional[OcrResult] = None) -> OcrResult:
        if res is None:
            res = self.read()
        for _ in range(3):
            if self._auto_on(res):
                return res
            self.log("自动战斗处于关闭状态，点击右上角开启")
            self.tap(*AUTO_BATTLE, wait=1.5)
            time.sleep(0.8)
            res = self.read()
        if not self._auto_on(res):
            self.need_human("没有确认到自动战斗开启")
        return res

    def _wait_auto_gear(self, timeout: float = 2.0) -> bool:
        """轮询截屏看齿轮是否出现（不做 OCR，速度更快）。"""
        end = time.time() + timeout
        while True:
            if self._auto_gear_present(self.screenshot()):
                return True
            if time.time() >= end:
                return False
            time.sleep(0.6)

    def _battle_started_fast(self) -> bool:
        """只看左上角挑战目标，确认已经进入战斗。比整屏 OCR 快很多。"""
        try:
            res = self.read(crop=(0, 80, 1150, 900), scale=0.8)
        except Exception:
            return False
        return any(k in res.text for k in ("挑战目标", "击败敌人", "前往调查"))

    @staticmethod
    def _claim_option_items(res: OcrResult) -> dict:
        out: dict = {}
        for it in res.items:
            t = re.sub(r"\s+", "", it.text)
            for ch in ("l", "I", "|", "！"):
                t = t.replace(ch, "1")
            m = re.search(r"([123])\s*倍", t)
            if m:
                out.setdefault(int(m.group(1)), it)
        return out

    @staticmethod
    def _option_selected(image, item) -> bool:
        """倍率选项被选中时是深色底；检查选项文字框里的深色占比。"""
        try:
            import cv2
            gray = cv2.cvtColor(image, cv2.COLOR_RGB2GRAY)
            h, w = gray.shape[:2]
            x1, y1, x2, y2 = item.box
            crop = gray[
                max(0, int(y1) - 12):min(h, int(y2) + 12),
                max(0, int(x1) - 24):min(w, int(x2) + 24),
            ]
            if crop.size == 0:
                return False
            return float((crop < 140).mean()) > 0.45
        except Exception:
            return False

    def _close_auto_gear_menu(self):
        # 点在弹窗右侧外的空白处关闭；这只在自动战斗开启的关卡里出现，下方有兜底校验
        self.tap(2740, 700, wait=1.0)

    def _set_auto_claim_multiplier(self, target: int) -> bool:
        """用自动战斗按钮左侧的齿轮，把「自动领取宝箱」倍率设成本次目标（1/2/3）。

        自动战斗开启时会自动领取宝箱；如果设置倍率高于当前体力能负担的倍数，
        游戏会自动按能负担的倍数领取。所以每场战斗开始前都必须按本次目标重新设置。
        """
        if target not in (1, 2, 3):
            return False
        if not self._auto_gear_present(self.screenshot()):
            self.log("看不到自动战斗左侧的齿轮设置图标")
            return False
        self.log(f"打开自动领取倍率设置，目标 {target} 倍")
        self.tap(*AUTO_BATTLE_GEAR, wait=1.5)
        res = self.read()
        opts = self._claim_option_items(res)
        if target not in opts:
            time.sleep(1.0)
            res = self.read()
            opts = self._claim_option_items(res)
        if target not in opts:
            self.log(f"倍率设置里没有找到 {target} 倍选项（识别到: {sorted(opts)}）")
            self._close_auto_gear_menu()
            return False
        item = opts[target]
        self.tap(item.cx, item.cy, wait=1.0)
        res2 = self.read()
        opts2 = self._claim_option_items(res2)
        if opts2:
            chosen = opts2.get(target)
            ok = chosen is not None and self._option_selected(res2.image, chosen)
            self._close_auto_gear_menu()
            if not ok:
                self.log(f"点了 {target} 倍但选项没有变成选中状态")
            return ok
        # 选完弹窗直接关掉了：视为已选中，后面用实际体力消耗再做兜底校验
        self.log(f"已选择 {target} 倍并关闭倍率弹窗")
        return True

    @staticmethod
    def _stage_ready(res: OcrResult, target: Optional[str] = None) -> bool:
        """右侧详情标题是目标委托名，并出现单人挑战/消耗说明，才算选中了关卡。"""
        if target is None:
            target = "结晶萃取"
        title = any(
            it.cx > 1800 and it.cy < 600 and target in _norm_ocr(it.text) for it in res.items
        )
        return (
            title
            and res.has("单人挑战")
            and res.has("领取奖励需要消耗")
        )

    # ------------------------------------------------------------------ commissions
    def _read_stamina(self, res: OcrResult) -> Optional[int]:
        for item in res.items:
            m = re.search(r"(\d{1,3})\s*/\s*(\d{2,4})", item.text)
            if m:
                return int(m.group(1))
        # 有时 OCR 会拆开
        joined = res.text
        m = re.search(r"(\d{1,3})\s*/\s*(\d{2,4})", joined)
        if m:
            return int(m.group(1))
        return None

    def _open_commission_page(self):
        """从主菜单进入日常委托，不选具体委托。"""
        self.to_main_menu()
        res = self.read()
        if not self.click_text(res, "委托", exact=True, region=(2100, 800, 2600, 1100), wait=2):
            self.need_human("主菜单找不到「委托」入口")
        res = self.wait_until(
            lambda r: r.has("地区委托") and r.has("星协集会"), timeout=60, desc="委托页"
        )
        if not (res.has("地区委托") and res.has("星协集会")):
            self.need_human("没有打开委托页面")
        # 页面动画/OCR 有一瞬间可能还没读到「日常委托」，重新等到它出现再点。
        res = self.wait_until(
            lambda r: r.has("日常委托"), timeout=30, interval=1.5, desc="日常委托入口"
        )
        if not res.has("日常委托"):
            self.need_human("找不到「日常委托」")
        self.click_required(res, "日常委托", wait=2.0)
        res = self.wait_until(
            lambda r: r.has("基础材料") and r.has("单人挑战"), timeout=90, desc="日常委托"
        )
        if not (res.has("基础材料") and res.has("单人挑战")):
            self.need_human("没有打开日常委托关卡页")
        return res

    @staticmethod
    def _compact(text: str) -> str:
        return re.sub(r"\s+", "", text or "")

    def _select_commission_tab(self, group: str):
        want = "基础材料" if group == "base" else "武备获取"
        res = self.read()
        clicked = False
        for it in res.find_all(want):
            if it.cy > 1000:
                self.log(f"切换日常委托页签「{want}」@({it.cx},{it.cy})")
                self.tap(it.cx, it.cy, wait=1.2)
                clicked = True
                break
        if not clicked:
            self.tap(*(COMMISSION_TAB_BASE if group == "base" else COMMISSION_TAB_WEAPON), wait=1.2)
        time.sleep(0.8)
        return self.read()

    def _find_quest_card(self, res: OcrResult, target: str):
        cands = [
            it
            for it in res.items
            if target in _norm_ocr(it.text)
            and len(_norm_ocr(it.text)) <= len(target) + 6
            and it.cx < 1850
            and it.cy > 250
        ]
        if not cands:
            return None
        cands.sort(key=lambda i: (i.cy, i.cx))
        return cands[0]

    def _select_base_quest(self, target: str):
        self._select_commission_tab("base")
        pos = STAGE_BASE_CARDS.get(target, STAGE_CRYSTAL)
        for attempt in range(2):
            res = self.read()
            card = self._find_quest_card(res, target)
            if card is not None:
                self.log(f"点选基础委托「{target}」@({card.cx},{card.cy})")
                self.tap(card.cx, min(card.cy + 40, 1060), wait=1.5)
            else:
                self.log(f"按固定坐标点选基础委托「{target}」")
                self.tap(*pos, wait=1.5)
            self.tap(*STAGE_DIFFICULTY_4, wait=1.2)
            res = self.wait_until(
                lambda r: self._stage_ready(r, target), timeout=10, interval=1.2,
                desc=f"选中{target}",
            )
            if self._stage_ready(res, target):
                return res
            if attempt == 0:
                # 卡片文字/难度点击没生效：改用固定卡坐标再试一次
                self.tap(*pos, wait=1.5)
                self.tap(*STAGE_DIFFICULTY_4, wait=1.2)
                res = self.wait_until(
                    lambda r: self._stage_ready(r, target), timeout=12, interval=1.2,
                    desc=f"选中{target}",
                )
                if self._stage_ready(res, target):
                    return res
        self.need_human(f"没有选中基础委托「{target}」")

    def _select_weapon_quest(self, target: str):
        self._select_commission_tab("weapon")
        # 先把卡片列表滑回最左端
        for _ in range(4):
            self.swipe(400, 600, 1600, 600, 400, wait=0.4)
        time.sleep(0.6)
        for step in range(14):
            res = self.read()
            card = self._find_quest_card(res, target)
            title_ok = any(
                it.cx > 1800 and it.cy < 600 and target in _norm_ocr(it.text)
                for it in res.items
            )
            if card is not None:
                self.log(f"点选武备委托「{target}」@({card.cx},{card.cy})")
                self.tap(card.cx, min(card.cy + 30, 1050), wait=1.5)
                res = self.wait_until(
                    lambda r: self._stage_ready(r, target), timeout=12, interval=1.2,
                    desc=f"选中{target}",
                )
                if self._stage_ready(res, target):
                    return res
            elif title_ok:
                res = self.wait_until(
                    lambda r: self._stage_ready(r, target), timeout=6, interval=1.0,
                    desc=f"确认{target}",
                )
                if self._stage_ready(res, target):
                    return res
            # 向左滑，露出更靠后的委托卡
            self.swipe(1600, 600, 400, 600, 500, wait=0.9)
        self.need_human(f"没有在武备获取里找到委托「{target}」")

    def _ensure_stage_selected(self, target: tuple[str, str]):
        group, name = target
        res = self.read()
        if self._stage_ready(res, name):
            return res
        if not (res.has("基础材料") and res.has("单人挑战")):
            res = self._open_commission_page()
        if group == "base":
            return self._select_base_quest(name)
        return self._select_weapon_quest(name)

    @staticmethod
    def _chest_multiplier(res: OcrResult):
        """从宝箱弹窗读取当前领取倍率，例如 消耗 1 倍领取。"""
        for it in res.items:
            compact = re.sub(r"\s+", "", it.text)
            if "倍" not in compact or ("领取" not in compact and "消耗" not in compact):
                continue
            compact = compact.replace("l", "1").replace("I", "1").replace("|", "1")
            m = re.search(r"(\d)\s*倍", compact)
            if m:
                return int(m.group(1)), it
        return None, None

    def _is_chest_popup(self, res: OcrResult) -> bool:
        t = res.text
        return "领取结算" in t or "不领取结算" in t or "可能获得的奖励如下" in t

    def _claim_chest_popup(self, target: int) -> bool:
        """在打开宝箱的领取界面上，把倍率设成目标倍率并领取结算。

        目标只会是 1、2、3：体力够三倍就三倍，否则两倍，再否则一倍。
        任何一步无法确认时只通知并停止，不替玩家做别的选择。
        """
        res = self.read()
        actual, label = self._chest_multiplier(res)
        if actual is None or label is None:
            self.need_human("宝箱界面没有读到领取倍率（当前画面或文字识别异常）")
        if actual != target:
            res, actual, label = self._try_choose_chest_multiplier(target, res)
        # 目标倍率不可用时，依次降级到更低的可选倍率（3 → 2 → 1）
        while actual != target and target > 1:
            failed = target
            target -= 1
            self.log(f"{failed} 倍领取不可用，改为尝试 {target} 倍领取")
            res, actual, label = self._try_choose_chest_multiplier(target, res)
        if actual != target:
            self.need_human(
                f"宝箱领取倍率没有设成 {target} 倍（当前 {actual if actual is not None else '?'}）"
            )
        claim = res.find_one("领取结算")
        if claim is None:
            self.need_human("宝箱领取界面找不到「领取结算」按钮")
        self.log(f"按 {target} 倍领取结算")
        self.tap(claim.cx, claim.cy, wait=2.0)
        time.sleep(1)
        return True

    def _try_choose_chest_multiplier(self, target: int, res: OcrResult):
        """在宝箱领取界面尝试把倍率下拉选成 target，返回 (res, actual, label)。"""
        for _ in range(2):
            actual, label = self._chest_multiplier(res)
            if actual == target:
                break
            if label is None:
                break
            self.tap(label.cx, label.cy, wait=1.0)
            res = self.read()
            options = []
            for it in res.items:
                compact = re.sub(r"\s+", "", it.text)
                compact = compact.replace("l", "1").replace("I", "1").replace("|", "1")
                m = re.search(r"(\d)\s*倍", compact)
                if m and int(m.group(1)) == target:
                    options.append(it)
            if not options:
                self.log(f"倍率下拉里没看到 {target} 倍选项")
                break
            opt = min(options, key=lambda i: abs(i.cx - label.cx) + abs(i.cy - label.cy))
            self.log(f"选择 {target} 倍领取")
            self.tap(opt.cx, opt.cy, wait=1.2)
            res = self.read()
        actual, label = self._chest_multiplier(res)
        return res, actual, label

    def _start_one_fight(self, multiplier: int = 1, target: Optional[tuple[str, str]] = None) -> bool:
        if target is None:
            target = ("base", "结晶萃取")
        group, name = target
        # 已经在关卡选择页时只切委托；不在就重新进日常委托再选
        res = self.read()
        if not self._stage_ready(res, name):
            res = self._ensure_stage_selected(target)
        if not self._stage_ready(res, name):
            self.need_human(f"进入日常委托并选中「{name}」失败")
        self.set_step("单人挑战")
        self.tap(*STAGE_SINGLE, wait=2.5)
        res = self.read()
        if not res.has("开始委托"):
            self.need_human("没有出现「开始委托」，可能是体力不足或前端弹窗")
        item = res.find_one("开始委托")
        self.log(f"点击开始委托 @({item.cx},{item.cy})")
        self.tap(item.cx, item.cy, wait=2.0)
        # 等待进入关卡：只看左上角挑战目标，避免整屏 OCR 太慢把倍率设置拖到战斗结束
        deadline = time.time() + 60
        started = False
        while time.time() < deadline:
            time.sleep(1.0)
            if self._battle_started_fast():
                started = True
                break
        if not started:
            self.need_human("没有进入关卡")
        # 自动战斗会跨关卡保留：先看右上角齿轮在不在；不在就点自动战斗按钮开启。
        gear_on = self._wait_auto_gear(1.5)
        if not gear_on:
            self.log("自动战斗处于关闭状态，点击右上角开启")
            self.tap(*AUTO_BATTLE, wait=1.5)
            gear_on = self._wait_auto_gear(3.0)
        if not gear_on:
            # 兜底：用 OCR 再确认/点击几次
            res = self._ensure_auto_battle_on()
            if not self._auto_gear_present(res.image):
                self.need_human("没有确认到自动战斗开启")
        # 自动战斗开着时，齿轮里可设置「自动领取宝箱」倍率。每场都按本次目标重设。
        if not self._set_auto_claim_multiplier(multiplier):
            self.tap(*AUTO_BATTLE, wait=1.2)
            self.log("未能确认自动领取倍率，已关闭自动战斗，避免按错误倍率结算")
            self.need_human(f"无法把自动领取倍率设为 {multiplier} 倍")
        # 等待结算
        self.log(f"自动战斗已开启，自动领取倍率 {multiplier} 倍，等待结算")
        self.set_step("自动战斗进行中")
        deadline = time.time() + 360
        result = None
        chest_done = False
        while time.time() < deadline:
            time.sleep(3)
            res = self.read()
            # 自动战斗结束后，游戏会弹出“打开宝箱”的结算界面。
            # 在这里把倍率设成 3 或 1，再点“领取结算”，不能依赖游戏自动扣体力。
            if self._is_chest_popup(res):
                if not chest_done:
                    self.set_step("领取宝箱结算")
                    if not self._claim_chest_popup(multiplier):
                        self.need_human("宝箱未领取")
                    chest_done = True
                    time.sleep(1)
                continue
            if chest_done and any(t in res.text for t in LOOT_POPUP_TEXTS):
                self.dismiss_reward()
                continue
            if res.has("返回") and (res.has("再次挑战") or res.has("结算")):
                result = res
                break
            if res.has("再次挑战") and res.has("时间"):
                result = res
                break
            if res.has("挑战失败") or res.has("战斗失败"):
                self.need_human("战斗失败，需要人工处理")
            # 自动战斗在战斗中途/结束后都可能自己关掉，导致停在“开启宝箱”或待机不动。
            # 程序要一直盯着：齿轮不在（自动战斗被关）且仍在战斗界面时，点右上角重新打开。
            # 战斗结算/转场画面没有战斗 HUD，不能往右上角盲点。
            if self._battle_hud_present(res) and not self._auto_on(res):
                self.log("自动战斗处于关闭状态，点击右上角重新开启")
                self.tap(*AUTO_BATTLE, wait=1.5)
                time.sleep(0.8)
                res = self.read()
                if self._auto_on(res):
                    self.log("自动战斗已重新开启")
                else:
                    self.log("点击右上角后仍未检测到自动战斗")
        if result is None:
            self.need_human("等待战斗结算超时")
        self.log("战斗结算完成")
        # 点击返回
        item = result.find_one("返回")
        if not item:
            self.need_human("战斗结算页找不到返回按钮")
        self.tap(item.cx, item.cy, wait=2.0)
        res = self.wait_until(
            lambda r: r.has("单人挑战") or r.has("基础材料"), timeout=180, interval=2, desc="返回关卡页"
        )
        if not (res.has("单人挑战") or res.has("基础材料")):
            self.need_human("战斗结束后没有回到日常委托关卡页")
        return True

    def _close_stamina_dialog(self):
        """关闭恢复原初之流界面；只按取消，不碰红色秘虹晶和购买。"""
        res = self.read()
        if "恢复原初之流" not in res.text:
            return
        if not self.click_text(res, "取消", exact=True):
            self.need_human("恢复原初之流界面找不到取消按钮")

    def _recover_stamina_with_drop(self) -> bool:
        """用左侧的凝萃原初水滴恢复 60 体力；没有就停手通知，绝不使用秘虹晶。"""
        res = self.read()
        before = self._read_stamina(res)
        if before is None:
            self.need_human("恢复体力前读不到当前体力")
        self.set_step("恢复体力")
        self.tap(2480, 69, wait=2.0)
        res = self.read()
        if "恢复原初之流" not in res.text:
            self.need_human("没有打开恢复原初之流界面")
        # 没有可用的凝萃原初水滴：取消弹窗，结束清体力，去下一项（绝不买红色秘虹晶）。
        if "凝萃原初水滴" not in res.text or "秘虹晶" in res.text or "购买" in res.text:
            self.log("没有可用的凝萃原初水滴，关闭恢复弹窗；不再停手，转下一项")
            if "恢复原初之流" in res.text:
                self._close_stamina_dialog()
            return False
        # 对话框里的“使用”会打开道具详情
        use1 = res.find_one("使用", exact=True, region=(1600, 850, 2300, 1000))
        if not use1:
            self.need_human("恢复界面找不到凝萃原初水滴的「使用」按钮")
        self.tap(use1.cx, use1.cy, wait=2.0)
        res = self.wait_until(
            lambda r: "拥有数量" in r.text and "凝萃原初水滴" in r.text,
            timeout=10,
            interval=1.5,
            desc="凝萃原初水滴详情",
        )
        if not ("拥有数量" in res.text and "凝萃原初水滴" in res.text):
            self.need_human("没有进入凝萃原初水滴详情，脚本停手以避免误用秘虹晶")
        # 详情界面的“使用”才真正消耗 1 个并恢复 60
        use2 = res.find_one("使用", exact=True, region=(1500, 750, 2400, 1000))
        if not use2:
            self.need_human("凝萃原初水滴详情页找不到「使用」按钮")
        self.log("使用 1 个凝萃原初水滴")
        self.tap(use2.cx, use2.cy, wait=2.0)
        self.dismiss_reward()
        time.sleep(1)
        res = self.read()
        after = self._read_stamina(res)
        if after is None or after <= before:
            self.need_human(
                f"使用凝萃原初水滴后体力没有增加（{before} -> {after if after is not None else '?'}）"
            )
        # 恢复成功后，如果界面又回到恢复弹窗（通常默认选中了红色秘虹晶），只按取消关闭
        if "恢复原初之流" in res.text:
            self._close_stamina_dialog()
        self.log(f"凝萃原初水滴恢复成功: {before} -> {after}")
        return True

    def clear_stamina(self, max_runs: int = 30):
        targets = list(getattr(self, "stamina_targets", None) or [("base", "结晶萃取")])
        names = "、".join(name for _, name in targets)
        self.log(f"===== 清体力：日常委托·{names} =====")
        self.set_step("打开日常委托")
        res = self._open_commission_page()
        if not res.has("单人挑战"):
            self.need_human("未进入日常委托关卡页")
        battles = 0
        turn = 0
        while battles < max_runs:
            group, name = targets[turn % len(targets)]
            cost = 40 if group == "weapon" else 30
            res = self.read()
            stamina = self._read_stamina(res)
            self.log(
                f"第 {battles + 1} 次挑战准备（{name}，每次 {cost} 体力），"
                f"当前体力 {stamina if stamina is not None else '?'}"
            )
            if stamina is None:
                self.need_human("读不到当前体力")
            if stamina < cost:
                self.set_step("体力不足，恢复体力")
                self.log(f"体力不足 {cost}，无法 1 倍领取；尝试用凝萃原初水滴恢复")
                if not self._recover_stamina_with_drop():
                    self.log("清体力无法继续（没有凝萃原初水滴），按规则跳到下一项")
                    self.set_step("清体力结束，转下一项")
                    break
                continue
            turn += 1
            self.set_step(f"选择委托：{name}")
            res = self._ensure_stage_selected((group, name))
            if not self._stage_ready(res, name):
                self.need_human(f"没有选中委托「{name}」")
            # 体力够三倍就三倍，不够三倍就两倍，再不够就一倍
            if stamina >= cost * 3:
                target = 3
            elif stamina >= cost * 2:
                target = 2
            else:
                target = 1
            self.set_step(f"第 {battles + 1} 次挑战（{target} 倍领取）")
            self.log(f"本次委托：{name}，领取目标：{target} 倍（当前体力 {stamina}）")
            ok = self._start_one_fight(multiplier=target, target=(group, name))
            if not ok:
                self.need_human("本次挑战无法开始")
            battles += 1
            self.set_step("读取挑战后体力")
            res = self.read()
            stamina_after = self._read_stamina(res)
            self.log(
                f"第 {battles} 次挑战完成，体力 "
                f"{stamina_after if stamina_after is not None else '?'}"
            )
            if stamina_after is None:
                self.need_human("挑战结束后读不到体力")
            expected = target * cost
            spent = stamina - stamina_after
            if spent > expected:
                self.need_human(
                    f"体力消耗超过本次目标：目标 {target} 倍应扣 {expected}，"
                    f"实际从 {stamina} 变成 {stamina_after}"
                )
            elif spent != expected:
                self.log(
                    f"提示：本次目标 {target} 倍应扣 {expected}，"
                    f"实际体力 {stamina} -> {stamina_after}"
                )
            time.sleep(1)
        if battles >= max_runs:
            res = self.read()
            stamina = self._read_stamina(res)
            min_cost = min(40 if g == "weapon" else 30 for g, _ in targets)
            if stamina is not None and stamina >= min_cost:
                self.need_human(f"已达到最大挑战次数 {max_runs}，但体力仍未清完")

    # ------------------------------------------------------------------ handbook
    def _handbook_is_tasks_tab(self, res: OcrResult) -> bool:
        return "日常任务" in res.text or "周常任务" in res.text or "本期任务" in res.text

    def _handbook_is_reward_tab(self, res: OcrResult) -> bool:
        return (
            "基础版游记" in res.text
            or "豪华版游记" in res.text
            or "游记等级" in res.text
        ) and not self._handbook_is_tasks_tab(res)

    def _handbook_switch_tab(self, tab: str):
        """切到游记的「奖励」或「任务」页签。"""
        want_tasks = tab == "任务"
        res = self.read()
        if self._handbook_is_tasks_tab(res) == want_tasks:
            return res
        clicked = False
        for it in res.find_all(tab, exact=True):
            if it.cy > 1000:
                self.log(f"切换游记页签「{tab}」@({it.cx},{it.cy})")
                self.tap(it.cx, it.cy, wait=1.5)
                clicked = True
                break
        if not clicked:
            self.tap(*(HANDBOOK_TAB_TASK if want_tasks else HANDBOOK_TAB_REWARD), wait=1.5)
        res = self.wait_until(
            lambda r: self._handbook_is_tasks_tab(r)
            if want_tasks
            else self._handbook_is_reward_tab(r),
            timeout=12,
            interval=1.0,
            desc=f"游记{tab}页签",
        )
        if want_tasks and not self._handbook_is_tasks_tab(res):
            self.need_human("没有切换到游记「任务」页签")
        if not want_tasks and not self._handbook_is_reward_tab(res):
            self.need_human("没有切换到游记「奖励」页签")
        return res

    def _claim_handbook_tab(self, tab: str):
        """在游记的某个页签点「一键领取」；没有这个按钮就跳过，不算失败。"""
        self.set_step(f"游记·{tab}页签")
        self._handbook_switch_tab(tab)
        res = self.read()
        btn = res.find_one("一键领取")
        if btn is None:
            self.log(f"游记·{tab} 没有「一键领取」，跳过")
            return False
        self.log(f"游记·{tab} 点击「一键领取」@({btn.cx},{btn.cy})")
        self.tap(btn.cx, btn.cy, wait=2.0)
        self.dismiss_reward()
        return True

    def claim_handbook(self):
        """清完体力后：打开普罗米利亚游记，奖励和任务两页各点一次「一键领取」。"""
        self.log("===== 普罗米利亚游记领取 =====")
        self.to_main_menu()
        self.set_step("打开普罗米利亚游记")
        res = self.read()
        if not self.click_text(res, "游记", exact=True, region=(1600, 60, 2500, 140), wait=2.0):
            self.tap(*MENU_HANDBOOK, wait=2.0)
        res = self.wait_until(
            lambda r: "普罗米利亚游记" in r.text or "游记等级" in r.text,
            timeout=20,
            interval=1.5,
            desc="普罗米利亚游记",
        )
        if not ("普罗米利亚游记" in res.text or "游记等级" in res.text):
            self.need_human("没有打开普罗米利亚游记")
        claimed = self._claim_handbook_tab("奖励")
        claimed = self._claim_handbook_tab("任务") or claimed
        if not claimed:
            self.log("游记两个页签都没有可用的「一键领取」，本次跳过")
        self.set_step("关闭普罗米利亚游记")
        self.tap(*X_CLOSE, wait=1.5)
        self.to_main_menu()

    # ------------------------------------------------------------------ activity
    def _read_activity_points(self) -> int:
        image = self.screenshot()
        # 优先用整屏 OCR：左下角的大数字单独裁切再放大时，RapidOCR 反而容易读坏
        items = self.ocr(image)
        candidate = []
        for it in items:
            if not (600 <= it.cx <= 1100 and 1030 <= it.cy <= 1165):
                continue
            text = re.sub(r"\s+", "", it.text)
            if "/" in text and not re.search(r"\d{1,3}/100", text):
                continue
            m = re.search(r"(\d{1,3})(?:/100)?$", text)
            if m:
                val = int(m.group(1))
                if 0 <= val <= 100:
                    candidate.append((it.cy, it.cx, val))
        if candidate:
            candidate.sort()
            return candidate[0][2]
        # 备用：匹配 “N/100” 这样的整段文本
        compact = "".join(i.text for i in items)
        compact = compact.replace(" ", "")
        m = re.search(r"(\d{1,3})/100", compact)
        if m:
            val = int(m.group(1))
            if 0 <= val <= 100:
                return val
        return 0

    def _activity_scroll_top(self):
        """任务列表可能停在中间；可领取的任务会排到最上面，先滑回顶部。"""
        for _ in range(3):
            self.swipe(1700, 380, 1700, 930, 450, wait=0.8)

    def _claim_visible_activity_tasks(self) -> int:
        self._activity_scroll_top()
        claimed = 0
        for _ in range(12):
            res = self.read()
            # 只点任务列表右侧的“领取”按钮
            claims = [
                it
                for it in res.find_all("领取", exact=True)
                if it.cx > 2100 and it.cy < 1050
            ]
            if not claims:
                break
            claims.sort(key=lambda i: i.cy)
            item = claims[0]
            self.log(f"领取活跃任务奖励 @({item.cx},{item.cy})")
            self.tap(item.cx, item.cy, wait=1.5)
            claimed += 1
            self.dismiss_reward()
            time.sleep(0.5)
        return claimed

    def _claim_activity_chests(self, points: int) -> int:
        """把达到进度的宝箱都点一遍；有弹窗直接关掉，不再判断是否已领过。"""
        claimed = 0
        for threshold, x, y in reversed(ACTIVITY_CHESTS):
            if points < threshold:
                continue
            self.set_step(f"领取 {threshold} 活跃度宝箱")
            self.tap(x, y, wait=1.2)
            self.dismiss_reward()
            claimed += 1
            time.sleep(0.3)
        return claimed

    def _activity_tab(self, tab: str):
        self.log(f"处理{tab}活跃")
        self.set_step("打开日常活跃")
        res = self.read()
        if not self.click_text(res, "日常活跃", exact=True, wait=1.5):
            self.need_human("活跃页面找不到「日常活跃」标签")
        time.sleep(1)
        self.set_step("领取已完成任务奖励")
        self._claim_visible_activity_tasks()
        self.set_step("读取活跃度进度")
        points = self._read_activity_points()
        self.log(f"日常活跃度: {points}/100")
        self.set_step("领取活跃度宝箱")
        self._claim_activity_chests(points)
        self.set_step("检查活跃度进度")
        time.sleep(1.0)
        final_points = self._read_activity_points()
        self.log(f"活跃度最终进度: {final_points}/100")
        if final_points != 100:
            self.need_human(f"日常活跃度不是 100/100（当前 {final_points}/100）")

    def claim_activity(self):
        self.log("===== 活跃度领取 =====")
        self.to_main_menu()
        self.set_step("打开日常活跃")
        self.tap(*MENU_ACTIVITY, wait=2.0)
        res = self.wait_until(lambda r: r.has("日常活跃"), timeout=15, desc="活跃度页面")
        if not res.has("日常活跃"):
            self.need_human("没有打开活跃度页面")
        self._activity_tab("日常")
        # 到活跃页面领取完就停，不再检测遗漏、也不返回主菜单

    # ------------------------------------------------------------------ orchestration
    def run(
        self,
        tasks: list[str],
        restart: bool = True,
        fresh: bool = False,
        mark_done: Optional[list[str]] = None,
        stamina_targets: Optional[list[tuple[str, str]]] = None,
        plant_priority: Optional[list[str]] = None,
    ):
        self.stamina_targets = list(stamina_targets or [("base", "结晶萃取")])
        self.plant_priority = list(plant_priority or [])
        self.day = self.game_day()
        self._load_state(tasks, fresh)
        # 人工接管后，可以把“保持现状、不用继续”的任务手工标为完成
        for task in mark_done or []:
            if task in TASK_LABELS and task not in self.completed:
                self.completed.append(task)
                self.log(f"人工标记为已完成: {TASK_LABELS[task]}")
        if self.completed:
            self._save_state()
        # 同一天重跑时跳过已完成的任务，其余继续
        remaining = [t for t in tasks if t not in self.completed]
        if not remaining:
            self.log(
                "今天这些任务都已经完成："
                + "、".join(TASK_LABELS.get(t, t) for t in tasks)
            )
            if not self.status == "failed":
                self.status = "done"
                self._save_state()
            return 0
        self.log(
            "开始运行，任务: "
            + ", ".join(remaining)
            + (f"（跳过已完成: {', '.join(self.completed)}）" if self.completed else "")
        )
        self.status = "running"
        self.failure = ""
        self._save_state()
        try:
            self.check_device()
            self.launch_game(restart=restart)
            self.to_main_menu()
            for task in tasks:
                if task in self.completed:
                    self.log(f"跳过已完成任务: {TASK_LABELS[task]}")
                    continue
                self.current_task = task
                self.current_step = TASK_LABELS[task]
                self._save_state()
                if task == "home":
                    self.claim_home()
                elif task == "buy":
                    self.buy_seeds()
                elif task == "plant":
                    self.deposit_seeds()
                elif task == "stamina":
                    self.clear_stamina()
                elif task == "handbook":
                    self.claim_handbook()
                elif task == "activity":
                    self.claim_activity()
                self.completed.append(task)
                self.current_task = None
                self.current_step = ""
                self._save_state()
                self.log(f"完成任务: {TASK_LABELS[task]}")
            self.status = "done"
            self.current_task = None
            self.current_step = ""
            self._save_state()
            self.log("全部任务结束")
            return 0
        except RunCancelled:
            self.status = "cancelled"
            self._save_state()
            self.log("已在 App 中停止；当前进度已保存")
            return 2
        except NeedHuman as exc:
            # need_human 已经发过通知，并保存了最后一步；这里什么也不点
            self.log(f"已停手等待接管：{exc}")
            return 1
        except Exception as exc:
            try:
                self.need_human(f"程序异常: {exc!r}")
            except NeedHuman:
                pass
            return 1



def daemon_time(value: str) -> str:
    if not re.fullmatch(r"(?:[01]?[0-9]|2[0-3]):[0-5][0-9]", value):
        raise argparse.ArgumentTypeError("请使用 HH:MM 格式，时间范围为 00:00 到 23:59")
    return value


def next_daily_time(hhmm: str) -> datetime:
    hour, minute = [int(x) for x in hhmm.split(":", 1)]
    now = datetime.now()
    target = now.replace(hour=hour, minute=minute, second=0, microsecond=0)
    if target <= now:
        target += timedelta(days=1)
    return target


def main():
    parser = argparse.ArgumentParser(description="蓝色星原：旅谣 ADB 自动脚本")
    parser.add_argument(
        "--tasks",
        default="all",
        help="逗号分隔: home,buy,plant,stamina,handbook,activity 或 all。默认 all",
    )
    parser.add_argument("--serial", default=None, help="adb 设备序列号（多设备时指定）")
    parser.add_argument(
        "--no-restart", action="store_true", help="不强制重启游戏，直接从当前画面导航"
    )
    parser.add_argument(
        "--fresh",
        action="store_true",
        help="忽略今天的已完成进度，从头再做（同一天默认会从失败处继续）",
    )
    parser.add_argument(
        "--mark-done",
        default="",
        help="人工接管后，把指定任务直接标记完成再继续，逗号分隔，例如 stamina,activity",
    )
    parser.add_argument(
        "--daemon",
        nargs="?",
        const="04:10",
        default=None,
        type=daemon_time,
        metavar="HH:MM",
        help="每天在该时间自动运行（本机时间），例如 --daemon 04:10",
    )
    args = parser.parse_args()

    all_tasks = ["home", "buy", "plant", "stamina", "handbook", "activity"]
    if args.tasks.strip() == "all":
        tasks = all_tasks
    else:
        tasks = [x.strip() for x in args.tasks.split(",") if x.strip()]
        unknown = [x for x in tasks if x not in all_tasks]
        if unknown:
            parser.error(f"未知任务: {unknown}")

    mark_done = [x.strip() for x in args.mark_done.split(",") if x.strip()]
    bad_done = [x for x in mark_done if x not in all_tasks]
    if bad_done:
        parser.error(f"未知任务: {bad_done}")

    if args.daemon:
        bot = BlueStarBot(serial=args.serial)
        while True:
            target = next_daily_time(args.daemon)
            print(f"下一次运行: {target:%Y-%m-%d %H:%M:%S}")
            while datetime.now() < target:
                time.sleep(min(60, max(1, (target - datetime.now()).total_seconds())))
            try:
                bot.run(tasks, restart=not args.no_restart, fresh=args.fresh, mark_done=None)
            except Exception as exc:
                bot.log(f"运行异常: {exc!r}")
                time.sleep(60)
    else:
        bot = BlueStarBot(serial=args.serial)
        bot.run(tasks, restart=not args.no_restart, fresh=args.fresh, mark_done=mark_done)


if __name__ == "__main__":
    main()
