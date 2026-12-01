"""Проверка разбора на настоящих карточках из магазинов. Запуск: python -m pytest collector/tests"""
import json
import sys
from pathlib import Path

HERE = Path(__file__).parent
sys.path.insert(0, str(HERE.parent))

from collect import diff  # noqa: E402
from normalize import build_item, color_of, material_of, weight_kg  # noqa: E402
from stores import bug, shop3d, woo  # noqa: E402

FX = HERE / "fixtures"


def test_bug():
    items = bug.parse_page((FX / "bug.html").read_text("utf-8"))
    assert len(items) == 3
    silk, cr, pa = items
    assert (silk["brand"], silk["material"], silk["price"], silk["regular_price"]) == ("Bambu Lab", "PLA", 71, 119)
    assert "Silk" in silk["finishes"] and silk["color"] == "multi"
    assert (cr["brand"], cr["material"], cr["color"], cr["price"]) == ("Creality", "PLA", "green", 59)
    assert (pa["material"], pa["color"]) == ("PA-CF", "orange")
    assert silk["in_stock"] is None
    assert cr["weight_kg"] == 1.0  # «1kg» в адресе


def test_bug_weight_from_url():
    html = (FX / "bug.html").read_text("utf-8").replace(
        "/brand/bambulab/pa6/gf/orange", "/brand/kokoni/color/gold/pla/70m/200g/filamet")
    kok = bug.parse_page(html)[-1]
    assert (kok["weight_kg"], kok["price_per_kg"]) == (0.2, 945.0)


def test_3dshop():
    items = shop3d.parse_result((FX / "shop3d.html").read_text("utf-8"))
    assert len(items) == 4
    hs, pm, pmax, petg = items
    assert (hs["brand"], hs["material"], hs["color"], hs["price"], hs["regular_price"]) == ("Geeetech", "PLA", "pink", 93.5, 110)
    assert "HF" in hs["finishes"]
    assert (pm["brand"], pm["color"], pm["weight_kg"]) == ("Polymaker", "green", 1.0)
    assert "Matte" in pm["finishes"]
    assert (pmax["weight_kg"], pmax["price_per_kg"], pmax["in_stock"]) == (0.75, 224.0, False)
    assert (petg["material"], petg["color"], petg["in_stock"]) == ("PETG", "gray", True)


def test_3dshop_skips_pen_and_samples():
    html = (FX / "shop3d.html").read_text("utf-8")
    html = html.replace("גליל פילמנט PETG, צבע אפור מתוצרת חברת Geeetech",
                        "דוגמית פילמנט PRUSAMENT PETG צבע אפור פחם, 25 ג0רם")
    assert len(shop3d.parse_result(html)) == 3


def test_woo_spider3d():
    data = json.loads((FX / "spider3d.json").read_text("utf-8"))
    items = [i for p in data if (i := woo.parse_product("spider3d", "Spider3D", p))]
    assert len(items) == 2  # спрей отброшен
    pen = dict(data[1], name="10 צבעים של PLA  עבור עט תלת מימד")
    assert woo.parse_product("spider3d", "Spider3D", pen) is None  # стержни для 3D-ручки
    red, abs_ = items
    assert (red["brand"], red["material"], red["color"], red["price"], red["in_stock"]) == ("Spider3D", "PLA", "red", 129, True)
    assert "Galaxy" in red["finishes"]
    # «עמיד-חום» (термостойкий) не должен стать коричневым цветом
    assert (abs_["brand"], abs_["material"], abs_["color"], abs_["price"], abs_["regular_price"]) == ("eSUN", "ABS", "gray", 89.1, 99)


def test_not_spools():
    from normalize import is_filament
    assert not is_filament("10 צבעים של PLA  עבור עט תלת מימד פילמנט")
    assert not is_filament("מארז 20 צבעים שונים, פילמנטים PLA לעט תלת מימד GEEETECH")
    assert not is_filament("דוגמית פילמנט PRUSAMENT PETG צבע אפור פחם, תוצרת פרוסה, 25 ג0רם")
    assert is_filament("גליל פילמנט PETG, צבע שחור מתוצרת חברת Geeetech")
    assert is_filament("מארז גלילי PLA Tasty Pack של חברת FILAMENT PM פילמנט")


def test_normalize_bits():
    assert material_of("Bambu PLA-CF")[0] == "PLA-CF"
    assert material_of("פילמנט PETG HF")[0] == "PETG"
    assert color_of("צבע לבן שנהב")[0] == "white"
    assert color_of("עמיד-חום שחור")[0] == "black"
    assert weight_kg("גליל 500 גרם") == 0.5
    assert weight_kg('2 ק"ג') == 2.0
    assert weight_kg("Black PLA Filament 70M 1.75 mm KOKONI") == 0.21
    assert weight_kg("PLA 1.75mm 1kg") == 1.0


