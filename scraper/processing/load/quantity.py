"""Parse a free-text ingredient quantity ("1,000 กรัม", "2/3 ช้อนชา", "ตามชอบ")
into (Decimal amount, unit str) for recipe_ingredient.quantity / .unit.

Anything that is not a single clean leading number keeps quantity/unit = None —
recipe_ingredient.quantity_text always preserves the original string.
"""

from __future__ import annotations

import re
from decimal import Decimal, InvalidOperation

_VULGAR = {
    "½": "1/2", "⅓": "1/3", "⅔": "2/3", "¼": "1/4", "¾": "3/4",
    "⅕": "1/5", "⅖": "2/5", "⅗": "3/5", "⅘": "4/5",
    "⅙": "1/6", "⅚": "5/6", "⅛": "1/8", "⅜": "3/8", "⅝": "5/8", "⅞": "7/8",
}
_THAI_DIGITS = str.maketrans("๐๑๒๓๔๕๖๗๘๙", "0123456789")

_NUMERIC_MAX = Decimal(10) ** 6           # recipe_ingredient.quantity is NUMERIC(8,2)
_LEAD_RE = re.compile(r"^([\d][\d.,]*(?:/\d+)?(?:\s*\+?\s*\d+/\d+)?)\s*(.*)$")


def _to_decimal(token: str) -> Decimal | None:
    token = token.replace(",", "").strip()
    mixed = re.fullmatch(r"(\d+)\s*\+?\s*(\d+)/(\d+)", token)
    if mixed:
        whole, num, den = map(int, mixed.groups())
        return None if den == 0 else Decimal(whole) + Decimal(num) / Decimal(den)
    frac = re.fullmatch(r"(\d+)/(\d+)", token)
    if frac:
        num, den = map(int, frac.groups())
        return None if den == 0 else Decimal(num) / Decimal(den)
    try:
        return Decimal(token)
    except InvalidOperation:
        return None


def parse_quantity(text: str | None) -> tuple[Decimal | None, str | None]:
    raw = (text or "").strip()
    if not raw:
        return None, None

    s = raw.translate(_THAI_DIGITS)
    for glyph, repl in _VULGAR.items():
        s = s.replace(glyph, f" {repl} ")
    s = re.sub(r"\s+", " ", s).strip()

    if re.search(r"\d\s*[-–—]\s*\d", s):          # a range ("4-5 เม็ด") — not a single value
        return None, None
    if not s[:1].isdigit():                        # doesn't start with a number
        return None, None

    match = _LEAD_RE.match(s)
    if not match:
        return None, None
    amount = _to_decimal(match.group(1))
    if amount is None or amount < 0 or amount >= _NUMERIC_MAX:
        return None, None

    unit = match.group(2).strip(" .,/-")
    if unit[:1] in {"+", "/"} or unit[:1].isdigit():   # leftover number structure -> not clean
        return None, None
    return amount.quantize(Decimal("0.01")), (unit[:30] or None)
