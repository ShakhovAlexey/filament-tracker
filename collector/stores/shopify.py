"""Магазины на Shopify: открытый список товаров /products.json (разрешён в robots.txt).
Каждый вариант (цвет/вес) — отдельная катушка. Проверено на 3dfarm.biz (AGF Israel).
"""
from normalize import NOT_FILAMENT, build_item, is_filament


def parse_products(products, store, store_name, base):
    out = []
    for p in products:
        title = p.get("title", "")
        tags = " ".join(p.get("tags", [])) if isinstance(p.get("tags"), list) else str(p.get("tags", ""))
        if NOT_FILAMENT.search(title) or not is_filament(f"{title} {p.get('product_type', '')} {tags}"):
            continue
        img = (p.get("images") or [{}])[0].get("src")
        for v in p.get("variants", []):
            vt = "" if v.get("title") in (None, "Default Title") else v["title"]
            price = float(v.get("price") or 0)
            if not price:
                continue
            reg = float(v["compare_at_price"]) if v.get("compare_at_price") else None
            grams = v.get("grams") or 0
            out.append(build_item(
                store, store_name, str(v["id"]), f"{title} {vt}".strip(),
                f"{base}/products/{p['handle']}" + (f"?variant={v['id']}" if vt else ""),
                price, reg if reg and reg > price else None, bool(v.get("available")),
                brand_hint=p.get("vendor", ""), color_hint=vt, image=img,
                weight_hint=f"{grams}g" if grams >= 100 else "",
            ))
    return out


def collect(sess, store, store_name, base):
    out = []
    for page in range(1, 30):
        products = sess.get(f"{base}/products.json", params={"limit": 250, "page": page}).json().get("products", [])
        if not products:
            break
        out += parse_products(products, store, store_name, base)
    return out