def test_diff():
    a = build_item("s", "S", 1, "PLA white", "u", 100, in_stock=False)
    b = dict(a, price=80, in_stock=True)
    ch = diff([a], [b], "t")["changes"]
    types = {c["type"] for c in ch}
    assert types == {"price_drop", "back_in_stock"}
    assert next(c for c in ch if c["type"] == "price_drop")["big"] is True


def test_makerdepot_product():
    from stores import makerdepot
    url = "https://makerdepot.co.il/shop/esun-abs-plus-filament-175mm-1kg/"
    items = makerdepot.parse_product((FX / "makerdepot_product.html").read_text("utf-8"), url)
    assert len(items) == 9  # 9 цветов
    red = next(i for i in items if i["color"] == "red")
    assert (red["brand"], red["material"], red["price"], red["regular_price"], red["in_stock"]) == ("eSUN", "ABS", 65, 79, True)
    assert red["url"].endswith("?attribute_pa_filament-color=red")
    assert "אדום" in red["title"]


def test_makerdepot_links_and_bundles():
    from stores import makerdepot
    from normalize import is_filament
    assert makerdepot.bundle_weight("באנדל צבעוני 4 יחידות לבחירה") == "4kg"
    assert not is_filament("באנדל צבעוני 4 יחידות לבחירה – פילמנט למדפסת תלת מימד – ABS – מבית SUNLU")


def test_woohtml_3ddesign():
    from stores import woohtml
    items, _ = woohtml.parse_page((FX / "3ddesign.html").read_text("utf-8"), "3ddesign", "3D-Design")
    assert len(items) == 3
    assert [i["in_stock"] for i in items] == [True, True, False]
    assert all(i["brand"] == "Sunlu" or i["brand"] for i in items)
    assert items[0]["color"] != "other" and items[0]["material"] != "Other"


def test_woohtml_piitel_strict():
    from stores import woohtml
    items, _ = woohtml.parse_page((FX / "piitel.html").read_text("utf-8"), "piitel", "Piitel", strict=True)
    assert len(items) == 2  # принтер и 3D-ручка отброшены
    assert all(i["brand"] == "Sunlu" and i["material"] == "PLA" for i in items)


def test_esun_short_names():
    from normalize import brand_of, material_of
    assert brand_of("eSilk-PLA 1.75 נחושת") == "eSUN"
    assert material_of("eLastic 1.75 שחור")[0] == "TPU"


def test_shopify_3dfarm():
    from stores import shopify
    products = json.loads((FX / "3dfarm.json").read_text("utf-8"))
    items = shopify.parse_products(products, "3dfarm", "3D Farm", "https://3dfarm.biz")
    assert len(items) == 2  # спирт отброшен
    assert all(i["brand"] == "AGF" and i["color"] == "white" and i["weight_kg"] == 1.0 for i in items)
    assert items[0]["url"].startswith("https://3dfarm.biz/products/")


def test_kingroon_variations_with_default_brand():
    from stores import makerdepot
    html = (FX / "kingroon_product.html").read_text("utf-8")
    items = makerdepot.parse_product(html, "https://kingroon.co.il/product/abs-filament/", "kingroon", "Kingroon", brand="Kingroon")
    assert len(items) == 3
    assert all(i["brand"] == "Kingroon" and i["material"] == "ABS" and i["price"] == 47.9 for i in items)
    assert [i["in_stock"] for i in items] == [False, True, True]


def test_more_color_names():
    from normalize import color_of
    assert color_of("Basic PLA Filament 1kg – בז׳ בהיר")[0] == "brown"
    assert color_of("Silk Graident Filament 1kg – Macaron")[0] == "multi"


def test_bug_stock_from_page():
    page = '<script type="application/ld+json">{"offers":{"price":99.00,"availability":"http://schema.org/InStock"}}</script>'
    assert bug.stock_from_page(page) is True
    assert bug.stock_from_page(page.replace("InStock", "OutOfStock")) is False
    assert bug.stock_from_page("<html></html>") is None


def test_shipping_in_status():
    from collect import SHIPPING, ship
    assert ship("bug")["free_shipping_from"] == 450
    assert ship("3dfarm")["free_shipping_from"] is None and "35" in ship("3dfarm")["shipping_note"]
    assert {"bug", "3dshop", "makerdepot", "spider3d", "3ddesign", "3dfarm", "kingroon", "piitel"} <= set(SHIPPING)
