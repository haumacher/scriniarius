# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Scriniarius is a document management system built on the TopLogic engine (`tl.version` in the root `pom.xml`): scanned or uploaded documents are read by a language model, described, and filed into dossiers. `README.md` describes the behavior from the user's view and the modules, `doc/debian.md` the package, its configuration and releasing.

## Commands

Needs Java 21 and Maven 3.8.9 or newer. Run in the root unless noted.

```bash
# Build and install all modules. Runs NO tests: the engine's parent POM sets skipTests=true.
mvn install

# The full build with tests, as CI runs it
mvn -B -Pdebian -DskipTests=false -Dtl.javadoc.skipTranslate=true install

# One test class; in scriniarius/, with the modules installed (needed again after a version change)
cd scriniarius && mvn -B -DskipTests=false -Dtest=TestMarkFunctions test

# Start the application, in scriniarius/, with the modules installed; pages below /scriniarius/view/
cd scriniarius && mvn -Dtl.port=35579

# The Debian package, after a build with -Pdebian
bin/build-deb.sh
```

- Check the number of tests run, not only `BUILD SUCCESS`.
- `-Dtest=Class#method` ignores the method for a test with a `suite()` method (all that use `FilingFixture`): the whole class runs.
- Without `-Dtest`, surefire runs only `test.TestAll` of the engine. It collects the classes named `Test...` or `...Test` and adds conformance checks of the project (I18N constants, migration scripts, file names, normalized configuration). There is no separate lint.
- Without `-Dtl.port`, the application takes port 8080 and stops a TopLogic application already running there.
- For work in the browser, start the application with the skill `tl-app`: it sets a known login on a new database and keeps the port in `scriniarius/tmp/app-port.txt`. If 35579 is taken, leave that instance alone and write another free port there first.
- `scriniarius/tmp` holds the database and files of the development application, `scriniarius/target/test-app-data` those of a test run. Test runs in the same checkout share the latter, so do not run them in parallel.
- `mvn install` fills missing entries of `messages_de.properties` by machine translation (needs a DeepL key); `-Dtl.javadoc.skipTranslate=true` switches that off.

## Architecture

**Most of the application is not Java.** Behavior is spread over these places, all but the last below `scriniarius/src/main/webapp/WEB-INF`:

- `model/*.model.xml` - the types (`scriniarius:Document`, `Dossier`, `Area`, ...). No Java wrappers are generated; Java code uses `tValueByName` / `tUpdateByName`.
- `autoconf/com.top_logic.model.search.configured.ConfiguredTLScriptFunctions.config.xml` - the application logic as TL-Script functions `scriniarius...`, called by views, configuration, Java and the assistant alike. Look here first.
- `conf/scriniarius.*.config.xml` - one file per concern (filing tools, reading, WebDAV, MCP, search, security). Each begins with a comment that explains its design. A new file must be listed in `conf/metaConf.txt`; files in `autoconf` load by themselves.
- `views/**/*.view.xml` - the React UI. `app.view.xml` overlays the engine's shell: navigation, choice of the current area, dock of the assistant Albert.
- `src/main/java/de/haumacher/scriniarius` - what a script cannot do: functions for TL-Script (`*Functions`), services, constraints and lifecycle handlers of the model, database queries (`filing/DocumentQueries`), scanner access.

**Filing pipeline.** The queue is the attribute `Document#filingState`: whatever sets it to `pending` (upload, scan, WebDAV, SFTP, mailbox, server folder, MCP) queues the document, and there is no other list. `ReadingService` reads one document at a time and only drives the scripts configured in `conf/scriniarius.reading.config.xml`: `scriniariusRead` asks the language model (`scriniariusDescribe`, `scriniariusAssign`) outside a transaction, `scriniariusFile` stores the result. Correspondent and tags are chosen by the model; the dossiers are not: `scriniariusPlace` finds them by comparing the marks of the dossiers with the document. When a reading fails, the `check` script tells a problem of the document from a language model that does not answer; in the latter case documents stay pending.

**Documents of banks** (`WEB-INF/parsers`, `src/main/java/de/haumacher/scriniarius/bank/parser`) are read without a language model: `BankDocuments.read` finds the one TL-Script parser that fits a file; only CAMT, the format all banks have in common, is read in Java (`CamtReader`). `parsers/README.md` documents the scripts, the structure of their result and the limits. The package knows nothing of the model.

