"""WooCommerce-магазины, где цвета — варианты одного товара (Kingroon Israel и подобные).
1. Со страниц категории (и следующих по a.next) собираем ссылки на товары.
2. На странице товара берём все цвета из data-product_variations (тот же разбор, что у MakerDepot).
brand — бренд по умолчанию, если магазин продаёт один бренд и не пишет его в названии.
"""
from bs4 import BeautifulSoup

from .makerdepot import _get, parse_product


def product_links(html):
    soup = BeautifulSoup(html, "html.parser")
    links = {a["href"].split("?")[0] for c in soup.select("div.product.type-product, li.product")
             for a in c.select("a[href*='/product/']")}
    nxt = soup.select_one("a.next, a.page-numbers.next")
    return links, (nxt["href"] if nxt and nxt.get("href") else None)


def collect(sess, store, store_name, base, brand=""):
    links, url = set(), base
    for _ in range(30):
        text = _get(sess, url)
        if text is None:
            break
        found, url = product_links(text)
        links |= found
        if not url:
            break
    out = []
    for link in sorted(links):
        text = _get(sess, link)
        if text:
            out += parse_product(text, link, store, store_name, brand=brand)
    return out
