"""Chaquopy 入口：在 Blue 的无障碍服务之上跑完整的蓝色星原日常。"""

from __future__ import annotations

import json
import traceback
from pathlib import Path

from java import jclass

import blue_star_auto as base
from app_bot import AppBot

_ENGINE = None

TASKS = ["home", "seeds", "stamina", "handbook", "activity"]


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
        raw = ""
        try:
            raw = str(bridge.getPendingTasks() or "")
        except Exception:
            raw = ""
        wanted = [x.strip() for x in raw.split(",") if x.strip()]
        selected = [t for t in TASKS if t in wanted] if wanted else list(TASKS)
        if not selected:
            selected = list(TASKS)
        result = bot.run(selected, restart=True, fresh=False)
        if result == 0:
            all_done = False
            try:
                data = json.loads(base.STATE_PATH.read_text(encoding="utf-8"))
                completed = set(data.get("completed") or [])
                all_done = all(t in completed for t in TASKS)
            except Exception:
                all_done = set(selected) == set(TASKS)
            if all_done:
                bridge.setState("今日已完成")
                try:
                    bridge.notifyDone("蓝色 · 今日完成", "家园、种子、体力、游记手册和日常活跃都处理完了。")
                except Exception:
                    pass
            else:
                bridge.setState("本次任务已完成")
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
