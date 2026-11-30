import time
import requests

HEADERS = {
    "User-Agent": "Mozilla/5.0 (compatible; PrintixFilamentTracker/1.0; price comparison for a small 3D-print shop)",
    "Accept-Language": "he,en;q=0.8",
}
DELAY = 1.5  # секунд между запросами, чтобы не нагружать магазин


class Session:
    def __init__(self):
        self.s = requests.Session()
        self.s.headers.update(HEADERS)
        self._last = 0.0

    def get(self, url, **kw):
        wait = DELAY - (time.time() - self._last)
        if wait > 0:
            time.sleep(wait)
        r = self.s.get(url, timeout=30, **kw)
        self._last = time.time()
        r.raise_for_status()
        return r


def to_price(text):
    """'1,234.50 ₪' -> 1234.5"""
    import re
    m = re.findall(r"\d[\d,]*(?:\.\d+)?", text or "")
    return [float(x.replace(",", "")) for x in m]
