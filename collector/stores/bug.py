"""bug.co.il — карточки в каталоге /3d-printers-filament?page=N.
Каждый цвет — отдельная карточка, цвет есть в адресе (/brand/bambulab/petg/hf/green).
Наличие в каталоге не показано -> in_stock = None (неизвестно).
"""
import re

from bs4 import BeautifulSoup
from normalize import build_item, is_filament
from .common import to_price

BASE = "https://www.bug.co.il"


def parse_page(html, store="bug", store_name="Bug"):
    soup = BeautifulSoup(html, "html.parser")
    out = []
    for card in soup.select("div.bordered-product"):
        a = card.select_one("h4 a")
        if not a:
            continue
        href = a.get("href", "")
        title = a.get("title") or a.get_text(" ", strip=True)
        title = title.replace("לפרטים ורכישה של", "").replace("לחצו כאן", "").strip()
        prices = to_price(card.select_one(".price").get_text(" ") if card.select_one(".price") else "")
        if not prices:
            continue
        brand_img = card.select_one("img.manufacturer-icon")
        brand = brand_img.get("alt", "") if brand_img else ""
        # цвет из адреса: всё после типа материала — английские слова
        slug_words = " ".join(href.strip("/").split("/")[2:]).replace("-", " ")
        if not is_filament(title + " סליל"):
            continue
        pid_tag = card.select_one("[data-productid]")
        pid = pid_tag["data-productid"] if pid_tag else href
        img = card.select_one("a.image img")
        out.append(build_item(store, store_name, f"{pid}:{href}", title, BASE + href,
                              min(prices), max(prices) if len(prices) > 1 else None,
                              None, brand_hint=brand, color_hint=slug_words,
                              image=(BASE + img["data-original"]) if img and img.get("data-original", "").startswith("/") else None,
                              weight_hint=slug_words))
    return out


AVAIL = re.compile(r'"availability"\s*:\s*"https?://schema\.org/(\w+)"')


def stock_from_page(html):
    """Наличие из служебных данных страницы товара (schema.org Product → offers.availability)."""
    m = AVAIL.search(html)
    if not m:
        return None
    return m.group(1) in ("InStock", "LimitedAvailability", "OnlineOnly", "InStoreOnly")


def collect(sess, store="bug", store_name="Bug", base=BASE):
    out, seen, page = [], set(), 1
    while page <= 30:
        html = sess.get(f"{base}/3d-printers-filament", params={"page": page}).text
        items = [i for i in parse_page(html, store, store_name) if i["id"] not in seen]
        if not items:
            break
        for i in items:
            seen.add(i["id"])
        out += items
        page += 1
    # наличие видно только на странице самой катушки
    for it in out:
        try:
            it["in_stock"] = stock_from_page(sess.get(it["url"]).text)
        except Exception:  # одна страница не открылась — наличие остаётся «неизвестно»
            pass
    return out