**Forms of bank documents** (`Document#bankDocument`, package `account`). What a document says is stored as a form of its own type: `AccountStatement` with its lines, `SecuritiesDocument` with its settlements, `PortfolioStatement` also with positions; `BankDocument` alone has nothing to book. `BankForm.of` makes the form of the result of a parser (without the model, `FormMapping` in the tests compares both for every sample), `BankForms` stores it, `FormChecks` checks it whoever has filled it in, and `BankImport` and `SecurityImport` book from it alone: the file is read only when the document is read. A form is stored also if its checks fail. Which payment a line is booked in is found by its `PostingSource` (document and key) and not stored at the line.

A new parser script needs a `.signature` beside it, and tests with generated documents of invented data only.

**Written parsers.** On request (`scriniariusWriteParser`), the language model writes a parser for a document none fits: `ParserService` works off the requests stored at the documents, `ParserDrafter` and `ScriptReview` decide without the model whether a draft passes, `ParserSamples` finds the other documents it is tried with (`ParserDrafter.Archive`; some it does not read are shown to the model), and `ParserKeeper` lets only administrators release it (`scriniarius:Parser`). A released one comes before a shipped one that fits the same document; where the checks of the one fail and those of the other pass, the other is taken. The script only fills in a form as printed (`parsers/FORMS.md`): one expression for each entry, compiled and evaluated by itself (`FormScript`), so that one that fails hides no other, when it is written as well as in use. Its functions find what a reader sees by its label (`PrintedLines`, `PrintedTable`) and never guess between two different values; `TestGeneratedTables` compares tables made at random with what is read, so add a new layout there. A document with several settlements, or with a block for each security, is divided into parts (`bankParts`), and the entries are evaluated for each. An entry that cannot be read and that no check and no booked amount depends on is left out of the script, and `Parser#leftOut` says so; whether one is needed is found out by trying values (`ParserDrafter.isNeeded`), not by a list. A script never calculates: `ScriptReview.constructed` refuses what would make a check true by itself. What the document prints and the result does not have fails a check (`DocumentChecks.COMPLETE`), when the parser is written as well as in use. What a document is, no list of words decides: it is booked by itself only if all its texts besides the values (`PrintedTexts`) are in a document somebody has confirmed for the parser (`Parsers.confirm`, stored as `ParserConfirmation` at that document). A printed sign that contradicts the kind is an error (`FormReader.signs`). `FormReader` makes the result of it; signs, postings and keys are made by the application, and `Parser#kind` says which form it is. A parser without a kind is one of a former version that returns a whole result. What each round has shown is stored at the request (`ParserRound`, `ParserTrial`), so with the rights of the document; a `ParserRound` says nothing of the other documents that were shown. Work that is cut off begins anew once only, since each time costs money. Nothing of the document may be stored at a parser or logged.

**Corrected parsers.** Albert changes single entries of a written parser when a user says that a value is wrong: the skill `correct-parser` and its three tools (`conf/scriniarius.parsers.config.xml`) only call `Corrections`, which has the gates of a parser written by the model and stores a draft with `Parser#replaces`. The language model that writes parsers has no tools. Its answers say nothing about documents the user may not see. Of the parsers connected by `Parser#replaces` (`Parsers.chain`), one is in use; releasing a former one again undoes a correction. After each release, `ParserReplacement` reads each document of the others once with both, before any other document is read. It follows by itself only if nothing but texts and days change: then payments are updated where they are, never made or deleted, and what a person has changed stays. Every other one stays as booked and is an open item (`OpenItemKind.READ_DIFFERENTLY`), where a person has it booked again, after a question that names what is lost, or leaves it. One the new parser does not read, or nobody has confirmed, only says so (`BankDocument#kept`). Each document is decided for itself: none waits for another one. Parsers that are not connected go by the same rule where it protects somebody: a booked document that is read again, by whatever parser and for whatever reason, is booked anew only if no payment goes that a person has added something to (`ParserReplacement.isDecided`). The question and the booking take what goes from one calculation (`BankImport.lost` and `going`). The payment of a settlement that is still there is changed and not replaced. A payment a person has deleted does not come back unless a user chooses *Read again* (`scriniariusReadAgain` with `withDeleted`). Only the same amount on the same account, or the same security, units and amounts, is the deleted one (`BankImport.deleted`); in another file, the day has to be the same, too. Any other line without a booking is new: in the same file the document asks, in another one it is booked. What the application itself has taken back and has to book is noted in `BankDocument#toBook`. Whether a document has another file than the one that was read is told by the hash of the file (`BankDocument#readFile`), not by what a parser reads in it.

