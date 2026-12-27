"""NullRoute's own rules for ad loaders that change their domain all the time (data/nullroute-extra.txt)."""
import re
from pathlib import Path

import pytest

from nullroute_compiler.abp import parse_abp
from nullroute_compiler.targets import chrome

LINES = (Path(__file__).parents[1] / "data/nullroute-extra.txt").read_text(encoding="utf-8").splitlines()
FILTERS = parse_abp(LINES).network

LOADERS = [
    "https://45eijvhgj2.com/7f/c9/67/7fc96726c867fe9269558baed7920390.js",
    "https://djv99sxoqpv11.cloudfront.net/?xsvjd=740227",
    "https://qxwvbnzz.com/tag.min.js",
    "https://qxwvbnzz.com/401/1234567",
    "https://qd.shewersslurp.com/r5Qe8acfB08mO/152931",
    "https://822xwo7bovw.bfotlflzb7t9q842.cfd/kVk1K12rP66/gVEnE",
]
ORDINARY = [
    "https://cdn.example.com/ab/12/widget.js",
    "https://static.example.com/ab/cd/ef/main.js",
    "https://d3e54v103j8qbb.cloudfront.net/js/jquery-3.5.1.min.dc5e7f18c8.js?site=5f1",
    "https://cdn.example.com/js/tag.min.js",
    "https://www.googletagmanager.com/gtag/js?id=G-1",
    "https://js.example.com/v3/123456",
    "https://example.com/404/page.js",
    "https://cdn.player.shop/embed/v2/index",
]


def matches(url):
    return [f for f in FILTERS if f.regex_pattern and re.search(f.regex_pattern, url)]


def test_every_line_becomes_a_chrome_rule():
    rules, stats = chrome.to_dnr(FILTERS)
    assert len(FILTERS) == sum(1 for line in LINES if line and not line.startswith("!")) == len(rules)
    assert not stats.get("regex_oversize_dropped")


@pytest.mark.parametrize("url", LOADERS)
def test_recognises_loaders_on_any_domain(url):
    assert matches(url)


@pytest.mark.parametrize("url", ORDINARY)
def test_leaves_ordinary_scripts_alone(url):
    assert not matches(url)


def test_only_ever_third_party_scripts():
    for f in FILTERS:
        if f.regex_pattern:
            assert f.party == "third" and f.resource_types == {"script"}, f
