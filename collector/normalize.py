"""Приведение товаров из разных магазинов к одному виду.

Из названия (иврит/английский) достаём: материал, вариант (Matte, Silk...),
бренд, цвет, вес. Считаем цену за кг.
"""
import re

# ---------- Фильтр: это вообще филамент? ----------
FILAMENT_WORDS = re.compile(r"פילמנט|סליל|גליל|filament|spool|refill", re.I)
NOT_FILAMENT = re.compile(
    r"באנדל|\bbundle\b|לעט|עבור עט|עט תלת|3d\s*(printing\s*)?pen|דוגמית|\bsample\b|"
    r"resin|שרף|חיישן|sensor|buffer|באפר|מכלול|מסנן|\bfilter\b|פילטר|מד לחות|hygrometer|נוזל|nozzle|פיה|זרבובית|hotend|"
    r"מייבש|dryer|ספריי|spray|IPA|כרטיס|gift|מתנה|^(?=.*\bAMS\b)(?!.*(?:תאימות|מתאים|תואם|compatib))|משטח|plate|"
    r"עט תלת|3d pen|מחזיק|holder|קופסת|box(?!ed)|כלי|tool",
    re.I,
)


def is_filament(title: str) -> bool:
    if not FILAMENT_WORDS.search(title):
        return False
    return not NOT_FILAMENT.search(title)


# ---------- Материал ----------
# Порядок важен: сначала составные (PLA-CF), потом простые (PLA)
MATERIALS = [
    ("PETG-CF", r"PETG[\s-]*CF"),
    ("PLA-CF", r"PLA[\s-]*CF"),
    ("PA-CF", r"PA\d*[\s-]*(CF|GF)|PAHT|PPA[\s-]*CF"),
    ("PPS", r"PPS"),
    ("PCTG", r"PCTG"),
    ("CPE", r"\bCo?PE\b|CPE\s*HG"),
    ("PETG", r"PETG|PET-G|\bPET\b"),
    ("ABS", r"ABS"),
    ("ASA", r"ASA\b"),
    ("TPU", r"TPU|TPE|flex|elastic|גמיש"),
    ("PA", r"\be?PA\d*\b|nylon|ניילון"),
    ("PC", r"\bePC\b|\bPC\b|polycarbonate|פוליקרבונט"),
    ("PP", r"\bPP\d*D?\b|PPJet|polypropylene|פוליפרופילן"),
    ("HDPE", r"HDPE"),
    ("PVA", r"\bPVA\b"),
    ("HIPS", r"HIPS"),
    ("PVB", r"PVB|polysmooth"),
    ("Support", r"support|תמיכ|BVOH"),
    ("PLA", r"PLA"),
    # линейки, где в названии нет слова PLA, но это PLA
    ("PLA", r"panchroma|polyterra|polycast|סילק|polylite|polymax|woodfill|timberfill|fibersilk|"
            r"stonefill|corkfill|woodjet|laywoo|smartfil|silk|matte|marble|galaxy|sparkle|"
            r"gradient|wood|עץ|שיש|גלקסי|נוצץ|גרדיאנט"),
]

FINISHES = [
    ("Silk", r"silk|משי"),
    ("Matte", r"matte|\bmat\b|מט\b|מאט"),
    ("Marble", r"marble|שיש"),
    ("Galaxy", r"galaxy|sparkle|גלקסי|נצנצ"),
    ("Glow", r"glow|זוהר"),
    ("Translucent", r"translucent|transparent|שקוף"),
    ("Wood", r"wood|עץ"),
    ("Metal", r"metal|מתכת"),
    ("Gradient", r"gradient|graident|rainbow|גרדיאנט|קשת"),
    ("Dual", r"dual|tri[\s-]?color|דו[\s-]?צבע"),
    ("HF", r"\bHF\b|\bHS\b|high[\s-]?speed|hyper|מהירה"),
    ("Plus", r"PLA\s*\+|PLA\s*plus|PLA\s*pro|\+PLA|ePLA\+"),
    ("Basic", r"basic"),
]


def material_of(title: str):
    t = title
    material = next((m for m, rx in MATERIALS if re.search(rx, t, re.I)), "Other")
    finishes = [f for f, rx in FINISHES if re.search(rx, t, re.I)]
    return material, finishes


# ---------- Бренд ----------
BRANDS = [
    ("Bambu Lab", r"bambu|במבו|באמבו"),
    ("eSUN", r"esun|איסאן|איסון|\be-?(silk|pla|petg|tpu|asa|abs|pc|pa|lastic|flex|marble|wood|twinkling)\b"),
    ("Sunlu", r"sunlu|סנלו"),
    ("Polymaker", r"polymaker|panchroma|polylite|polyterra|polysmooth|פולימייקר"),
    ("Elegoo", r"elegoo|אלגו"),
    ("Creality", r"creality|קריאליטי"),
    ("Anycubic", r"anycubic"),
    ("Geeetech", r"geeetech|ג'יטק|גיטק"),
    ("Spider3D", r"spider\s*3d|ספיידר"),
    ("ALMA", r"\balma\b|אלמה"),
    ("AGF", r"\bAGF\b"),
    ("Himalaya", r"himalaya|הימלאיה"),
    ("3DJAKE", r"3djake"),
    ("Jayo", r"jayo"),
    ("Kingroon", r"kingroon"),
    ("Prusament", r"prusa"),
    ("Overture", r"overture"),
    ("Fiberlogy", r"fiberlogy"),
    ("Protopasta", r"proto-?pasta|protpasta"),
    ("Filament PM", r"filament\s*pm|פילמנט פי-אם"),
    ("Recreus", r"recreus"),
    ("Fillamentum", r"fillamentum|פילמנטום"),
    ("colorFabb", r"colorfabb"),
    ("Phaetus", r"phaetus"),
    ("3DXTECH", r"3dxtech"),
    ("FiberThree", r"fiberthree|\bF3\b"),
    ("YOUSU 3D", r"yousu"),
]


