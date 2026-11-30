"""3dshop.co.il — каталог отдаёт JSON по /filter?categories=1&page=N,
в поле "result" лежит HTML карточек (.product_item). Каждый цвет — своя карточка.
Сайт за Cloudflare: если сборщик получит 403, магазин помечается как недоступный.
"""
from bs4 import BeautifulSoup
from normalize import NOT_FILAMENT, build_item
from .common import to_price

BASE = "https://3dshop.co.il"


def parse_result(html, store="3dshop", store_name="3Dshop"):
    soup = BeautifulSoup(html, "html.parser")
    out = []
    for card in soup.select(".product_item"):
        t = card.select_one(".title")
        link = card.select_one("a[href*='/product/']")
        pr = card.select_one(".price")
        if not (t and link and pr):
            continue
        prices = to_price(pr.get_text(" "))
        if not prices:
            continue
        title = t.get_text(" ", strip=True)
        if NOT_FILAMENT.search(title):  # стержни для 3D-ручки, пробники, аксессуары
            continue
        brand = card.select_one(".brand_name")
        stock = card.select_one(".inventory")
        stock_txt = stock.get_text(" ", strip=True) if stock else ""
        in_stock = None if not stock_txt else ("אזל" not in stock_txt)
        img = card.select_one("img")
        href = link["href"]
        out.append(build_item(store, store_name, href.split("/product/")[-1], title, BASE + href,
                              prices[0], max(prices) if len(prices) > 1 else None, in_stock,
                              brand_hint=brand.get_text(strip=True) if brand else "",
                              image=img.get("src") if img else None))
    return out


def collect(sess, store="3dshop", store_name="3Dshop", base=BASE):
    out, seen, page = [], set(), 1
    while page <= 200:
        j = sess.get(f"{base}/filter", params={"categories": 1, "page": page},
                     headers={"X-Requested-With": "XMLHttpRequest"}).json()
        items = [i for i in parse_result(j.get("result", ""), store, store_name) if i["id"] not in seen]
        if not items:
            break
        for i in items:
            seen.add(i["id"])
        out += items
        page += 1
    return out
