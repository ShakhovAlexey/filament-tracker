"""makerdepot.co.il (WooCommerce, тема Woodmart).

Каталог при каждом открытии перемешивает порядок, поэтому листать страницы ненадёжно.
Делаем в два шага:
  1. со страниц каталога и его подкатегорий собираем адреса товаров;
  2. на странице каждого товара берём все цвета из data-product_variations
     (цена, старая цена, наличие) и названия цветов из списка выбора.
"""
import html as htmllib
import json
import re
import time
from urllib.parse import urljoin

from bs4 import BeautifulSoup
from normalize import NOT_FILAMENT, build_item
from .common import DELAY, to_price

BASE = "https://makerdepot.co.il"
CATALOG = BASE + "/product-category/3d-printing/3d-filaments/"


def product_links(html):
    """Адреса товаров (без ?цвет=) и подкатегорий филамента со страницы каталога."""
    soup = BeautifulSoup(html, "html.parser")
    products = {a["href"].split("?")[0] for a in soup.select("div.wd-product .wd-entities-title a[href]")}
    subcats = {a["href"].split("?")[0] for a in soup.select("a[href]")
               if a["href"].startswith(CATALOG) and a["href"].split("?")[0] != CATALOG and "/page/" not in a["href"]}
    return products, subcats


def bundle_weight(title):
    """«באנדל 4 יחידות» — набор из 4 катушек по 1 кг."""
    m = re.search(r"(\d+)\s*יחידות", title)
    return f"{m.group(1)}kg" if m and "באנדל" in title else ""


def parse_product(html, url, store="makerdepot", store_name="MakerDepot", brand=""):
    soup = BeautifulSoup(html, "html.parser")
    h1 = soup.select_one("h1")
    if not h1:
        return []
    name = h1.get_text(" ", strip=True)
    if NOT_FILAMENT.search(name):
        return []
    img = soup.select_one("meta[property='og:image']")
    image = img.get("content") if img else None
    wh = bundle_weight(name)
    form = soup.select_one("form.variations_form")
    out = []
    if form and form.get("data-product_variations") not in (None, "false"):
        labels = {}
        for sel in form.select("select[name^=attribute]"):
            for o in sel.select("option"):
                if o.get("value"):
                    labels[(sel["name"], o["value"])] = o.get_text(" ", strip=True)
        for v in json.loads(htmllib.unescape(form["data-product_variations"])):
            attrs = v.get("attributes", {})
            color = " ".join(labels.get((k, val), val.replace("-", " ")) for k, val in attrs.items() if val)
            price = v.get("display_price")
            if not price:
                continue
            reg = v.get("display_regular_price")
            q = "&".join(f"{k}={val}" for k, val in attrs.items())
            out.append(build_item(
                store, store_name, str(v.get("variation_id")), f"{name} – {color}".strip(" –"),
                f"{url}?{q}" if q else url, float(price),
                float(reg) if reg and float(reg) > float(price) else None, bool(v.get("is_in_stock")),
                brand_hint=brand, color_hint=color, image=(v.get("image") or {}).get("thumb_src") or image, weight_hint=wh,
            ))
    else:  # простой товар без выбора цвета
        pr = soup.select_one(".summary .price") or soup.select_one(".price")
        prices = to_price(pr.get_text(" ")) if pr else []
        if prices:
            stock = soup.select_one(".summary .stock")
            in_stock = not (stock and "out-of-stock" in stock.get("class", []))
            out.append(build_item(store, store_name, url.rstrip("/").split("/")[-1], name, url,
                                  min(prices), max(prices) if max(prices) > min(prices) else None,
                                  in_stock, brand_hint=brand, image=image, weight_hint=wh))
    return out


def _get(sess, url):
    """Страница или None, если её нет (404 после последней страницы)."""
    wait = DELAY - (time.time() - sess._last)
    if wait > 0:
        time.sleep(wait)
    r = sess.s.get(url, timeout=30)
    sess._last = time.time()
    if r.status_code == 404:
        return None
    r.raise_for_status()
    return r.text


def collect(sess, store="makerdepot", store_name="MakerDepot", base=CATALOG):
    products, todo, done = set(), [base], set()
    while todo:  # каталог и подкатегории, все страницы
        cat = todo.pop(0)
        if cat in done:
            continue
        done.add(cat)
        for page in range(1, 20):
            text = _get(sess, cat if page == 1 else urljoin(cat, f"page/{page}/"))
            if text is None:
                break
            found, subcats = product_links(text)
            todo += [c for c in subcats if c not in done]
            if not found:
                break
            products |= found
    out = []
    for url in sorted(products):
        text = _get(sess, url)
        if text:
            out += parse_product(text, url, store, store_name)
    return out
