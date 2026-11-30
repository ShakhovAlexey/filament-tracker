"""Магазины на WooCommerce: открытый Store API (/wp-json/wc/store/v1/products).
Проверено на spider3d.co.il. Подходит и для других Woo-магазинов, если API у них открыт.
"""
import html
from normalize import NOT_FILAMENT, build_item, is_filament


def _price(p, key):
    v = p["prices"].get(key)
    if v in (None, "", "0"):
        return None
    return int(v) / (10 ** p["prices"].get("currency_minor_unit", 2))


def _attr(p, *names):
    for a in p.get("attributes", []):
        if any(n in (a.get("name") or "").lower() for n in names):
            return " ".join(t.get("name", "") for t in a.get("terms", []))
    return ""


def parse_product(store, store_name, p):
    title = html.unescape(p.get("name", ""))
    cats = " ".join(c.get("name", "") for c in p.get("categories", []))
    if NOT_FILAMENT.search(title):
        return None
    if not is_filament(f"{title} {cats}") and "פילמנט" not in cats:
        return None
    price = _price(p, "price")
    if not price:
        return None
    brand = " ".join(b.get("name", "") for b in p.get("brands", [])) or _attr(p, "מותג", "brand")
    color = _attr(p, "צבע", "color", "colour")
    img = (p.get("images") or [{}])[0].get("thumbnail")
    return build_item(store, store_name, p["id"], title, p.get("permalink"),
                      price, _price(p, "regular_price"), bool(p.get("is_in_stock")),
                      brand_hint=brand, color_hint=color, image=img)


def collect(sess, store, store_name, base):
    out, page = [], 1
    api = f"{base.rstrip('/')}/wp-json/wc/store/v1/products"
    while True:
        r = sess.get(api, params={"per_page": 100, "page": page})
        batch = r.json()
        if not batch:
            break
        for p in batch:
            if p.get("type") == "variable" and p.get("variations"):
                # каждый цвет — отдельная вариация, у неё своя цена и наличие
                for v in p["variations"][:60]:
                    vp = sess.get(f"{api}/{v['id']}").json()
                    vp.setdefault("categories", p.get("categories", []))
                    vp.setdefault("brands", p.get("brands", []))
                    it = parse_product(store, store_name, vp)
                    if it:
                        out.append(it)
            else:
                it = parse_product(store, store_name, p)
                if it:
                    out.append(it)
        total = int(r.headers.get("X-WP-TotalPages", page))
        if page >= total:
            break
        page += 1
    return out
