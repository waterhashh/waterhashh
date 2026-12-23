# OKSMPTopBoard

Своё табло топов для OKSMP (вкладки Богатые / Время в игре / Убийства, головы, «ваше место», кнопки с рамкой, отсчёт до обновления).

- `plugin/` — исходники плагина (Gradle, Paper 1.21.11, PlaceholderAPI). Сборка: `gradle build`.
- `textures/` — текстуры и `board.json` (шрифт `oksmp:board`), 1 px текстуры = 0.025·scale блока.
- `tools/draw5.py` — генератор текстур, `tools/preview5.py` — макет.
- `../oksmp-pack-topboard.zip` — синий серверный пак + текстуры табло (ещё не подключён на сервере).

Статус: код и текстуры готовы, не собран (в сессии не было доступа к repo.papermc.io / repo.extendedclip.com / repo1.maven.org).
Дальше: собрать jar → залить на 2 анархию + пак → `/oktop create` → подогнать по скрину.
