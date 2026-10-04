"""ตัวรันเดโม LLM (Qwen บน Ollama) สำหรับนำเสนอ

ตัวอย่างการใช้ (รันจาก root ของโปรเจกต์):

  # เช็คว่าต่อ Ollama ได้ + โมเดลที่มี
  python -m experiments.llm_qwen_poc.run_demo --check

  # รันทุก scenario (แบบเห็นคำตอบไหลทีละ token)
  python -m experiments.llm_qwen_poc.run_demo --stream

  # รัน scenario เดียว
  python -m experiments.llm_qwen_poc.run_demo --scenario diet_budget

  # เปลี่ยนโมเดล + เก็บผลเป็น JSON ไว้แนบสไลด์
  python -m experiments.llm_qwen_poc.run_demo --model qwen2.5:7b --json out.json

  # โหมดคุยโต้ตอบ (REPL)
  python -m experiments.llm_qwen_poc.run_demo --interactive
"""

from __future__ import annotations

import argparse
import json
import sys
import textwrap

from . import rulebase, scenarios
from .client import ChatResult, OllamaClient, OllamaError

RULE = "=" * 78


def _print_stats(res: ChatResult) -> None:
    s = res.stats
    print(
        f"\n  [stats] {s.get('wall_seconds')}s รวม | "
        f"prompt {s.get('prompt_tokens')} tok | "
        f"output {s.get('output_tokens')} tok | "
        f"{s.get('tokens_per_second')} tok/s | "
        f"load {s.get('load_seconds')}s"
    )


def run_scenarios(client: OllamaClient, keys: list[str], stream: bool) -> list[dict]:
    results: list[dict] = []
    todo = [scenarios.get(k) for k in keys] if keys else scenarios.SCENARIOS

    for i, sc in enumerate(todo, 1):
        print(f"\n{RULE}\n[{i}/{len(todo)}] {sc.title}  (key={sc.key})\n{RULE}")
        print("ผู้ใช้:")
        print(textwrap.indent(textwrap.fill(sc.user_prompt, 74), "  "))
        print("\nQwen:")

        messages = sc.build_messages()
        try:
            if stream:
                res = client.chat(messages, stream=True, on_token=lambda t: print(t, end="", flush=True))
                print()
            else:
                res = client.chat(messages, stream=False)
                print(textwrap.indent(res.content.strip(), "  "))
        except OllamaError as exc:
            print(f"  !! {exc}")
            continue

        _print_stats(res)
        results.append(
            {
                "scenario": sc.key,
                "title": sc.title,
                "model": client.model,
                "user_prompt": sc.user_prompt,
                "answer": res.content.strip(),
                "stats": res.stats,
            }
        )
    return results


def interactive(client: OllamaClient) -> None:
    print(f"{RULE}\nโหมดคุยโต้ตอบ — พิมพ์ข้อความแล้ว Enter | 'exit' เพื่อออก\nโมเดล: {client.model}\n{RULE}")
    checked = rulebase.evaluate_history()
    system = scenarios.SYSTEM_PERSONA + "\n\n=== ข้อมูลที่อนุญาตให้ใช้ตอบ ===\n" + checked.format_for_llm()
    history: list[dict] = [{"role": "system", "content": system}]
    while True:
        try:
            msg = input("\nคุณ > ").strip()
        except (EOFError, KeyboardInterrupt):
            print()
            break
        if msg.lower() in {"exit", "quit", "ออก"}:
            break
        if not msg:
            continue
        history.append({"role": "user", "content": msg})
        print("Qwen > ", end="", flush=True)
        try:
            res = client.chat(history, stream=True, on_token=lambda t: print(t, end="", flush=True))
        except OllamaError as exc:
            print(f"\n!! {exc}")
            history.pop()
            continue
        print()
        history.append({"role": "assistant", "content": res.content})


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(prog="llm_qwen_poc", description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--model", help="ชื่อโมเดล Ollama (เช่น qwen3:8b, qwen2.5:7b)")
    p.add_argument("--host", help="Ollama host (default http://localhost:11434)")
    p.add_argument("--temperature", type=float, help="ค่า temperature (default 0.4)")
    p.add_argument("--scenario", action="append", metavar="KEY",
                   help=f"รันเฉพาะ scenario นี้ (ใส่ซ้ำได้). มี: {', '.join(s.key for s in scenarios.SCENARIOS)}")
    p.add_argument("--stream", action="store_true", help="แสดงคำตอบไหลทีละ token")
    p.add_argument("--interactive", action="store_true", help="เข้าโหมดคุยโต้ตอบแทนการรัน scenario")
    p.add_argument("--check", action="store_true", help="แค่เช็คการเชื่อมต่อ + list โมเดล แล้วออก")
    p.add_argument("--json", metavar="PATH", help="บันทึกผลลัพธ์เป็นไฟล์ JSON")
    return p


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    client = OllamaClient(host=args.host, model=args.model, temperature=args.temperature)

    if not client.ping():
        print(f"!! ต่อ Ollama ไม่ได้ที่ {client.host}")
        print("   - ติดตั้ง/เปิด Ollama ก่อน แล้วลอง `ollama serve`")
        return 2

    try:
        models = client.list_models()
    except Exception as exc:  # noqa: BLE001
        print(f"!! อ่านรายชื่อโมเดลไม่ได้: {exc}")
        models = []

    print(f"เชื่อมต่อ Ollama ({client.host}) สำเร็จ")
    print(f"โมเดลที่ pull ไว้: {', '.join(models) or '(ยังไม่มี)'}")
    if client.model not in models:
        print(f"!! ยังไม่มีโมเดล '{client.model}' — รัน:  ollama pull {client.model}")
        if args.check:
            return 1
        return 3

    if args.check:
        return 0

    if args.interactive:
        interactive(client)
        return 0

    results = run_scenarios(client, args.scenario or [], stream=args.stream)

    if args.json:
        with open(args.json, "w", encoding="utf-8") as fh:
            json.dump({"model": client.model, "host": client.host, "results": results}, fh, ensure_ascii=False, indent=2)
        print(f"\nบันทึกผล {len(results)} scenario ไปที่ {args.json}")

    return 0


if __name__ == "__main__":
    sys.exit(main())
