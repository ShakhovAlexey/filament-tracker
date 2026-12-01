"""Главный скрипт сборщика. Запуск: python collector/collect.py

Пишет в data/:
  latest.json   — все катушки сейчас (это читает приложение)
  history.json  — история цен по каждой катушке (только изменения)
  changes.json  — что изменилось с прошлого запуска (подешевело, появилось)
"""
import json
import sys
import traceback
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))

from functools import partial  # noqa: E402

from stores import bug, makerdepot, shop3d, shopify, woo, woohtml, woovariants  # noqa: E402
from stores.common import Session  # noqa: E402

DATA = Path(__file__).parent.parent / "data"
BIG_DROP = 0.15  # «общее» уведомление: подешевело на 15% и больше
HISTORY_LIMIT = 90

STORES = [
    # (код, название, функция сбора, адрес)
    ("spider3d", "Spider3D", woo.collect, "https://www.spider3d.co.il"),
    ("bug", "Bug", bug.collect, bug.BASE),
    ("3dshop", "3Dshop", shop3d.collect, shop3d.BASE),
    ("makerdepot", "MakerDepot", makerdepot.collect, makerdepot.CATALOG),
    ("3ddesign", "3D-Design", woohtml.collect,
     "https://www.3d-design.co.il/product-category/%D7%A4%D7%99%D7%9C%D7%9E%D7%A0%D7%98-%D7%9C%D7%9E%D7%93%D7%A4%D7%A1%D7%95%D7%AA-%D7%AA%D7%9C%D7%AA-%D7%9E%D7%99%D7%9E%D7%93/"),
    ("3dfarm", "3D Farm", shopify.collect, "https://3dfarm.biz"),  # магазин AGF Israel
    ("kingroon", "Kingroon", partial(woovariants.collect, brand="Kingroon"),  # магазин бренда Kingroon
     "https://kingroon.co.il/product-category/%D7%97%D7%95%D7%9E%D7%A8%D7%99-%D7%92%D7%9C%D7%9D/%D7%A4%D7%99%D7%9C%D7%9E%D7%A0%D7%98%D7%99%D7%9D/"),
    ("piitel", "Piitel", partial(woohtml.collect, strict=True),  # в категории есть и принтеры
     "https://piitel.co.il/cats/%D7%9E%D7%93%D7%A4%D7%A1%D7%95%D7%AA-%D7%AA%D7%9C%D7%AA-%D7%9E%D7%99%D7%9E%D7%93/"),
]


# Бесплатная доставка: с какой суммы заказа (₪). None — бесплатной доставки нет или условие не найдено.
# Проверено по страницам доставки магазинов 01.12.2026.
SHIPPING = {
    "bug": {"free_from": 450, "note": "Курьером бесплатно от 450 ₪, в постомат (לוקר) — от 99 ₪"},
    "3dshop": {"free_from": 600, "note": "Бесплатно от 600 ₪"},
    "makerdepot": {"free_from": 400, "note": "Бесплатно от 400 ₪, самовывоз в Ганот"},
    "3dfarm": {"free_from": None, "note": "Бесплатной нет: 35 ₪ за коробку до 11 катушек, самовывоз в Хайфе"},
    "piitel": {"free_from": None, "note": "Бесплатной нет: курьер 37 ₪, постомат 21 ₪, самовывоз в Нетании"},
    "spider3d": {"free_from": None, "note": "Условия доставки — на сайте магазина"},
    "3ddesign": {"free_from": None, "note": "Условия доставки — в корзине на сайте"},
    "kingroon": {"free_from": None, "note": "Условия доставки — в корзине на сайте"},
}


def load(name, default):
    p = DATA / name
    return json.loads(p.read_text("utf-8")) if p.exists() else default


def save(name, obj):
    (DATA / name).write_text(json.dumps(obj, ensure_ascii=False, separators=(",", ":")), "utf-8")


def ship(code):
    s = SHIPPING.get(code, {})
    return {"free_shipping_from": s.get("free_from"), "shipping_note": s.get("note")}


def diff(old_items, new_items, now):
    old = {i["id"]: i for i in old_items}
    changes = []
    for it in new_items:
        o = old.get(it["id"])
        if not o:
            if old_items:  # в первый запуск не считаем всё «новым»
                changes.append({"type": "new", "id": it["id"], "price": it["price"]})
            continue
        if it["price"] < o["price"]:
            drop = (o["price"] - it["price"]) / o["price"]
            changes.append({"type": "price_drop", "id": it["id"], "old": o["price"],
                            "price": it["price"], "drop_pct": round(drop * 100, 1),
                            "big": drop >= BIG_DROP})
        elif it["price"] > o["price"]:
            changes.append({"type": "price_up", "id": it["id"], "old": o["price"], "price": it["price"]})
        if o.get("in_stock") is False and it.get("in_stock") is True:
            changes.append({"type": "back_in_stock", "id": it["id"], "price": it["price"]})
    return {"time": now, "changes": changes}


def update_history(history, items, today):
    for it in items:
        h = history.setdefault(it["id"], [])
        point = [today, it["price"], it["in_stock"]]
        if not h or h[-1][1:] != point[1:]:
            h.append(point)
            del h[:-HISTORY_LIMIT]
    return history


def main():
    DATA.mkdir(exist_ok=True)
    now = datetime.now(timezone.utc).isoformat(timespec="seconds")
    prev = load("latest.json", {"items": [], "stores": {}})
    prev_by_store = {}
    for i in prev["items"]:
        prev_by_store.setdefault(i["store"], []).append(i)

    sess = Session()
    items, status = [], {}
    for code, name, fn, base in STORES:
        try:
            got = fn(sess, code, name, base)
            items += got
            status[code] = {"name": name, "ok": True, "count": len(got), "time": now, **ship(code)}
            print(f"{name}: {len(got)} катушек")
        except Exception as e:  # магазин упал — берём его прошлые данные, остальные продолжаем
            traceback.print_exc()
            items += prev_by_store.get(code, [])
            old = prev.get("stores", {}).get(code, {})
            status[code] = {"name": name, "ok": False, "error": str(e)[:200],
                            "count": len(prev_by_store.get(code, [])), "time": old.get("time"), **ship(code)}
            print(f"{name}: ОШИБКА {e}")

    # убираем дубли по id
    items = list({i["id"]: i for i in items}.values())
    changes = diff(prev["items"], items, now)
    history = update_history(load("history.json", {}), items, now[:10])

    save("latest.json", {"generated_at": now, "stores": status, "items": items})
    save("changes.json", changes)
    save("history.json", history)
    print(f"Всего: {len(items)}, изменений: {len(changes['changes'])}")
    if not any(s["ok"] for s in status.values()):
        sys.exit(1)


if __name__ == "__main__":
    main()