def brand_of(text: str, hint: str = "") -> str:
    hint = (hint or "").split(",")[0].strip()
    for name, rx in BRANDS:
        if re.search(rx, hint, re.I):
            return name
    for name, rx in BRANDS:
        if re.search(rx, text, re.I):
            return name
    return hint.strip() or "Other"


# ---------- Цвет ----------
# canonical: (русское имя для приложения, шаблон иврит/англ)
COLORS = [
    ("multi", "многоцветный", r"rainbow|gradient|graident|macaron|candy series|dual|\btri[\s-]?colou?r|קשת|זיקית|chameleon|CMYK|צבעים שונים|מחליף צבעים|transition|צבע מעבר|שילוב|דו[\s-]?צבע|multi[\s-]?colou?r|גרדיאנט"),
    ("white", "белый", r"white|לבן|ivory|שנהב|snow|שלג|cotton|cream|קרם|ghost|pearl|פנינה"),
    ("black", "чёрный", r"black|שחור|charcoal|פחם"),
    ("gray", "серый", r"gr[ae]y|אפור|titan|silver(?!.*gold)|כסף|כסוף|chrome|כרום|steel|פלדה|slate|fossil"),
    ("red", "красный", r"\bred\b|אדום|scarlet|crimson|brick|לבנה|wine|יין|burgundy|בורגונדי|lava|לבה|ruby"),
    ("orange", "оранжевый", r"orange|כתום|mandarin|apricot|משמש|peach|אפרסק|terracotta"),
    ("yellow", "жёлтый", r"yellow|צהוב|lemon|לימון|mustard|חרדל"),
    ("gold", "золотой", r"gold|זהב|זהוב|brass|פליז"),
    ("green", "зелёный", r"green|ירוק|mint|מנטה|olive|זית|grass|lime|ליים|sage|moss|טחב|jungle|forest|menthol|מנטול"),
    ("blue", "синий", r"blue|כחול|navy|cobalt|indigo|אינדיגו|periwinkle"),
    ("cyan", "голубой", r"cyan|תכלת|turquoise|טורקיז|sky|aqua|baby blue|ציאן|teal|ice\b|קרח"),
    ("purple", "фиолетовый", r"purple|סגול|violet|ויולט|lilac|lavender|לילך|plum|שזיף"),
    ("pink", "розовый", r"pink|ורוד|magenta|מג'נטה|מגנטה|rose|sakura|coral|קורל"),
    ("brown", "коричневый", r"brown|(?<!עמיד-)(?<!עמיד )חום|chocolate|coffee|\btan\b|beige|בז'|בז׳|צבע עץ|desert|wood|khaki|חאקי|skin|עור|גוף|caramel|קרמל|טרקוטה|שזוף"),
    ("copper", "медный", r"copper|נחושת|bronze|ברונזה|רוז גולד|rose gold"),
    ("transparent", "прозрачный", r"transparent|clear|שקוף|natural|טבעי|נטורל"),
    ("multi", "многоцветный", r"rainbow|gradient|dual|\btri|קשת|multi|צבעוני"),
]


def color_of(text: str):
    for code, ru, rx in COLORS:
        if re.search(rx, text, re.I):
            return code, ru
    return "other", "другой"


# ---------- Вес и диаметр ----------
def weight_kg(text: str) -> float:
    t = text.replace("״", '"').replace("”", '"')
    m = re.search(r"(\d+(?:[.,]\d+)?)\s*(kg|ק\"ג|קג|קילו)", t, re.I)
    if m:
        return float(m.group(1).replace(",", "."))
    m = re.search(r"(\d{2,5})\s*(g\b|gr|גרם|ג'?\b)", t, re.I)
    if m:
        return int(m.group(1)) / 1000
    # длина в метрах (например, «70M» у KOKONI): 1 м прутка 1.75 мм ≈ 3 г
    m = re.search(r"\b(\d{1,3})\s*(m|מטר)\b", t, re.I)
    if m:
        return round(int(m.group(1)) * 0.003, 2)
    return 1.0  # по умолчанию катушка 1 кг


def diameter_of(text: str) -> float:
    return 2.85 if re.search(r"2[.,]85|\b3[.,]0?\s*mm", text) else 1.75


# ---------- Итоговая запись ----------
def build_item(store, store_name, pid, title, url, price, regular_price=None,
               in_stock=None, brand_hint="", color_hint="", image=None, weight_hint=""):
    full = f"{title} {color_hint}"
    material, finishes = material_of(title)
    color, color_ru = color_of(color_hint or title)
    if color == "other" and color_hint:
        color, color_ru = color_of(title)
    w = weight_kg(f"{title} {weight_hint}")
    item = {
        "id": f"{store}:{pid}",
        "store": store,
        "store_name": store_name,
        "title": title.strip(),
        "url": url,
        "brand": brand_of(full, brand_hint),
        "material": material,
        "finishes": finishes,
        "color": color,
        "color_ru": color_ru,
        "weight_kg": w,
        "diameter": diameter_of(title),
        "price": round(float(price), 2),
        "regular_price": round(float(regular_price), 2) if regular_price else None,
        "price_per_kg": round(float(price) / w, 2) if w else None,
        "in_stock": in_stock,
        "image": image,
    }
    if item["regular_price"] and item["regular_price"] <= item["price"]:
        item["regular_price"] = None
    return item
