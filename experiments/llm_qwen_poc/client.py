"""Thin client สำหรับ Ollama HTTP API (ใช้แค่ requests)

รองรับ:
  - ping()         : เช็คว่า Ollama daemon ตอบไหม
  - list_models()  : ชื่อโมเดลที่ pull ไว้แล้ว
  - chat()         : เรียก /api/chat (มีทั้งแบบรอทั้งก้อน และ stream ทีละ token)

โครงสร้าง response ที่ส่งกลับ (ChatResult):
  .content : str              ข้อความคำตอบเต็ม
  .stats   : dict             สถิติจาก Ollama (แปลง ns -> s + คำนวณ tokens/s ให้)
  .raw     : dict             chunk สุดท้ายดิบ ๆ จาก Ollama
"""

from __future__ import annotations

import json
import time
from dataclasses import dataclass, field
from typing import Callable, Iterable

import requests

from . import config


@dataclass
class ChatResult:
    content: str
    stats: dict = field(default_factory=dict)
    raw: dict = field(default_factory=dict)


class OllamaError(RuntimeError):
    pass


class OllamaClient:
    def __init__(
        self,
        host: str | None = None,
        model: str | None = None,
        timeout: int | None = None,
        temperature: float | None = None,
        num_predict: int | None = None,
    ) -> None:
        self.host = (host or config.OLLAMA_HOST).rstrip("/")
        self.model = model or config.OLLAMA_MODEL
        self.timeout = timeout or config.REQUEST_TIMEOUT
        self.temperature = config.TEMPERATURE if temperature is None else temperature
        self.num_predict = config.NUM_PREDICT if num_predict is None else num_predict

    # ------------------------------------------------------------------ utils
    def ping(self) -> bool:
        try:
            r = requests.get(f"{self.host}/api/tags", timeout=5)
            return r.ok
        except requests.RequestException:
            return False

    def list_models(self) -> list[str]:
        r = requests.get(f"{self.host}/api/tags", timeout=10)
        r.raise_for_status()
        return sorted(m["name"] for m in r.json().get("models", []))

    # ------------------------------------------------------------------- chat
    def chat(
        self,
        messages: list[dict],
        stream: bool = False,
        on_token: Callable[[str], None] | None = None,
    ) -> ChatResult:
        """เรียก /api/chat

        messages : [{"role": "system"|"user"|"assistant", "content": "..."}]
        stream   : True = อ่านทีละ chunk (เรียก on_token ทุก token ถ้ามี)
        """
        payload = {
            "model": self.model,
            "messages": messages,
            "stream": stream,
            # POC นี้ใช้ LLM เรียบเรียงผล rulebase เท่านั้น จึงไม่ต้องใช้ token กับ reasoning trace.
            "think": False,
            "options": {
                "temperature": self.temperature,
                "num_predict": self.num_predict,
            },
        }
        url = f"{self.host}/api/chat"
        started = time.perf_counter()

        try:
            if not stream:
                r = requests.post(url, json=payload, timeout=self.timeout)
                r.raise_for_status()
                data = r.json()
                content = data.get("message", {}).get("content", "")
                return ChatResult(content, self._stats(data, started), data)

            # ---- streaming ----
            chunks: list[str] = []
            last: dict = {}
            with requests.post(url, json=payload, timeout=self.timeout, stream=True) as r:
                r.raise_for_status()
                for line in r.iter_lines(decode_unicode=True):
                    if not line:
                        continue
                    obj = json.loads(line)
                    last = obj
                    tok = obj.get("message", {}).get("content", "")
                    if tok:
                        chunks.append(tok)
                        if on_token:
                            on_token(tok)
                    if obj.get("done"):
                        break
            return ChatResult("".join(chunks), self._stats(last, started), last)

        except requests.RequestException as exc:  # network / HTTP error
            raise OllamaError(f"เรียก Ollama ไม่สำเร็จ: {exc}") from exc

    # -------------------------------------------------------------- internals
    @staticmethod
    def _stats(data: dict, started: float) -> dict:
        ns = 1_000_000_000
        eval_count = data.get("eval_count") or 0
        eval_dur = data.get("eval_duration") or 0
        prompt_eval = data.get("prompt_eval_count") or 0
        tps = round(eval_count / (eval_dur / ns), 1) if eval_dur else None
        return {
            "wall_seconds": round(time.perf_counter() - started, 2),
            "total_seconds": round((data.get("total_duration") or 0) / ns, 2),
            "load_seconds": round((data.get("load_duration") or 0) / ns, 2),
            "prompt_tokens": prompt_eval,
            "output_tokens": eval_count,
            "tokens_per_second": tps,
        }
