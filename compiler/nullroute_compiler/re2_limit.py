"""Conservative RE2 compile-size check for Chrome ``regexFilter`` rules.

Chromium compiles every declarativeNetRequest ``regexFilter`` with
``RE2::Options::set_max_mem(2 << 10)`` (2 KB; see
``extensions/browser/api/declarative_net_request/utils.cc`` and
``constants.h: kRegexMaxMemKb``).  ``RE2::Init`` hands two thirds of that
budget to the forward program. Measured against Chromium 159 with
``declarativeNetRequest.isRegexSupported`` (literals, ``.``, classes, counted
repeats and alternations, growing one step at a time), the program may hold at
most 113 instructions. Oversized regex rules are rejected by Chrome; the other
rules in the ruleset can still load.

This module estimates the forward program's instruction count without linking
RE2.  It is deliberately conservative (``MAX_INSTRUCTIONS`` leaves a wide
margin below the real cap) and can split a literal alternation such as
``(?:club|bid|xyz)`` into several equivalent rules so the coverage survives.
Anything that cannot be split is reported unfitted and dropped by the caller.
"""
from __future__ import annotations

from functools import lru_cache

try:  # Python 3.11+
    from re import _constants as _sre_const
    from re import _parser as _sre_parse
except ImportError:  # pragma: no cover - Python 3.10
    import sre_constants as _sre_const
    import sre_parse as _sre_parse

# A little below the measured cap of 113, for estimator uncertainty. The
# extension's e2e test asks Chromium about every compiled regex rule.
MAX_INSTRUCTIONS = 110

_META = set(".*+?[](){}|^$\\")
_QUANTIFIER = set("?*+{")
# Characters that are literal in RE2 without an escape, plus simple escapes.
_LITERAL_BRANCH_CHARS = set(
    "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789_-"
)
_ESCAPABLE = set(".^$*+?()[]{}|\\/-")


def _category_ranges(cat) -> list[tuple[int, int]]:
    """ASCII/Latin-1 byte ranges RE2 gives a Perl character category."""
    if cat is getattr(_sre_const, "CATEGORY_DIGIT", None):
        return [(48, 57)]
    if cat is getattr(_sre_const, "CATEGORY_NOT_DIGIT", None):
        return [(0, 47), (58, 255)]
    if cat is getattr(_sre_const, "CATEGORY_WORD", None):
        return [(48, 57), (65, 90), (95, 95), (97, 122)]
    if cat is getattr(_sre_const, "CATEGORY_NOT_WORD", None):
        return [(0, 47), (58, 64), (91, 94), (96, 96), (123, 255)]
    if cat is getattr(_sre_const, "CATEGORY_SPACE", None):
        return [(9, 13), (32, 32)]
    if cat is getattr(_sre_const, "CATEGORY_NOT_SPACE", None):
        return [(0, 8), (14, 31), (33, 255)]
    return [(0, 255)]


def _merge_ranges(ranges: list[tuple[int, int]]) -> list[tuple[int, int]]:
    merged: list[list[int]] = []
    for lo, hi in sorted(ranges):
        lo, hi = max(lo, 0), min(hi, 255)
        if lo > hi:
            continue
        if merged and lo <= merged[-1][1] + 1:
            merged[-1][1] = max(merged[-1][1], hi)
        else:
            merged.append([lo, hi])
    return [(lo, hi) for lo, hi in merged]


def _class_ranges(items) -> list[tuple[int, int]]:
    negated = False
    ranges: list[tuple[int, int]] = []
    for op, av in items:
        if op is _sre_const.NEGATE:
            negated = True
        elif op is _sre_const.LITERAL:
            if isinstance(av, int):
                ranges.append((av, av))
        elif op is _sre_const.RANGE:
            ranges.append((av[0], av[1]))
        elif op is _sre_const.CATEGORY:
            ranges.extend(_category_ranges(av))
        else:
            ranges.append((0, 255))
    ranges = _merge_ranges(ranges)
    if not negated:
        return ranges
    complement: list[tuple[int, int]] = []
    cur = 0
    for lo, hi in ranges:
        if lo > cur:
            complement.append((cur, lo - 1))
        cur = hi + 1
    if cur <= 255:
        complement.append((cur, 255))
    return complement


