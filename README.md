# Filament Tracker — Printix Lab

Цены, цвета и наличие филамента в израильских интернет-магазинах.

## Как это работает
1. **Сборщик** (`collector/`) раз в 8 часов запускается в GitHub Actions, обходит магазины и сохраняет данные в `data/`.
2. **Приложение на Android** (будет в `android/`) скачивает `data/latest.json` и `data/changes.json`, показывает каталог и присылает уведомления.

## Файлы данных
- `data/latest.json` — все катушки: магазин, бренд, материал, цвет, вес, цена, цена за кг, наличие, ссылка.
- `data/changes.json` — изменения с прошлого запуска: `price_drop` (с отметкой `big` при скидке ≥15%), `price_up`, `back_in_stock`, `new`.
- `data/history.json` — история цены и наличия по каждой катушке.

## Магазины
| Магазин | Способ | Наличие |
|---|---|---|
| Spider3D | WooCommerce Store API | да |
| Bug | страницы каталога | нет в каталоге (пока «неизвестно») |
| 3Dshop | `/filter` (JSON с HTML карточек), за Cloudflare | да |

Следующие на очереди: Gekko, MakerDepot, Creality Israel, Beyond3D, eSUN Israel, TemPlast, Piitel, 3D-Design, NSF3D, KSP, Zap.

## Ручной запуск
Actions → «Сбор цен на филамент» → Run workflow.

Локально: `pip install -r collector/requirements.txt && python collector/collect.py`