**Accounts, payments, evaluations** (Java package `account`; functions in `conf/scriniarius.accounts|payments|invoices|contracts|open.config.xml`). A dossier may have an account; contracts, loans, portfolios and securities are dossiers with an account and more data. A `Payment` has two or more `Posting`s that add up to 0, and what is assigned, open, due, missing or gained follows from them: balances, lines of a list, expected payments, interest not stated yet, gains and evaluations are calculated when shown and never stored. The arithmetic is in classes that know nothing of the model (`LoanSheet`, `PaymentPlan`, `SecurityLots`, `YearlyGains`, `DossierYears`). A page asks the database for the accounts it shows, not for all payments. A person's decision is never changed by an automatic one.

**The Muster household** (`src/test/musterhaushalt`, see its README) is an invented family with four years of documents. `TestMusterHousehold` plays all its phases and compares with the tables in each `ablauf.md`; a new behavior of accounts gets a case there. Replayed by hand, it gives a filled archive to look at. The PDF files are written by `MusterFiles` and not by hand. `TestForeignArea` calls every `scriniarius...` function on this archive as somebody without access: a parameter with a new name needs a value there.

**Areas** separate the archive. Every document, dossier, correspondent and tag belongs to one area and refers only to objects of the same one; access is decided by the area alone (`conf/scriniarius.security.config.xml`). `AreaKeeper` and `SameAreaCheck` enforce this for every way of changing data. A new query or function has to respect the area.

**The modules `scriniarius-webdav`, `-webdav-view`, `-sftp`, `-mail` and `-remember`** know nothing of Scriniarius and must stay so: they are meant for other TopLogic applications. The application connects them by configuration, e.g. the scripts in `conf/scriniarius.webdav.config.xml` that show areas and dossiers as folders. SFTP and the mailboxes add their files through a folder of the WebDAV module.

**Tests** of the filing use `FilingFixture`: it starts the services, evaluates TL-Script as a given account, and replaces the language model by the engine's scripted provider, so no key is needed. The tests of a module share one database; each starts with `clearArchive()`.

## Conventions

- **Texts exist in English and German.** Java messages are declared in `I18NConstants` with `@en` and `@de` in the Javadoc, from which the build generates `META-INF/messages_en.properties`. `messages_de.properties` is not reliably taken from `@de`: read new entries and correct them there. Texts of the model are in `conf/resources/model.*.messages_*.properties`.
- **Every form field that does not explain itself has a tooltip**: at the attribute in the model, or in the label of a `<value-input>`. What belongs to an object is edited with `<field>`, also if the object is new.
- **The help** (`help/en` and `help/de`) has a page per page of the application; change it with the behavior. `TestScriniariusHelp` checks the pages and links.
- **A change of the model may need a migration** in `kbase/migration/<module>`. Read the README there first: migrations must be idempotent, and startup actions run on the newest model.
- **A configuration variable of the application** has to appear in `packaging/debian/context.xml`; `bin/build-deb.sh` fails otherwise.
- **Engine defects** are recorded in `ENGINE-TICKETS.md` with their effect here and what to do after the fix. Go through the open rows after an engine update. No workarounds in the code, not even small ones: use the engine as it is and leave the effect visible. Stale build output is removed with `mvn clean`, not avoided by building elsewhere.
- The project's own identity is `de.haumacher`, copyright Bernhard Haumacher, AGPL-3.0; nothing of the engine's (`com.top_logic`, `tl-*`) for own artifacts.
- Local configuration (a language model, for example) goes to `scriniarius/local-conf`, see its README. The running application's service editor writes there, too, not to `autoconf`.
- Changes reach `main` by pull request. Merge your own without asking once the full build with tests is green. Commit titles name the area and the new behavior in a sentence (`WebDAV: who has access to one area only sees its folders at the top.`); the body says what was wrong and how it works now.
- Testing file access with an Android phone: the app RSAF keeps using the old address and password of an edited share until it is force-stopped. Do that first on a 401, before looking at the server. "Stay awake while charging" (`adb shell svc power stayon usb`) stays on after a test.