def _walk(data) -> tuple[int, bool]:
    """Return (estimated instructions, can match the empty string)."""
    total = 0
    nullable = True
    for op, av in data:
        token_nullable = False
        if op is _sre_const.LITERAL:
            total += 1
        elif op is _sre_const.NOT_LITERAL:
            total += 3
        elif op is _sre_const.ANY:
            total += 3  # [^\\n] is two byte ranges joined by an Alt
        elif op is _sre_const.IN:
            k = len(_class_ranges(av))
            total += 1 if k <= 1 else 2 * k - 1
        elif op is _sre_const.BRANCH:
            branches = [_walk(sub) for sub in av[1]]
            total += sum(c for c, _ in branches) + len(branches) - 1
            token_nullable = any(n for _, n in branches)
        elif op is _sre_const.SUBPATTERN:
            c, token_nullable = _walk(av[3])
            total += c if av[3] else 1  # empty group compiles to a Nop
        elif op in (_sre_const.MAX_REPEAT, _sre_const.MIN_REPEAT):
            mn, mx, sub = av
            c, sub_nullable = _walk(sub)
            if mx == _sre_const.MAXREPEAT:
                if mn <= 1:
                    total += c + 1
                    if mn == 0 and sub_nullable:
                        total += 1  # Star(nullable) is Quest(Plus(a))
                else:
                    total += mn * c + 1
                token_nullable = mn == 0 or sub_nullable
            elif mn == 0 and mx == 0:
                total += 1
                token_nullable = True
            else:
                total += mx * c + (mx - mn)
                token_nullable = mn == 0 or sub_nullable
        elif op is _sre_const.AT:
            total += 1
            token_nullable = True
        elif op in (_sre_const.ASSERT, _sre_const.ASSERT_NOT):
            c, _ = _walk(av[1])
            total += 1 + c
            token_nullable = True
        elif op is getattr(_sre_const, "ATOMIC_GROUP", None):
            c, token_nullable = _walk(av)
            total += c
        else:
            total += 1
        nullable = nullable and token_nullable
    return total, nullable


def _strip_anchors(pattern: str) -> str:
    """Remove ^ / $ RE2 hoists into Prog flags, and the fixed literal prefix
    ``RE2::Init`` strips via ``RequiredPrefix`` (it is not compiled into prog).
    """
    anchored_start = False
    if pattern.startswith("^"):
        anchored_start = True
        pattern = pattern[1:]
        i = 0
        while i < len(pattern):
            ch = pattern[i]
            if ch == "\\":
                if i + 1 < len(pattern) and pattern[i + 1] in _ESCAPABLE:
                    step = 2
                else:
                    break
            elif ch in _META:
                break
            else:
                step = 1
            # A quantified literal belongs to the suffix program.
            if i + step < len(pattern) and pattern[i + step] in _QUANTIFIER:
                break
            i += step
        pattern = pattern[i:]
    if pattern.endswith("$") and (len(pattern) < 2 or pattern[-2] != "\\"):
        pattern = pattern[:-1]
    return pattern


@lru_cache(maxsize=4096)
def estimate(pattern: str) -> int:
    """Estimated number of instructions in RE2's forward program.

    Raises ValueError for patterns the Python parser cannot read; RE2's syntax
    is close enough for the filter lists we compile and the caller treats an
    unreadable pattern as unsupported.
    """
    body = _strip_anchors(pattern)
    if not body:
        instructions = 1  # empty program compiles to a single Nop
    else:
        instructions, _ = _walk(_sre_parse.parse(body).data)
    # +1 for the trailing Match instruction; +2 for RE2's unanchored `.*?`
    # prelude when the pattern is not anchored at the start.
    return instructions + 1 + (0 if pattern.startswith("^") else 2)


def fits(pattern: str, max_instructions: int = MAX_INSTRUCTIONS) -> bool:
    try:
        return estimate(pattern) <= max_instructions
    except Exception:
        return False


