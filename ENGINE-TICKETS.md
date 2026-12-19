# Engine tickets filed from this application

Tickets filed against the TopLogic engine (Trac, `http://tl/trac/ticket/<number>`) because of something
found while building this application. After an engine update, go through the open rows: check whether
the ticket is fixed in the new version and do what "After the fix" says, then set the state.

| Ticket | Filed | Engine | State | What it is about | Effect here | After the fix |
|---|---|---|---|---|---|---|
| #30940 | 2026-12-19 | 8.1.0-alpha3 | open | Documentation and a skill for pages that work on a phone from the start (when to use `<adaptive-detail>`, where commands on the selection belong). | The pages were first built with `<split-panel>` and reworked by hand. | Read the new article and run the skill over `WEB-INF/views`; look at the points the rework left open: the wide document table on a phone, the form area of the document detail. |
| #30941 | 2026-12-19 | 8.1.0-alpha3 | open | `aiChat` limits every answer to 8192 output tokens, without a parameter or setting; a longer answer fails with `NO_ANSWER`. | Filing a document of two or more pages fails now and then, a long document always ("Fehlgeschlagen", message `NO_ANSWER`). Not worked around. | Set the limit in `scriniariusRead` (or rely on the model's limit), then file a scanned document of several pages and a long PDF. |
| #30942 | 2026-12-19 | 8.1.0-alpha3 | open | The key of a command (`key="F2"`) is shown nowhere: not in the tooltip, not in a menu entry, no overview. | The tooltips of "Scannen" and "Seite hinzufügen" name their keys by hand. | Remove the keys from the two `<tooltip>` texts in `document-list.view.xml`. |
