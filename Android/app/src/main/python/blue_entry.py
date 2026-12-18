"""Chaquopy 入口：在 Blue 的无障碍服务之上跑完整的蓝色星原日常。"""

from __future__ import annotations

import json
import traceback
from pathlib import Path

from java import jclass

import blue_star_auto as base
from app_bot import AppBot

_ENGINE = None

TASKS = ["home", "buy", "plant", "stamina", "handbook", "activity"]


def _load_task_config(files: Path):
    """读取任务页写出的 task_config.json；缺失时按默认（全选，基础-结晶萃取）执行。"""
    data = {}
    try:
        data = json.loads((files / "task_config.json").read_text(encoding="utf-8"))
    except Exception:
        data = {}
    home = bool(data.get("home", True))
    buy = bool(data.get("buy", True))
    plant = bool(data.get("plant", True))
    stamina = bool(data.get("stamina", True))
    base = [str(x) for x in (data.get("base") or []) if str(x)]
    weapon = [str(x) for x in (data.get("weapon") or []) if str(x)]
    targets = [("base", n) for n in base] + [("weapon", n) for n in weapon]
    if stamina and not targets:
        targets = [("base", "结晶萃取")]
    priority = data.get("plant_priority")
    if priority is None:
        priority = ["月麻种子"]
    plant_priority = [str(x) for x in priority if str(x)]
    return home, buy, plant, stamina, targets, plant_priority


def _engine():
    global _ENGINE
    if _ENGINE is not None:
        return _ENGINE
    import rapidocr
    from rapidocr import EngineType, LangDet, ModelType, OCRVersion, RapidOCR

    model_dir = Path(rapidocr.__file__).resolve().parent / "models"
    files = {
        "Det": "ch_PP-OCRv4_det_infer.onnx",
        "Rec": "ch_PP-OCRv4_rec_infer.onnx",
        "Cls": "ch_ppocr_mobile_v2.0_cls_infer.onnx",
    }
    params = {
        "Global.model_root_dir": str(model_dir),
        "Global.use_cls": False,
        "Global.log_level": "error",
        "EngineConfig.onnxruntime.intra_op_num_threads": 4,
        "EngineConfig.onnxruntime.inter_op_num_threads": 1,
        "Det.lang_type": LangDet.CH,
        "Det.ocr_version": OCRVersion.PPOCRV4,
        "Rec.ocr_version": OCRVersion.PPOCRV4,
        "Cls.ocr_version": OCRVersion.PPOCRV4,
        "Det.model_type": ModelType.MOBILE,
        "Rec.model_type": ModelType.MOBILE,
        "Det.engine_type": EngineType.ONNXRUNTIME,
        "Cls.engine_type": EngineType.ONNXRUNTIME,
        "Rec.engine_type": EngineType.ONNXRUNTIME,
    }
    for task, name in files.items():
        path = model_dir / name
        if path.exists():
            params[f"{task}.model_path"] = str(path)
    _ENGINE = RapidOCR(params=params)
    return _ENGINE


def run_all():
    bridge = jclass("com.blue.auto.Bridge")
    try:
        files = Path(str(bridge.filesDir()))
        base.LOG_DIR = files / "logs"
        base.LOG_DIR.mkdir(parents=True, exist_ok=True)
        base.STATE_PATH = files / "promilia_state.json"

        engine = _engine()
        bot = AppBot(engine, bridge)
        home, buy, plant, stamina, targets, plant_priority = _load_task_config(files)
        tasks = []
        if home:
            tasks.append("home")
        if buy:
            tasks.append("buy")
        if plant:
            tasks.append("plant")
        if stamina:
            tasks.append("stamina")
        # 游记手册、日常活跃固定执行，不在任务页单独开关
        tasks.extend(["handbook", "activity"])
        bridge.addLog("本轮任务: " + ", ".join(tasks))
        if plant_priority:
            bridge.addLog("种菜优先顺序: " + " → ".join(plant_priority))
        result = bot.run(
            tasks,
            restart=True,
            fresh=False,
            stamina_targets=targets,
            plant_priority=plant_priority,
        )
        if result == 0:
            bridge.setState("今日已完成")
            try:
                bridge.notifyDone("蓝色 · 今日完成", "选中的任务、游记手册和日常活跃都处理完了。")
            except Exception:
                pass
            return "done"
        if result == 1:
            return "need_human"
        if result == 2:
            bridge.setState("已停止")
            return "cancelled"
        return "unknown"
    except Exception as error:
        detail = f"{type(error).__name__}: {error}"
        try:
            bridge.addLog("入口异常: " + traceback.format_exc())
            bridge.setState("运行出错：" + detail)
            bridge.notify("蓝色 · 运行出错", "自动任务还没开始就出错了：\n" + detail)
        except Exception:
            pass
        return "error"