# --------------------------------------------------------------------------
# Literal alternation splitting
# --------------------------------------------------------------------------
def _find_alt_groups(pattern: str) -> list[tuple[int, int, list[str]]]:
    """Find parenthesised alternations whose branches are pure literals.

    Returns (start, end, branches) sorted innermost/shortest first.  The
    branches carry no regex metacharacters, so replacing the group with a
    subset of its branches preserves meaning (union of matches).
    """
    groups: list[tuple[int, int, list[str]]] = []
    stack: list[tuple[int, int, bool] | None] = []  # (start, open_len, candidate)
    in_class = False
    i = 0
    while i < len(pattern):
        ch = pattern[i]
        if ch == "\\":
            i += 2
            continue
        if in_class:
            if ch == "]":
                in_class = False
            i += 1
            continue
        if ch == "[":
            in_class = True
            i += 1
            continue
        if ch == "(":
            if pattern.startswith("(?:", i):
                stack.append((i, 3, True))
            elif i + 1 < len(pattern) and pattern[i + 1] == "?":
                stack.append(None)
            else:
                stack.append((i, 1, True))
            i += 1
            continue
        if ch == ")":
            entry = stack.pop() if stack else None
            if entry is not None:
                start, open_len, _ = entry
                content = pattern[start + open_len:i]
                branches = _split_top_level(content)
                if len(branches) >= 2 and all(_is_literal_branch(b) for b in branches):
                    groups.append((start, i + 1, branches))
            i += 1
            continue
        i += 1
    groups.sort(key=lambda g: (g[1] - g[0]))
    return groups


def _split_top_level(content: str) -> list[str]:
    parts: list[str] = []
    depth = 0
    in_class = False
    cur: list[str] = []
    i = 0
    while i < len(content):
        ch = content[i]
        if ch == "\\":
            cur.append(content[i:i + 2])
            i += 2
            continue
        if in_class:
            if ch == "]":
                in_class = False
            cur.append(ch)
            i += 1
            continue
        if ch == "[":
            in_class = True
            cur.append(ch)
            i += 1
            continue
        if ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
        elif ch == "|" and depth == 0:
            parts.append("".join(cur))
            cur = []
            i += 1
            continue
        cur.append(ch)
        i += 1
    parts.append("".join(cur))
    return parts


def _is_literal_branch(branch: str) -> bool:
    if not branch:
        return False
    i = 0
    while i < len(branch):
        ch = branch[i]
        if ch == "\\":
            if i + 1 < len(branch) and branch[i + 1] in _ESCAPABLE:
                i += 2
                continue
            return False
        if ch not in _LITERAL_BRANCH_CHARS:
            return False
        i += 1
    return True


def _candidate_splits(pattern: str, max_instructions: int) -> list[list[str]]:
    """All ways to split one literal alternation group into chunks that each
    individually fit (except possibly single-branch chunks, left for deeper
    recursion)."""
    results: list[list[str]] = []
    for start, end, branches in _find_alt_groups(pattern):
        prefix, suffix = pattern[:start], pattern[end:]
        chunks: list[list[str]] = []
        cur: list[str] = []
        for branch in branches:
            trial = cur + [branch]
            trial_pat = prefix + "(?:" + "|".join(trial) + ")" + suffix
            if cur and not fits(trial_pat, max_instructions):
                chunks.append(cur)
                cur = [branch]
            else:
                cur = trial
        if cur:
            chunks.append(cur)
        if len(chunks) <= 1:
            continue
        results.append([
            prefix + "(?:" + "|".join(chunk) + ")" + suffix for chunk in chunks
        ])
    return results


@lru_cache(maxsize=4096)
def _fit(pattern: str, max_instructions: int, depth: int) -> tuple[str, ...]:
    try:
        if estimate(pattern) <= max_instructions:
            return (pattern,)
    except Exception:
        return ()
    if depth <= 0:
        return ()
    for pieces in _candidate_splits(pattern, max_instructions):
        out: list[str] = []
        for piece in pieces:
            sub = _fit(piece, max_instructions, depth - 1)
            if not sub:
                break
            out.extend(sub)
        else:
            return tuple(dict.fromkeys(out))
    return ()


def fit(pattern: str, max_instructions: int = MAX_INSTRUCTIONS) -> list[str]:
    """Return equivalent regexes that fit Chrome's limit, or [] if none do.

    Over-budget alternations of literal branches are split into several rules;
    everything else that is too large is dropped.  The input list order is
    preserved and duplicates removed.
    """
    return list(_fit(pattern, max_instructions, 8))
