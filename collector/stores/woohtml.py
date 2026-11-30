"""Обычные страницы каталога магазинов на WooCommerce (3D-Design, Piitel и подобные).

Карточка товара: li.product / div.product.type-product (в т.ч. Elementor-сетки).
Цена: .price (старая и новая), наличие: класс outofstock, цвет: класс pa_color-<slug>.
Следующая страница: ссылка a.next.
"""
import re
from urllib.parse import unquote

from bs4 import BeautifulSoup
from normalize import NOT_FILAMENT, build_item, is_filament
from .common import to_price


def parse_page(html, store, store_name, strict=False):
    soup = BeautifulSoup(html, "html.parser")
    out, seen = [], set()
    for card in soup.select("li.product, div.product.type-product"):
        cls = card.get("class", [])
        pid = next((c[5:] for c in cls if re.fullmatch(r"post-\d+", c)), None)
        if not pid or pid in seen:
            continue
        seen.add(pid)
        t = card.select_one(".woocommerce-loop-product__title, .product_title, h2, h3")
        title = t.get_text(" ", strip=True) if t else ""
        a = (t.select_one("a[href]") if t else None) or card.select_one("a.woocommerce-LoopProduct-link, a[href*='/product'], a[href*='/shop/']")
        pr = card.select_one(".price")
        if not (title and a and pr) or NOT_FILAMENT.search(title):
            continue
        # strict: в категории бывают принтеры и ручки — берём только то, что названо филаментом/катушкой
        if strict and not is_filament(title):
            continue
        prices = to_price(pr.get_text(" "))
        if not prices:
            continue
        color_slug = " ".join(unquote(c[9:]).replace("-", " ") for c in cls if c.startswith("pa_color-"))
        img = card.select_one("img")
        image = img and (img.get("data-src") or img.get("src"))
        out.append(build_item(
            store, store_name, pid, title, a["href"],
            min(prices), max(prices) if max(prices) > min(prices) else None,
            "outofstock" not in cls, color_hint=color_slug,
            image=image if image and image.startswith("http") else None,
        ))
    nxt = soup.select_one("a.next, a.page-numbers.next")
    return out, (nxt["href"] if nxt and nxt.get("href") else None)


def collect(sess, store, store_name, base, strict=False):
    out, seen, url = [], set(), base
    for _ in range(40):
        items, nxt = parse_page(sess.get(url).text, store, store_name, strict)
        new = [i for i in items if i["id"] not in seen]
        for i in new:
            seen.add(i["id"])
        out += new
        if not nxt or not new:
            break
        url = nxt
    return out
