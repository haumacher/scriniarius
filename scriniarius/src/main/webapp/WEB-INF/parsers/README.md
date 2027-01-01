# Parser scripts for documents of banks

A parser is **one TL-Script expression per type of document**. It only extracts: it reads the text of a
document and returns a result of one fixed structure. It never creates or changes an object.

The scripts are part of the application and change with it only. Together with the Java package
`de.haumacher.scriniarius.bank.parser` they know nothing of the archive: no type, no account and no
document of it. Where this file speaks of the *booking step*, it means the part of the application that
stores a result as the form of the document and books from it: `de.haumacher.scriniarius.account.BankImport`.

Transactions in the format CAMT (ISO 20022, messages `camt.052` and `camt.053`, as XML or several of them as ZIP) need no
script: the format is the same for all banks, and `CamtReader` reads it in Java into the same structure of a result.

## Where a script lives

The document type `<bank>:<type>` is parsed by the file

```
WEB-INF/parsers/<bank>/<type>.tlscript         (UTF-8)
WEB-INF/parsers/<bank>/<type>.signature        what a document must contain to be worth a try
WEB-INF/parsers/<bank>/bank.names              further names of the bank, one per line (optional)
```

e.g. `ING:Wertpapierabrechnung` → `WEB-INF/parsers/ING/Wertpapierabrechnung.tlscript`. Both names
consist of ASCII letters, digits, `_`, `-` and single dots (so the activities of PayPal are
`PayPal:Aktivitaeten`).

## Reading a file

`BankDocuments.read(file)` returns the `ParseResult` of `CamtReader` or of the one script that fits, or nothing. It needs an
interaction context, as every evaluation of TL-Script does.

1. **The first bytes** decide between PDF, text and everything else (images, office files), whatever the
   name and the content type say. Everything else is nothing for a parser.
2. **The signatures** are compared with the text of the first five pages or the first 64 KB. The text is
   read once, for all scripts. Most documents of an archive end here, without a script being run.
3. **The scripts whose signature matches** are run on the same document, each page being read when a
   script first asks for it. If several fit, none is taken: that is an error of the scripts and is logged.
   If none fits, one line of the log names the document by its number and what each of these scripts has not
   found, such as `Field not found: 'Valuta'`. A script that fails while another one fits is not logged.

A result with failed checks is a result: the document is known, but must not be booked.

A **signature** has the line `pdf` or `text`, and below it one line per text that must be there, with
alternatives separated by `|`. Lines with `#` are comments. Case and white space do not matter. A
signature has to be *necessary*, not sufficient: it must not refuse a document the script would read. For
a letter of the ING this includes what tells the bank, which the scripts themselves do not look for: its
name, address or codes, or the name of a product only it has, since the name may be printed as an image.

**No file does any harm.** Damaged and encrypted files, files that are no document of a bank and files
beyond the limits yield nothing, with a line in the log that names the reason and nothing of the content.
The limits are constants of the classes named here:

| Limit | Value | Where |
|---|---|---|
| Size of a PDF | 20 MB | `BankDocuments.MAX_PDF_SIZE` |
| Size of a text file | 4 MB, more than 20,000 lines of an account | `BankDocuments.MAX_TEXT_SIZE` |
| Pages of a PDF | 200 | `PdfPages.MAX_PAGES` |
| Characters of a page | 200,000 | `PageText.MAX_CHARACTERS` |
| Time for the text of a page / of all pages | 10 s / 60 s | `PdfPages.MAX_PAGE_NANOS`, `MAX_NANOS` |
| What the contents of a page unpack to | as for the images of pages | `PageRenderer.check` |

`DocumentParser.getInstance().parse(documentType, content, fileName)` runs one script and fails with a
`DocumentParseException` that says why the document does not fit; it is for tests and for work on a script.
`ParseResult.parserVersion()` is `sha256:` and the hash of the text of the script (independent of the line
separator): every change of a script is a new version.

## Written parsers

Beside the shipped scripts there are those the language model has written on request and an administrator has released
(`scriniarius:Parser`, `WrittenParser`). They are tried first, since somebody has decided for them; a script shipped by an
update for the same documents is used once the written one is switched off. Where a check of the one fails and all of the other
pass, the other is taken. They have the same limits, and a script never changes: a better
one is a new parser.

**A written script fills in a form.** It says for each entry of the form where the value is printed: no transactions, postings,
signs or hashes. All of that is made by `FormReader`, which turns the form into the same `ParseResult` a shipped script returns.
There are three forms, for a settlement, a statement of an account and holdings; `FORMS.md` explains their entries. Which kind
of document it is, and so which form, is not said by the script but stored beside it (`WrittenParser.kind()`). A parser without a
kind is one of a former version and returns a whole result as this file describes it. It goes on working. The same forms are filled in by the language model itself, without
a script, for a single document somebody asks for (`FormFiller`): it gives the printed values instead of expressions, as plain texts that are empty for what is not printed.

**Each entry is an expression of its own** (`FormScript`), one line for each:

```
day: $doc.bankTextBeside("Zahltag")
lines: $doc.bankRows(["Buchung", "Text", "Betrag"])
lines.day: $row["Buchung"]
lines.amount: $row["Betrag"]
```

- An entry is compiled and evaluated by itself, one of a list for each row by itself. One that fails leaves the others alone:
  `FormReading` has a value or a reason for each. The same happens when a parser is written, tried and used.
- An expression gives a text as it is printed. `FormScript` reads it as what the entry is: an amount with its sign or `S` and `H`, a
  day, also with a month as a word (`from` and `to` of a statement take a month as well: its first and its last day), an IBAN, ISIN or WKN within a text. A minus beside a charge has no effect, its kind says `received`. The year of a line without one follows from the end of
  the statement. A charge that is printed in another currency only is converted by the entry `exchangeRate`, and takes the cent the bank has
  rounded otherwise; without a rate of this currency, it is an error. So is any other entry in EUR with another currency beside it, and an amount
  or a balance of an account with more than two decimals: something else was read with it.
- Something that is not printed leaves the entry empty; if the document has to state it, a check fails (`form: ` and the entry). Something
  that is printed and is not what it should be fails the check `entry: ` and the entry. The document has a form nevertheless, so
  a person sees what was read. The gross amount may have another currency: then it is the original
  amount (`originalAmount`), `gross` is net + charges, and the check `original amount / exchange rate = gross amount` compares it within the
  rounding of what is printed. If less than half of the mandatory entries were read, the parser does not fit the document.
- Nothing is calculated, since a check would compare a value with itself then: `ScriptReview` refuses operators and functions such as `round` and
  `sum`, a text or number of the script as the value of any entry but `bank`, `label`, `accountName`, `priceCurrency` and `split`, by way of a function or another name, too, a pattern that cuts off a sign, a `total` taken from the positions, and one expression for `gross` and
  `net` without an entry `charges`. The document has to confirm the amounts, too: if `gross` and `net` were read at the same place, they say nothing
  about a charge, unless quantity * price gives the amount and no other printed amount is this one with further ones added or taken away.
- **A document is booked by itself only if it looks like a confirmed one** (`PrintedTexts`). The kind is stored with the parser, so it alone would make a purchase of a sale that looks
  the same, and no list of words knows what each bank calls it. So every text besides the values read has to be in a document a person has confirmed for this parser: the one shown at the
  release and those confirmed since (`Parsers.confirm`). Otherwise the form is stored, nothing is booked (`BankDocuments.UNKNOWN_TEXTS`), and the page shows all new texts in full (`scriniariusNewTexts`);
  what was not shown cannot be confirmed.
  Numbers and days are masked; names of securities and persons, the streets and the place below a name and the rows of a table do not count, its headers do; running text is compared by
  sentences. Two texts side by side are one more. Of a name, the first and the last word count until the confirmed documents have two different ones, since a script may have read a word for
  the transaction with it. Cells that are in no entry count one by one, with the header of their column, as long as it has few different texts; if no amount has a sign, so do those that are
  in one, if they are repeated. A line between two rows of a PDF that stands as close as the second line of a text is taken for one. Statements whose balances prove the lines are not asked about.
  The texts are stored at the confirmed document (`scriniarius:ParserConfirmation`) and nowhere else. If several parsers fit a document, the one is taken that knows the most of its texts.
- **An account in another currency is refused** (`WrittenParser.checked`), although its balances prove the lines: if another currency than EUR stands beside a balance or the account, in a header
  of the table or as the value of a label. In a line of the account or with a rate it says nothing.
- **A printed sign is compared, never dropped.** A minus at an income, a sale or the units of a purchase fails the entry. What a purchase costs may be
  printed with a minus or without. `movement` is a number with its sign, or whether the document prints the text that says that units come.
- **No line is lost.** A line with a day, in any column or also in words, and an amount that became no row fails the check that the document is read completely; of a text file, so does any
  line of the table that cannot be taken apart. If the balances and the lines add up, only lines within the table count. A table that is not found
  is an error if the document has such lines.
- **Columns the script does not use** are looked at, too: one with signs or the words for debit and credit has to agree with the amount, unless the balances prove
  it, and one with another currency than EUR fails the amount. So does a text that is no sign or currency in a column that has one in another row. This holds for a column without a header, too.
- All settlements of a document are of one portfolio and one account, and if one of them names it, each does; otherwise nothing is booked.
- A line that begins with `#` is a comment. It is removed before the script is stored.
- Any other name is a value for the others, which refer to it by `$name`. A continued line is indented.

`ParserDrafter` has it written:

1. One short question asks what the document is, with the section "Kinds" of `FORMS.md`. If it is no document of a bank, or
   one there is nothing to book from, it ends here.
2. The second question sends the texts of the document and of at most two others that look similar and differ most from each other, and of
   `FORMS.md` only what this form needs: its entries, the functions that find values, and one example.
3. The draft has to read all documents it was shown. The language model is told all that is wrong at once, with a table of what each
   entry gave in each document, in at most 8 rounds. An entry that finds nothing in any of the documents is an error here, too.
4. If nothing is wrong but entries that cannot be read, and the model was told so once, they are left out of the script, provided that
   it passes without them on all documents. Which entries a parser can do without is not a list: `ParserDrafter` gives them
   values far from each other, and if a check finds something then, or other units or amounts would be booked, the entry is needed
   and the draft fails. The number of the account and texts are not needed in this sense. The round and the parser (`Parser#leftOut`) say what was left out.
5. A draft that passes is run on the other documents of the area its signature fits (`ParserDrafter.Archive`). One it does not read is shown to the
   model, without the lines that are printed the same in a document before, and the rounds go on. At most 3 are added, those with another
   problem first. After 2 rounds in a row that bring neither other nor fewer problems, the document is given up, and with it all that have one of its
   problems; the next one is tried from the parser that had passed. The model may answer `OTHER: 4` if document 4 is something else; then the signature must not fit it. In the end, the draft counts that reads
   most documents, so that one that has passed is never lost.

What each round has shown is stored at the request for the person who reads the document, in their language. It names nothing of the other documents, since these
may go or move to another area: their values are replaced in the script, and what became of them is a `ParserTrial`, which goes with them. Work that is cut off by a stop of the application
is begun anew once; after that, and after any error, somebody has to ask again.

**Single entries are corrected by Albert**, when a user says that a value is wrong (skill `correct-parser` and its tools in `scriniarius.parsers.config.xml`, functions `scriniariusParserEntries`,
`scriniariusTryParser`, `scriniariusCorrectParser`, class `Corrections`). `ParserCorrection` puts other expressions into the script, or leaves entries out, and compares what both scripts read, in
the document and in up to 20 others of the parser. The same gates hold as for a draft of the language model, and a correction is refused if another document is not read any more that
was read before. The answers only tell about documents the user may see: with a number of the others, somebody could find out step by step what those print. What becomes of
the others, also that one is not read any more, is shown on the page of the parsers to the administrator who releases the correction. What the parser in use does not pass either, such as a signature without the
name of the bank by older rules, is told apart from what the change has caused, and told by `scriniariusParserEntries` at once. The result is a draft that refers to the parser it replaces (`Parser#replaces`), and so is a parser written again.

**Of the parsers connected by `Parser#replaces`, one is in use** (`Parsers.chain`, in both directions): each release switches the others off, also that of a former parser, which undoes
a correction. What was confirmed for them counts for the released one (`Parsers.takeOver`); a column the former parser has compared is still compared if this one reads it for an entry.
Before anything else is read, `ReadingService` reads each document of the others once by both (`ParserReplacement`), for itself. It follows by itself only if that changes
nothing but texts and days (`BankImport.isSame`): each line and settlement has exactly one counterpart with the same account, security, amounts and units (`BankImport.keys`), and every other number of the
form is the same, too. Then the payments are updated where they are (`BankImport.follow`), and none is made or deleted. What a person has changed stays, and so does a payment another
document states otherwise. Every other document stays as booked and is an open item, `readDifferently`. A person decides: `scriniariusBookAgain` takes back what the document alone has stated and is read
otherwise, and books what is read now; `scriniariusBookAgainQuestion` names before what of a person is lost, and which lines are booked twice until another document is booked again, too.
The question and the booking use one calculation of what goes (`BankImport.lost`, `BankImport.going`). The payment of a settlement that is the same one (`SecurityImport.same`) is changed, also if its units,
amounts or security are others, so that it keeps all a person has added. `scriniariusLeaveAsBooked` keeps it until the next release. One the new parser does not read completely, or that has texts nobody has confirmed, only says so. Why a document stays
is stored at it (`BankDocument#kept`, a `KeptState`). Read again or confirmed later, it goes by the same rule. So no document waits for another one, and nothing of a person goes without being asked about.
This does not depend on the chain: any other document that is booked and read again, e.g. by the first parser released in place of a shipped one, by a shipped one since the corrected one does not pass, or with
another file, is booked anew only if no payment goes that a person has added something to. Otherwise it follows or asks, too. One that was read by a parser outside of its chain says by which one (`elsewhere`).
In another file, a line or settlement of another day is another one. Which file was read is stored with the form (`BankDocument#readFile`, a hash), so a parser of the application that an update has
changed does not make another file of it. In the same file, lines left over are paired as those of two documents (`LineMatching`). A document of a former version has no hash: it counts as the same file unless
that was changed after the document was read (`Document#fileChanged`).
A payment a person has deleted stays deleted whenever the document is read (`BankImport.deleted`), as long as the document states it: a line with the same amount on the same account, or a
settlement with the same security, units and amounts. In another file (`BankDocument#readFile`), the day has to be the same, too, and everything else is booked as after any other replacement. Its place alone says nothing. In the same file, every other line without a booking is new: the document asks, the list names the line, and `scriniariusBookAgain` books it. The question names what stays
deleted. What the application has taken back itself with the account of a security is booked again: `BankDocument#toBook` has the keys of these settlements, and if a former version has noted none, all are. Only the commands
of a user (*Read again* at the document, at a failed one and for several) bring deleted payments back: they call `scriniariusReadAgain` with `withDeleted`, which sets `Document#readWithDeleted`. Turned pages
do not make another file: `scriniariusPagesSave` stores the new hash. Further documents made by splitting one know nothing of what was deleted, and are booked as new ones.
The page of the parser lists before the release what changes (`scriniariusParserReplacement`). A parser cannot be deleted while documents are booked as it has read them and another one of the chain is there.

A draft passes if the form is complete and its checks (`FormChecks`, the ones a person's entries have to pass, too) find
nothing, and if `ScriptReview` finds no fixed position, no value of the document and a signature that names the bank. The name of a person the archive knows counts as a value, unless it is part of the name of the
bank. The same is checked when it is released, also for a draft of a former version. **A change of `FORMS.md` changes what the language model
writes**; `TestExamples` runs its examples and compares the entries with those the application reads.

## What a result says about the document

| Document type | `kind` | `account` | `subject` | `date` | `period` | balances |
|---|---|---|---|---|---|---|
| `ING:Kontoauszug` | `AccountStatement` | IBAN | - | last day of the period | printed, else derived, see below | opening and closing |
| `ING:Umsatzanzeige` | `AccountExport` | IBAN | - | last day of the period | the line `Zeitraum`, at most up to the day of the export | closing, if its day is known |
| `PayPal:Aktivitaeten` | `AccountExport` | not named: `{"document": true}` | - | day of the newest line | first to last line, derived; none without lines | none (only `statedBalance` per line) |
| `ING:Jahresdepotauszug` | `DepotStatement` | depot | - | the day it states the positions of | none: it states a day | - |
| `ING:Depotbewertung` | `DepotValuation` | depot | - | the day of the valuation | none | - |
| `ING:Bestandsdetails` | `Holding` | depot | security | the day of the view | none | - |
| `ING:Wertpapierabrechnung` | `Purchase`, `Sale` | depot | security | printed date | none | - |
| `ING:Ertragsabrechnung` | `Dividend`, `Distribution`, `Interest` | depot | security | printed date | none | - |
| `ING:Vorabpauschale` | `AdvanceTax` | depot | security | printed date | none | - |
| `ING:Bestandsveraenderung` | `HoldingChange` | depot | security | printed date | none | - |
| `ING:Kostenaufstellung` | `CostReport` | depot | - | printed date | the line `Berichtszeitraum` | - |
| `ING:Entgeltaufstellung` | `CostReport` | IBAN | - | printed date | the line `Zeitraum` | - |
| `ING:Auftragsbestaetigung` | `OrderConfirmation` | depot | security, if printed | printed date | none | - |
| `ING:Orderstreichung` | `OrderCancellation` | depot | security, if printed | printed date | none | - |

**The period** (`Period`) are the days whose movements the document lists completely, both days included; it
tells which statement of an account is missing. `stated` says whether the document prints it:

- A period that is printed is taken as printed. An export made before the end of its period ends on the
  day of the export; the bank may have booked more on that day afterwards.
- A statement without a printed period begins on the day after the one its old balance is dated, and ends
  with the day of the new balance or of the statement. If the old balance has no date, `from` is nothing:
  only the last day is known, and the statement before it has to be found by the balances.
- An export that names no period covers at least the days from its oldest to its newest line. That there
  was nothing before and after them, nobody knows.

**The title** (`ParseResult.title()`) is made of the kind and the subject, or else the period, or else the
date, in the language of the reader: "Kontoauszug Januar 2025", "Account statement January 2025",
"Kontoauszug 2025", "Kontoauszug Januar–März 2025", "Wertpapierkauf <security>", "Depotauszug
31.12.2025". No script writes a title.

## The scripts

| Document type | Document | Result |
|---|---|---|
| `ING:Wertpapierabrechnung` | Settlement of a securities order (PDF, one or more pages): buy or sell, shares or bonds, also in a foreign currency | one balanced transaction |
| `ING:Ertragsabrechnung` | Settlement of an income of a security (PDF): dividend, distribution, interest | one balanced transaction without a posting on the position; income and taxes name the security |
| `ING:Vorabpauschale` | Settlement of the taxes that are due once a year for a fund that pays out little or nothing (PDF) | one balanced transaction with the taxes, which name the security; none if nothing is to be paid |
| `ING:Bestandsdetails` | Detail view of one security of a depot (PDF) | one snapshot of the position of that security, with what it cost if stated |
| `ING:Jahresdepotauszug` | Depot statement, annual or of a shorter period (PDF, several pages, older and newer printing of the table header; any number of positions, also none) | one snapshot of the depot with all positions |
| `ING:Umsatzanzeige` | Export of a current account (CSV), in two layouts, in any of the usual charsets and separators | one one-sided transaction per line, the balance as snapshot |
| `ING:Kontoauszug` | Periodic statement of an account of a savings or a current account (PDF, one or more pages: "Kontoauszug", "Quartals-Kontoauszug", ...) | one one-sided transaction per booking, the old and the new balance as snapshots |
| `ING:Bestandsveraenderung` | Notice of shares coming into a depot or leaving it without a trade (PDF): transfer, one side of an exchange or fund merger, split | one one-sided transaction with a quantity and the value 0 |
| `ING:Depotbewertung` | Valuation of a depot (CSV) | one snapshot of the depot with all positions and what they cost |
| `ING:Kostenaufstellung` | Yearly cost report of a depot (PDF) | fields only, nothing to book |
| `ING:Entgeltaufstellung` | Yearly statement of the fees of a payment account (PDF), in the form the law prescribes | fields only, nothing to book |
| `ING:Auftragsbestaetigung` | Confirmation that an order was accepted (PDF). What is executed of it has a settlement | fields only, nothing to book |
| `ING:Orderstreichung` | Confirmation that an order was deleted (PDF) | fields only, nothing to book |
| `PayPal:Aktivitaeten` | Export of the activities of a PayPal account (CSV, German web site) | one incomplete transaction per line in EUR on the account of the document, with the fee as second posting |

The comment at the head of each script describes the layout it reads and the decisions it takes.

**A script reads the family of a layout, not one sample: liberal in reading, strict in checking.**
Labels are found tolerant of their printing (`bankLabels`), columns are taken from the header row
of each page, optional parts may be missing, and what a document prints in several ways (signs,
dates, charsets) is read in all of them. What a script cannot read as intended must show in a
named check - above all the check that compares a sum of the document with its parts (`opening
balance + bookings = closing balance`, `gross value + adjustments = end amount`, `sum of position
values = total value`) - so that a misread document is stopped instead of booked wrongly. A
document does not fit (`Reason.EVALUATION_FAILED`) only if it is no document of this kind at all,
or lacks what no result can do without (the account, a date); the message names it.

`ING:Umsatzanzeige` reads two layouts of the same export with one script:

- **The layouts** are told apart by the header row of the table, not by the file name: the one with
  `Konto`, `Kontosaldo` and seven columns (`Buchung`, `Valuta`, ...), which names the account by its
  number, and the one with `IBAN`, `Saldo`, `Sortierung` and ten columns (`Buchung`,
  `Wertstellungsdatum`, ..., `Referenz`, `Saldo`, `Währung`, `Betrag`, `Währung`), which states the
  IBAN and a running balance per line. A file with neither header row does not fit
  (`Reason.EVALUATION_FAILED`, naming the columns of both).
- **Separator and charset** are found out from the file (`bankCsvDetect`): UTF-8 if the file is
  valid UTF-8 (with or without byte order mark), ISO-8859-15 (what the bank writes) otherwise; the
  separator is the first of semicolon, tab and comma with which a line is the header row of a
  layout. Cells may be quoted. Damaged text is not repaired: a file whose umlauts were destroyed
  has no header row and does not fit.
- **Order of the lines**: from the booking dates of the first and the last line; if they are of
  one day, from the running balance (the order in which each balance follows from the one before);
  only then from `Sortierung`, and without it the newest line is taken to be the first. The check
  `sorting` fails only if the lines are not sorted by date at all; an unknown `Sortierung` does not
  block the file. The order gives `sourceLine` and the direction of the check `running balance`.
- **Balance snapshot** (`"role": "closing"`): the stated balance is the balance of the day of the export, if the
  exported period reaches that day; otherwise, in the layout with a running balance, of the day of
  the newest line, if its running balance is the stated balance (nothing was booked since).
  Otherwise it is a field only (the layout without running balance, exported for an earlier
  period): the file does not say which day it belongs to.
- **Kinds**: the booking text is looked up in the table `kinds` of the script with `bankFindEntry`,
  tolerant of case and punctuation; a text that goes on behind a known one (`Gutschrift aus
  Dauerauftrag`) has its kind. `ING:Kontoauszug` has the same table: keep them equal. Texts the
  bank uses for several kinds of payments (`Gehalt/Rente`, `Zins / Dividende WP`, `Umbuchung`)
  name no kind.
- **Not read**: the bank code of the layout without IBAN is a constant of the script (a script
  sees only the document, not the institution of the account); a line in another currency fails
  `amounts in EUR`, because the file states no exchange rate to value it.
- **Row keys**: the seven columns both layouts have, as the text of the cell and in this order:
  booking date, value date, counterparty, booking text, purpose, amount, currency of the amount;
  scoped by the IBAN. The script gives these columns the same names in both layouts before it calls
  `bankKeyRows` (the names are not part of the key), so a booking has the same key in an export of
  either layout, and the keys of the seven-column layout are the ones of the version of the script
  that knew this layout only. `Referenz` and the running balance are not part of the key. The keys
  are equal only as long as the bank writes these cells with the same text in both layouts.
- **Checks** of the layout with the IBAN, besides `amounts in EUR` and `bookings within the period`:
  `IBAN check digits`; `sorting` (see above);
  `running balance` (the balance of each line is the one of the next older line plus its amount,
  lines of a day in the order of the file; the message names the date and both values of each line
  that does not follow); `balance of the newest line` (the balance in the head of the file).
- **Lossless**: every column of a line is an entry of the posting, as the text of its cell without
  the padding around the cell: `bookingDate`, `valueDate`, `counterparty`, `bookingText`, `purpose`
  (with its line breaks and inner spacing), amount and value, and in the layout with the IBAN also
  `reference` (`Referenz`) and `statedBalance` (`Saldo`). The currency columns are not stored; the
  check `amounts in EUR` stops a file with another currency. The `description` of the transaction
  is a title made of counterparty and purpose (runs of white space as one space); the posting has
  no `memo`.

## Accounts and incomplete transactions

- **`"account"` of the result** (`ParseResult.account()`): the account the document belongs to - the
  account of a statement, the depot of a settlement. Not a position and not a category.
- **`{"document": true}`** (`AccountRef.DocumentAccount`): the same account, for a format that does not name
  it. Who files the document has to say which one it is. Allowed for postings and snapshots, too (a
  snapshot without positions is the balance of a cash account).
- **`"incomplete": true`** (`ProposedTransaction.incomplete()`): the script proposes a part of the
  transaction on purpose, e.g. a statement line with its fee, whose other side the statement does
  not know. A transaction that is not marked must sum up to 0 - except one with a **single posting**,
  which counts as incomplete (`incompleteByDesign()`).
- **`"accountType"` of a category** (`AccountRef.Category.accountType()`): the type of an account that is
  to be created for the category: `Asset`, `Liability`, `Income`, `Expense` or `Equity`. Without it the
  type is left to the booking step.
- **For an account nobody knows yet**, the fields `accountName` and `bank` have the names the document
  prints, if the script returns them.

**Row keys across formats.** `sourceLineHash` is the identity of a line *within its format*; the
booking step has to keep one key per document that states a posting and to find a line by any of
them, per account. A key computed by `bankKeyRows` is 64 hexadecimal digits. A
format with an identifier of its own uses it directly, with a prefix naming the format so that it
cannot be taken for a key of another one: `"PayPal:" + <transaction code>`. The same booking in
another format has another key; it can only be recognized by comparison (same account, amount and
day, similar texts). A script therefore states the texts of a
line (`counterparty`, `purpose`) and its dates (`valueDate`, `bookingDate`) as completely as the
document does, also where it needs no text for its own key.

**`PayPal:Aktivitaeten`** (details in the head of the script):

- **Read by column names**: required are `Datum`, `Währung`, `Netto`, `Transaktionscode`; every
  other column is optional and any further one is ignored. Commas, semicolons or tabs, UTF-8 (with
  or without byte order mark) or ISO-8859-15. The export of the English site is not read; a file
  without the required columns does not fit and the reason names them.
- **Amounts**: `Netto` is amount and value of the posting on the PayPal account, so the account
  follows `Guthaben` line by line (`statedBalance`). `Brutto` − `Netto` is the fee: a second
  posting on the category `fee` (`accountType` `Expense`). Every transaction is `incomplete`; the
  open side is the gross amount.
- **Lossless**: `Transaktionscode` → `reference` and row key, `Zugehöriger Transaktionscode` →
  `relatedReference`, `Rechnungsnummer` → `invoiceNumber`, `Absender E-Mail-Adresse` →
  `counterpartyEmail`, `Name` → `counterparty`, `Bankkonto` → `counterpartyAccount`, `Datum` →
  `bookingDate`, `Datum` + `Uhrzeit` → `executionTime` (local time as written; `Zeitzone` is the
  field `timeZones`), `Beschreibung` → `bookingText`. `Name der Bank` and the amounts of `Versand-
  und Bearbeitungsgebühr` and `Umsatzsteuer` that are not zero are the lines of `purpose`.
- **Order**: derived from date and time of the first and last line, or else from the direction in
  which the balances follow; `sourceLine` counts from the oldest line.
- **Other currencies**: only lines in EUR are booked. A payment in another currency is booked by
  its conversion line in EUR (found through `Zugehöriger Transaktionscode`), with `originalAmount`,
  `originalCurrency`, `exchangeRate` and the counterparty of the payment. A line in another currency
  without such a conversion fails the check `foreign currency lines converted`: nothing of the file
  is booked.
- **Checks**: `transaction codes unique`, `gross, fee and net`, `running balance` (per currency),
  `lines in order of time`, `foreign currency lines converted`.

`ING:Kontoauszug` reads the periodic statement of an account as PDF. Its reading rules:

- **Header** (above the table of the first page that has one): `Alter Saldo` and `Neuer Saldo`
  are mandatory, each with its amount on the line of the label, optionally with a date (`vom
  <date>`); `Datum`, `Auszugsnummer` and `Seite <n> von <m>` are read if printed; so is a period
  (`<date> bis <date>`, `<date> - <date>`). Header blocks repeated on later pages are not read. The
  words the script accepts for each label are the lists at its head.
- **Account**: a line `<kind of account> Nummer <number>` (the kind is free text). An IBAN printed
  anywhere on the first page that ends with the account number is the account; without account
  number, the first IBAN with correct check digits above the table. Otherwise the IBAN is computed
  from the bank code (`Bankleitzahl`, `BLZ`) and the account number. With neither, the document
  does not fit, naming the missing identity.
- **Table**: every page with a header row (a date column `Valuta` and/or `Buchung`, a text column,
  an amount column, on one line) contributes its lines; the columns come from the header row of
  each page; pages without one (legal notes) are ignored. The table ends at the line `Neuer Saldo`
  on whichever page it is, on the other pages at the small print of the footer. A booking starts
  with a line that has a date in the leftmost date column; lines without one continue it, also at
  the top of the next page. A line starting in the date column with another text (a note, a
  footer) and the lines below it are no part of the table.
- **Carry-overs**: a line without date starting with a carry-over word (`Übertrag`, `Saldo
  Übertrag`, `Zwischensumme`, ...) is no part of a booking, if it has an amount or stands above the
  first or below the last booking of its page. An amount there must be the sum of the bookings so
  far, or the balance (check `carry-over = running sum`).
- **Dates**: `dd.MM.yyyy`, `dd.MM.yy`, `dd.MM.`; a missing year is the one that puts the day into
  the year up to the end of the period (or the date of the statement). `executedAt` is the booking
  date if that column is printed, else the value date; the posting gets `bookingDate` and
  `valueDate` only for the columns that are printed.
- **Amounts** (`bankSignedAmount`): a minus before or behind the number or `S` for a debit; nothing, a
  plus or `H` for a credit; thousands separators. Only the first line of a booking has an amount.
  A booking without readable amount fails `amounts readable` and counts as 0.
- **First line of a booking**: if the document prints texts as runs with spaces, the first run is
  the booking text and the rest the counterparty; if everything is printed word by word, the
  longest known booking text the line starts with is the booking text, and a line starting with
  none is the booking text as a whole. The lines below are the purpose, verbatim; `Mandat:`,
  `Referenz:` and `Gläubiger-ID:` at the start of a line of it fill `mandateReference`,
  `reference` and `creditorId`.
- **Snapshots** (`"role"`: `"opening"`, `"closing"`): the new balance at the date printed with it, else at the end of the period, else
  at the date of the statement. The old balance at the date printed with it, else at the day
  before the period, else at the day before the earliest booking - a derived date: if the statement
  before has a booking dated on or after that day, the comparison with the bookings shows a difference. A
  statement without bookings and without period proposes the new balance only.
- **Checks**: `amounts in EUR`, `IBAN check digits`, `all pages present` (the page numbers `<n> von
  <m>` of the file), `amounts readable`, `bookings within the period` (without period: none after
  the date of the statement), `opening balance + bookings = closing balance`, `closing balance of
  the table = closing balance of the header`, `carry-over = running sum`, `closing amount = closing
  bookings` (the optional section `Abschlussbetrag`).
- **Row keys**: `bankKeyRows` over the seven entries of `ING:Umsatzanzeige`: booking and value date
  as day numbers (empty for a column that is not printed), no counterparty, the first line as
  printed, the purpose with its lines, the amount as printed, `Euro`. The key does not depend on the
  page break or on how the first line is split, and a date without year is the same line only in
  the same year. It is **not** the key of the booking in a CSV export: the two sources write dates,
  amounts and texts differently.
- **What is not read, and how it shows**: a table with separate debit and credit columns, a
  statement without header block (balances only as lines of the table) and a value below its label
  instead of beside it do not fit (the message names the label or the header row that is missing).
  A counterparty that wraps is the first line of the purpose. A line of the purpose of the last
  booking of a page that starts with a carry-over word is taken for a carry-over (listed in the
  field `carryOvers`). A statement cut off without page numbers is found by the balance check only.

`ING:Wertpapierabrechnung`:

- The main block (`Wertpapierabrechnung` ... `Valuta`) is read by its labels, over all pages it
  spans; the notes below it and the footer are optional. The labels of the depot header may lack
  their colon.
- **Every line with an amount** between `Kurswert` and the end amount is a posting, whatever its
  label: the label decides the category (the table `categories` of the script: taxes -> `tax`,
  accrued interest -> `interest`, anything else, known or not, -> `fee`) and is the memo. No check
  notices a tax that is taken for a fee: a new name of a tax has to be added to all three scripts
  that know them (this one, `ING:Ertragsabrechnung`, `ING:Vorabpauschale`). Sums
  (`Zwischensumme`) are no postings. The check `gross value + adjustments = end amount` decides
  whether all lines were understood; a proposal that fails it does not balance.
- **Buy and sell** (`order type is known`): a sell has a negative amount and value on the security
  and its end amount credited. In a buy every line counts as printed; in a sell costs and taxes
  reduce and accrued interest increases the amount, printed unsigned or with their sign - the
  reading that explains the end amount is taken.
- **Bonds**: `Nominale` in a currency, `Kurs` in `%`.
- **Foreign currency**: with `Kurswert` not in EUR, the exchange rate (`Devisenkurs`,
  `Umrechnungskurs`, `Wechselkurs`; foreign units per EUR) and, if printed, a further line
  `Kurswert ...` in EUR are read, else the gross value in EUR is the foreign one divided by the
  rate. The posting of the security gets `originalAmount`, `originalCurrency`, `exchangeRate`. The
  end amount must be in EUR (`amounts in EUR` fails otherwise, or without rate).

- **Gain stated by a sale** (optional, `statedGain` on the posting of the security): a line anywhere
  from the title page on that names it (`Veräußerungsgewinn`, `Veräußerungsverlust`,
  `Veräußerungsergebnis`, `Gewinn/Verlust`, `Kursgewinn`, `Kursverlust`) and ends with a number,
  optionally followed by `EUR`. A minus before or behind the number, or a label naming a loss only,
  makes it negative. A line naming another currency, and several such lines with different amounts,
  are not read. No settlement of a sale was available: the labels are assumptions. The value is a
  reference only; it never fails a check.

`ING:Ertragsabrechnung` (dividend, distribution, interest of a security) is the sibling of
`ING:Wertpapierabrechnung`: the same depot header, a main block of one field per line from the title
down to `Valuta`. Dividends and distributions of the current printing, with taxes for two holders and in a foreign
currency, and a dividend of an older one were available; interest is assumed:

- **Title**: the first line of the main block, one of the list `titles` of the script
  (`Dividendengutschrift`, `Ertragsgutschrift`, `Ertragsabrechnung`, `Ausschüttung`,
  `Zinsgutschrift`, ...). A title naming a dividend gives the kind `Dividend` and the category
  `dividend`, one starting with `Zins` gives `Interest` and `interest`, any other `Distribution`
  and `distribution`. A document without such a title, depot header or `Valuta` does not fit - so
  the script and those of the other document types refuse each other's documents.
- **Read by labels**: `ISIN (WKN)`, `Wertpapierbezeichnung`; optional `Nominale` (`Stück 25`, `25
  Stück` or a nominal value), the income per unit (`Zins-/Dividendensatz`, `Ausschüttung pro
  Stück`, ...), `Ex-Tag`, `Zahltag` (the day of the transaction; else the value date); the gross
  amount (the first line starting with `Brutto...` that ends with an amount); the end amount (the
  line containing `zu Ihren Gunsten` or `zu Ihren Lasten`); `Abrechnungs-IBAN`, `Valuta`. Before
  SEPA the documents print `Abrechnungskonto` with an account number: its IBAN is computed with the
  bank code of the footer (`BLZ`, `Bankleitzahl`); `ING:Wertpapierabrechnung` does the same.
- **Tax contribution account**: a sentence below the block naming the `Einlagekonto` is the field
  `taxNote` and part of the memo of the income. The payment stays an income; that it reduces the
  acquisition cost for German taxes is not booked.
- **Every line with an amount** between gross and end amount is a posting, whatever its label:
  taxes (`Kapitalertragsteuer`, `Solidaritätszuschlag`, `Kirchensteuer`, `Quellensteuer`, `KapSt`,
  `QuSt`, ...; the label may contain a rate in percent) on the category `tax`, anything else on
  `fee`. Sums (`Zwischensumme`, `Netto`, a second `Brutto ...`, the converted amount) are no
  postings. Deductions reduce the amount, printed unsigned or with a minus - the reading that
  explains the end amount is taken.
- **Foreign currency**: the exchange rate is the number in parentheses of the first rate line
  (`Umg. z. Dev.-Kurs (1,083)`), else the last number of it (`Devisenkurs`, `Umrechnungskurs`,
  `Wechselkurs`; foreign units per EUR); amounts in the foreign currency are divided by it. The
  gross amount in EUR is a second `Brutto ...` line in EUR, else the converted one; if that explains
  the end amount up to one cent per converted line, the gross amount takes the cent of rounding, so
  that the transaction balances. The income posting gets `originalAmount`, `originalCurrency` and
  `exchangeRate`.
- **Result**: the end amount on the settlement account (`valueDate`), the gross amount negative on
  the income category (`accountType` `Income`), the deductions positive on their categories. The
  position gets no posting (its quantity does not change). Income and deductions carry
  `"instrument"`, and the result states `"account": {"depot"}`: the income belongs to the position of the security in that depot.
- **Checks**: `amounts in EUR`; `quantity * income per unit = gross amount` (compared only where
  the document prints a number of shares and an income per unit in the currency of the gross
  amount; tolerant of the rounding of the income per unit); `gross amount - deductions = end
  amount`. An informational line with an amount that is no deduction therefore fails the last
  check: the document is stopped, not booked wrongly.

`ING:Vorabpauschale` books the taxes on a fund for which the investor gets nothing. The lump sum they are calculated from is
the field `lumpSum` and no income: whoever sells the fund later is taxed for that much less, which is not calculated here.
Every line with an amount between the security and the end amount has to be a known tax (`taxes are known`), and together they
have to be the end amount (`taxes = end amount`). With an end amount of 0,00 there is no transaction.

`ING:Jahresdepotauszug` and `ING:Bestandsdetails` find their labels tolerant of case, spacing and
a colon. The statement reads a position that is split by a page break as one, ends the table of a
page at the closing line, a carry-over or the small print of the footer, and may have one position
or none (a snapshot without positions). The detail view may lack the rows `Altbestand`,
`Einstandskurs / Einstandswert`, `Gewinn / Verlust`, the table of the turnovers and its footnote.
A position valued in another currency fails `amounts in EUR`. The older printing of the annual
statement has the exchange rate below the price (foreign units per EUR): such a price is converted.
Both read their table with `bankRoleTable`, so other column headers need no change of the script.

`ING:Bestandsveraenderung` states a quantity, never a value. The posting on the position has the value
0 and the row key `ING:Bestandsveraenderung:<Belegnummer>`, so that a
later document finds it again. What shares that came in have cost, the document does not say. The kind is `Transfer` (shares leave at their
cost, without gain) or, for a split or free shares, `Split`; any other title, e.g. a worthless
write-off, fails `kind of movement is known`. Each side of an exchange is a document of its own.

`ING:Depotbewertung` reads its table by column names; the currency of an amount is the column behind it.
`Einstandswert` is the `costValue` of the position, `n.a.` is no value. `ING:Kostenaufstellung` and
`ING:Orderstreichung` return neither transactions nor snapshots: the costs of the report are contained
in fund prices and settlements already, and a deleted order moved nothing.

## What a script is

A function of the document that returns the result dictionary. The document is either a PDF, read
by its pages, or a text file, read by `bankCsv`; asking a document for the other form fails, so a
script fed with a document of the wrong format reports that.

```
doc -> {
	page = $doc.bankPage(0);
	title = $page.bankAnchor("Wertpapierabrechnung");
	...
	{
		"fields": { ... },
		"transactions": [ ... ],
		"checks": [ ... ]
	}
}
```

A script is free of side effects and deterministic. This is enforced when the script is loaded: it
may use only the operators and literals of the language, `filter`, the parser blocks below and the
pure built-in functions on texts, numbers, lists and dictionaries listed in
`DocumentParser.ALLOWED_BUILTINS` (`map`, `concat`, `sum`, `join`, `round`, `stringStartsWith`,
`regexReplace`, ...). Creating, changing, deleting or searching objects,
attribute access, the session, the current user, the time, random values, logging and `throw` are
rejected (`Reason.INVALID_SCRIPT`). The only input is the content of the document.

## Names of a bank

`"bank"` of the result becomes the correspondent of the document. The archive may know the bank by another name, such as that
of the company, which the language model has read in a letter. The file `bank.names` in the folder of the bank lists such
names. The correspondent that has one of them is taken, and a new one gets them as further names.

## Result structure

Validated strictly by `de.haumacher.scriniarius.bank.parser.result.ParseResultReader`: a missing mandatory
entry, a wrong type or an unknown entry is a parse failure (`Reason.MALFORMED_RESULT`) naming the
place, e.g. `transactions[0].postings[1].value: number expected, found text`.

```
{
	"kind":         "<kind of document>",                  mandatory, see DocumentKind
	"bank":         "<name>",                              mandatory
	"account":      <account>,                             mandatory: the account the document belongs to
	"subject":      "<text>",                              what it is about, e.g. the security, for the title
	"date":         <date>,                                the day it is of, as the archive should state it
	"period":       { "from": <date>, "to": <date>, "stated": true | false },
	                                                       the days it covers; only "from" may be nothing
	"fields":       { "<name>": <plain data>, ... },      mandatory
	"transactions": [ <transaction>, ... ],                optional
	"snapshots":    [ <snapshot>, ... ],                   optional
	"checks":       [ <check>, ... ]                       mandatory, names unique
}

<transaction> = {
	"executedAt":  <date>,                                 mandatory
	"kind":        "<kind of transaction, e.g. Buy>",     one of ProposedTransaction.KINDS
	"description": "<text>",                               a title, see below
	"postings":    [ <posting>, ... ],                     mandatory, at least one
	"incomplete":  true | false                            one-sided on purpose
}

<posting> = {
	"account": <account>,                                  mandatory
	"amount":  <number>,                                   mandatory, in the commodity of the account
	"value":   <number>,                                   mandatory, in EUR
	"memo":    "<text>",                                   a remark, e.g. the label of a fee
	"sourceLineHash": "<row key>",                         see below
	"sourceLine":     <whole number from 1 on>,            position of the line in the document, see below
	"instrument":     { "isin": "...", "wkn": "...", "name": "..." },
	                                                       the security a posting on another account than
	                                                       its position is for, see below

	what the bank states about the movement, all optional:
	"bookingDate":         <date>,                         the day the bank booked the line
	"valueDate":           <date>,
	"counterparty":        "<text>",                       name of the payer or payee
	"counterpartyAccount": "<text>",                       IBAN or account number of the other side
	"counterpartyBic":     "<text>",
	"counterpartyEmail":   "<text>",                       where the source identifies the other side so
	"purpose":             "<text>",                       as written, line breaks and spacing kept
	"bookingText":         "<text>",                       e.g. Lastschrift
	"reference":           "<text>",                       of the bank; the order number of a trade
	"relatedReference":    "<text>",                       reference of a related line (refund, funding)
	"invoiceNumber":       "<text>",                       invoice or order number the line names
	"endToEndReference":   "<text>",                       SEPA
	"mandateReference":    "<text>",                       SEPA
	"creditorId":          "<text>",                       SEPA
	"statedBalance":       <number>,                       balance of the account after the line
	"originalAmount":      <number>,                       a movement in a foreign currency
	"originalCurrency":    "<text>",
	"exchangeRate":        <number>,
	"price":               <number>,                       per unit in EUR, on the security of a trade
	"tradingVenue":        "<text>",
	"executionTime":       <date-time>,                    as bankFindDateTime() returns it
	"statedGain":          <number>                        the gain (negative: loss) a sale states, on the
	                                                       security of the sale
}

<account> = { "iban": "<IBAN without spaces>" }                              a cash account
          | { "depot": "<depot number>" }                                    a depot as a whole
          | { "depot": "<depot number>", "isin": "...", "wkn": "...", "name": "..." }
                                                                             a security in a depot
          | { "category": "fee" | "tax" | ..., "label": "<label in the document>",
              "accountType": "Expense" | "Income" | ... }                    income or expense
          | { "document": true }                                             the account of the document

<snapshot> = {
	"account":      <account>,                             mandatory
	"snapshotDate": <date>,                                mandatory
	"totalValue":   <number>,
	"role":         "opening" | "closing",                 the balance the period begins or ends with
	"positions":    [ { "isin": "...", "wkn": "...", "name": "...",
	                    "quantity": <number>, "price": <number>, "value": <number>,
	                    "costValue": <number> }, ... ]         costValue: what the position cost in EUR
}                                                          per position: isin and quantity mandatory

<check> = { "name": "<name>", "passed": true | false, "message": "<the compared values>" }
```

- **Plain data** in `fields`: text, number, boolean, date (`bankDate`), date-time (`bankFindDateTime`),
  nothing, and lists and dictionaries of them.
- **Accounts are named by bank-side identifiers**, never by an application object.
- **Sign convention**: a positive `amount`/`value` increases what the account holds (securities or
  money received, an expense paid); a negative one decreases it (money paid, securities delivered,
  a discount received). `amount` is in the commodity of the account (number of shares on a security
  position, EUR otherwise), `value` always in EUR. The `value`s of the postings of a transaction
  must sum up to exactly 0 (`ProposedTransaction.balanced()`); the booking step checks this for every
  parser. A script takes the amounts as printed in the document instead of computing a balancing
  amount, so that an inconsistent document does not balance.
- **One-sided transactions**: a script that reads a statement of one account (`ING:Umsatzanzeige`)
  proposes a transaction with a single posting on that account. Such a transaction is not balanced;
  the booking step books it as unbalanced, to be categorized later.
- **The line belongs to the posting**: a line of a statement is a movement on one account, so what
  the bank says about it are entries of the posting on that account (`ProposedPosting.BANK_ATTRIBUTES`). A script passes the
  text of the document unchanged; a text of white space only, or an entry that is absent or `null`,
  is no value. A script fills what its document states, nothing else: `ING:Umsatzanzeige` fills
  `bookingDate`, `valueDate`, `counterparty`, `purpose`, `bookingText` and, in the layout that has
  them, `reference` and `statedBalance`; `ING:Kontoauszug` fills `valueDate` and `bookingDate` (each only if its column is printed),
  `counterparty`, `purpose`, `bookingText` and, from labelled lines of the purpose, `reference`,
  `mandateReference` and `creditorId`; `ING:Wertpapierabrechnung` fills `reference` (the order
  number), `price` (if in EUR), `tradingVenue` and `executionTime` on the posting of the security,
  for a trade in a foreign currency also `originalAmount`, `originalCurrency` and `exchangeRate`,
  and `valueDate` on the posting of the settlement account. `PayPal:Aktivitaeten` see above.
  `counterpartyBic` and `endToEndReference` are filled by no script yet.
- **`instrument`** (optional, `ProposedPosting.instrument()`): the
  security a posting on a money or category account is for - the income of a dividend, its taxes -
  by `isin` (mandatory), `wkn` and `name`. The postings of a trade need none: costs and taxes in the
  transaction of a security posting belong to it. A result with such a posting states the depot as
  its `account`: the posting belongs to the position of the security in that depot.
- **`statedGain`**: a reference value like `statedBalance`. Nothing is booked from it.
- **`description`** is a title of the transaction. Nothing of a document may be in the description only.
- **`sourceLineHash`** (optional, `ProposedPosting.sourceLineHash()`): the stable identity of the line of the document a posting was read
  from, as `bankKeyRows` computes it. A script that reads a statement line by line sets it, so that
  a line contained in several overlapping exports is booked once. It is absent (`null`) for a document that is imported
  as a whole, where the identity is the document.
- **`sourceLine`** (optional, `ProposedPosting.sourceLine()`): the
  position of the line in its document in chronological order, 1 = the **oldest** line of the
  document, whichever way the file is sorted (`bankNumberRows`). It gives the lines of one day an
  order, so that a running balance is defined for any selection of lines. It is comparable within
  one document only: the same line has another number in another export. The statement
  scripts fill it (both layouts list the newest line first; the layout with the IBAN states its
  sorting, which is used); a document imported as a whole leaves it out.
- **`statedBalance`**: the balance of the account after the line, for a comparison line by line.
- **Roles**: at most one snapshot is the opening and one the closing balance, only of a cash account and
  only with a `totalValue`: `ParseResult.openingBalance()`, `closingBalance()`. The opening balance is dated
  on the day before the first one of the period, or, if the document names neither, before its earliest line.
- **Snapshots**: `account` says what the balance is of. `{"depot"}` with all positions of the depot
  (`ING:Jahresdepotauszug`); `{"depot", "isin", ...}` with the one position of that security, for a
  document that states one holding only (`ING:Bestandsdetails`), `totalValue` being the value of
  that position; `{"iban"}` without positions for the balance of a cash account
  (`ING:Umsatzanzeige`). A position may lack `price` and `value`, if the document states none.
- **Numbers** are `double` in TL-Script and become `BigDecimal` in the result with the shortest
  decimal text of the `double`, so a number read from a document keeps the digits printed there.
- **Checks** are data: a document that fails a check still has a result, with the check marked as
  failed and both compared values in its message. A result with a failed check must not be booked.
- **Checks of the application** (`DocumentChecks`) are made of every result whose own checks
  all pass, so a script cannot omit them; a failure is added to the checks of the result under a name
  starting with `application:`. Every number to book or to compare is printed in the document or
  follows from printed ones (divided by a printed `exchangeRate`; the one posting that closes a
  balanced transaction or is the part between two printed numbers); ISIN and IBAN have correct check
  digits, a depot number is nothing but a number; quantity * price = value and the positions add up to the total of a snapshot; `statedBalance`
  of consecutive lines follows from the amounts. Artificial fixtures therefore need valid identifiers.
- A document that does not fit the script at all (a missing anchor or mandatory field, a text that
  is no number) is a parse failure (`Reason.EVALUATION_FAILED`) naming what was not found.

## Parser blocks

All blocks are TL-Script functions with the prefix `bank`, implemented in
`de.haumacher.scriniarius.bank.parser.ParserFunctions` (on top of the block classes `PageText`,
`PageRegion`, `TableRows`, `FieldExtractor`, `CsvText`, `RowKeys`, `ValueParsers`). Coordinates are
PDF points from the top left corner of the page. A block that does not find what it is asked for fails; only the `bankFind...` blocks
return nothing instead, for the optional parts of a layout.

The text of a PDF is what a reader sees, for all scripts (`PageText`): a blank the next letter is printed over, or with no more room than between
two letters, is none, whatever the file contains, and one that is to be seen stays. The mark of a footnote, smaller and raised beside a number that
has its decimals or a day, is left out. Small raised digits behind any other number may be its decimals: they are a text of their own.

| Function | Result |
|---|---|
| `bankPageCount(doc)` | Number of pages. |
| `bankPage(doc, index)` | The page with the zero-based index. |
| `bankPages(doc)` | All pages, to read a table that continues on the following pages. |
| `bankPageWidth(page)`, `bankPageHeight(page)` | Size of the page. |
| `bankAnchor(page, text, after)` | First text run with exactly this text; with `after` only runs below that anchor. |
| `bankAnchorPrefix(page, prefix, after)` | First text run starting with the prefix. |
| `bankFindAnchor(page, text, after)` | Like `bankAnchor`, but nothing if there is none. |
| `bankFindAnchorPrefix(page, prefix, after)` | Like `bankAnchorPrefix`, but nothing if there is none. |
| `bankLeft(run)`, `bankRight(run)`, `bankTop(run)`, `bankBottom(run)` | Edges of a text run, to compute region edges with a padding. |
| `bankRegion(page, left, top, right, bottom)` | Rectangular region; an edge not given is the page edge. |
| `bankColumn(region, left, right)` | The region narrowed to a column. |
| `bankText(region)` | Text of the region or page, or of a text run (an anchor): runs of a line joined by a space, lines by a newline. |
| `bankTable(region, columns, key, separator, leftAligned)` | The rows of a table printed in the region (without its header row). `columns` is a dictionary name → left edge, e.g. computed from the anchors of the header row; a column ends where the next one starts, and a run belongs to the column its center lies in. Each line is a row; with `key`, a row starts with each line that has a cell in that column and the lines below continue it. A row is a dictionary name → text (runs joined by a space, lines by a newline); an empty cell has no entry. With `separator` (e.g. `"\t"`, a text no PDF contains), the runs of a line are joined by it instead of a space, so that parts printed as separate runs (a booking text and the counterparty behind it) can be told apart with `split`. `leftAligned` names the columns printed left-aligned with texts that may reach into the next column: a run that starts in such a column belongs to it, wherever its center lies. |
| `bankRoleTable(regions, roles)` | **The first choice for a table of a PDF.** The rows of a table over all given pages, by the roles of its columns: `date`, `text`, `counterparty`, `security`, `quantity`, `price`, `value`, `balance`; no offsets and no exact headers. `roles` is a dictionary from the role to header texts in addition to the usual ones (`RoleTable.Role`); the first role starts a row, also across a page break. A table of holdings (`quantity`, `security`, `price`, `value`) with unknown headers is found by its content: an ISIN per row, and quantity * price = value in the same three columns of at least two rows; an ambiguous table is refused. Returns `{"rows", "total", "byContent"}`; `total` is the number below the table that is the sum of the column `value`. |
| `bankMergeRows(rows, key)` | Merges rows that are parts of one row: a row with a value in the column `key` starts a row, the rows without one continue it (texts joined by a newline, of other values the first). For a table read line by line (`bankTable` without key) from several pages, after the script removed the lines that belong to no row. Rows before the first keyed row become one row without key. |
| `bankLabels(region, labels)`, `bankLabel(region, labels)`, `bankFindLabel(region, labels)` | All occurrences / the first occurrence (failing, or nothing if there is none) of a label or of one of several alternatives in a region (`$page.bankRegion()` is the whole page), found tolerant of the printing: case, white space and a colon behind the label do not matter; the label may be printed word by word, or be the start of a run that goes on with the value. The result is a run covering the label. |
| `bankValue(area, labels)` | **The first choice for a value behind its label.** The text printed behind a label on the same line, up to the next wide gap; no region and no offsets needed: `$page.bankValue(["Depotnummer", "Depot-Nr."])`. Fails if there is no such label or nothing behind it. |
| `bankFindSmallRun(region, height)` | The first run of the region printed smaller than the glyph height: the start of the small print below a table without closing line. |
| `bankCsv(doc, charset, separator, quote)` | Reads a text file of separated values in the charset the bank writes (`"ISO-8859-15"`, `"UTF-8"`, ...). Cells may be quoted (default `"`) and then contain the separator, line breaks and the doubled quote. The value for `bankCsvFields` and `bankCsvTable`. |
| `bankCsvLayout(doc, readings, layouts, quote)` | Reads a text file that is written in one of several ways and has one of several layouts. `readings` is a list of `{"charset", "separator"}`, tried in this order (a reading in whose charset the file is no text is skipped); `layouts` is a dictionary name → columns of the header row. The result is `{"csv", "layout", "charset", "separator"}` for the first reading in which a line has all columns of a layout: `csv` is the value for `bankCsvFields` and `bankCsvTable`, `layout` the name of the layout. Fails naming the layouts and the readings if there is none. |
| `bankCsvDetect(doc, layouts, separators, fallbackCharset, quote)` | Like `bankCsvLayout`, finding out by itself how the file is written: UTF-8 if the file is valid UTF-8 (with or without byte order mark), else the fallback charset (`ISO-8859-15`); the separator is the first of `separators` (`;`, tab, `,`) with which a line has the columns of a layout. The same result dictionary. |
| `bankCsvFields(csv, before)` | The key/value lines of the file as dictionary key → list of values: the first cell is the key, a line of one cell `key: value` is split at the colon. With `before` (column names of the table), only the lines before the header row of the table. |
| `bankCsvTable(csv, columns)` | The table of the file: the first line with all given columns is the header row, each line below with a non-blank cell is a row, a dictionary column → trimmed cell. Fails if there is no such header row or a row has another number of cells. A repeated column name gets the suffix `#2`. |
| `bankKeyRows(rows, columns, scope)` | The rows, each with the additional entry `rowKey`: a stable identity for `sourceLineHash`, see below. |
| `bankNumberRows(rows, newestFirst)` | The rows, each with the additional entry `rowNumber`: 1 for the oldest row of the file, counted from the end of the file if it lists the newest row first. The value for `sourceLine`. |
| `bankPairs(list)` | Each element with its successor: `[a, b, c]` → `[[a, b], [b, c]]`, to compare each row of a statement with the one before it (a running balance). |
| `bankLines(text)` | The non-empty, trimmed lines of a text. |
| `bankFields(text, labels, multiline)` | Dictionary label → value of the lines starting with a label (longest label wins); the fields named in `multiline` continue on lines without label. |
| `bankField(fields, label)` | Value of a mandatory field; an optional one is read with `$fields["label"]`. |
| `bankNumber(text)` | **The one number in a text, however it is printed**: `12,5`, `40 Stück`, `1.234,56 EUR`, `EUR 25,10`, `85,40-`. Fails for none or several. |
| `bankDecimal(text)` | German decimal number: `1.267,10`, `- 7,87`. |
| `bankSignedAmount(text)`, `bankFindSignedAmount(text)` | An amount as bank statements print it → `{"amount", "currency"}`: a minus before or behind the number or `S`/`Soll` for a debit, nothing, a plus or `H`/`Haben` for a credit, an optional currency or unit: `12,34-`, `1.234,56 S`, `H 12,34`, `1.000,00 Euro`. The `Find` form returns nothing for another text. |
| `bankMoney(text)` | `EUR 1.267,10` → `{"amount", "currency"}`. |
| `bankQuantity(text)` | `Stück 1,80072` → `{"amount", "unit"}`. |
| `bankAmount(text)` | An amount followed by its unit or currency, the order of tables and web views: `20 Stück`, `297,55 EUR`, `+1.267,10 EUR` → `{"amount", "unit"}`. |
| `bankDate(text)` | First date `dd.MM.yyyy` in the text. |
| `bankDates(text, reference)`, `bankFindDate(text, reference)` | All dates of a text / the text as a date (nothing if it is none), in the forms `dd.MM.yyyy`, `dd.MM.yy`, `dd.MM.`. A short or missing year is completed from the reference date: the year, or the day, closest to it. |
| `bankFindDateTime(text)` | First date with the time of day following it; nothing if there is no time. |
| `bankDays(from, to)` | Number of days from one date to the other (negative if `to` is the earlier one), to check that a date lies in a period. |
| `bankAddDays(date, days)` | The date that number of days later (earlier with a negative number), e.g. the day before the first booking of a statement. |
| `bankFindIsin(text)` | The first ISIN with a correct check digit in a text, e.g. in the cell of a security; nothing if there is none. |
| `bankIsinWkn(text)` | `ISIN (WKN)` or `ISIN <isin> / WKN <wkn>` → `{"isin", "wkn"}`. Checks the form only. |
| `bankIsinValid(text)` | Whether the text is an ISIN with a correct check digit; for a named check. |
| `bankIban(text)` | IBAN without the spaces of its printed groups. Checks the form only. |
| `bankIbans(text)` | All texts of the form of an IBAN in a text, without spaces. Checks the form only. |
| `bankIbanValid(text)` | Whether the text is an IBAN (without spaces) with correct check digits; for a named check. |
| `bankGermanIban(bankCode, accountNumber)` | The IBAN of a German account by the standard rule, for a document that names an account by its number only. Only for a bank that follows the standard rule. |
| `bankFindEntry(mapping, text)` | The value of the entry of a dictionary whose key the text is or starts with (followed by another word), compared without case and punctuation; the longest key wins. For tables of texts of a bank, e.g. booking text → kind. |
| `bankRequire(value, description)` | The value; fails with `Not found: <description>` if it is nothing, an empty text or an empty list. |
| `bankCheck(name, passed, message)` | A named check. |
| `bankCheckNear(name, leftLabel, left, rightLabel, right, tolerance)` | A named check that two numbers are equal up to a tolerance; the message names both values. |

### Blocks for what a reader sees

The scripts that fill in a form use only these. They work on the document with all its pages, and on a page, a region or a text, too
(`PrintedLines`, `PrintedTable`): words that stand close together are one text, a gap or a line of dots separates two. In a text
file, the cells of a line are its texts; the charset and the separator are found by the content. They return texts as they are printed.

A label is a text or a list of texts for the same thing, of which the first that is printed counts. Case does not matter. Where the label
is the whole text, it comes before texts that only begin with it. **Nothing is guessed:** a label that is printed more than once with
different values fails and names the places; `after:` and `before:` with a text that is printed between them say which one is meant, or
`which` with `"first"` or `"last"`. An entry of a form compares what it reads: the same day with other words behind it is the same value.
A text `before:` that is not printed has no effect; if one `after:` is not printed, there is nothing.

Where a document repeats the same labels, once for each settlement or each security, `bankParts` divides it. All functions of the
document work on a part. The script gives the parts to the entry `parts` (settlements) or `positions`, and each entry that uses `$part` is
evaluated for each of them.

| Function | Meaning |
| --- | --- |
| `bankLineAmount(document, label, after, before, which)` | The amount at the end of the line that begins with the label, with its sign and its currency: `EUR 4,00-` of `Costs (see page 2) … EUR 4,00-`. |
| `bankTextBeside(document, label, after, before, which, lines)` | The text behind the label in the same text, or else the next one on the line. With `lines`, also what goes on below it, on so many lines at most, up to one with a label of its own. |
| `bankTextBelow(document, label, after, before, which, lines)` | The text below a header, with `lines` as for `bankTextBeside`. |
| `bankTextAfter(document, words, before, after, which)` | What follows some words, also within a text: the rest of the line and the next line, or up to the words `before`. |
| `bankParts(document, begin, above, after, before)` | The parts of the document. Each begins with the text, or with one of a list, and ends before the next one; `above` lines before it belong to it, too. A part that begins with the same line as the one before, with a number in it, continues that one: a block that goes on on the next page. |
| `bankHas(document, words)` | Whether the words are printed. |
| `bankCharges(document, {label: kind}, after, before)` | The amounts at the end of all lines that begin with one of the labels, as the charges of a settlement. The kind is `fee`, `tax` or `income`, with `received` behind it if it is paid to the customer. What is not printed or 0 is left out. An amount in another currency stays as printed, see `exchangeRate`. |
| `bankRows(document, headers, after, before)` | The rows of a table over all pages, each with the texts by the headers, several lines separated by a line break. All headers on the line make columns, also those not asked for. The order of the headers is of no importance: a row begins where the first column has a value, or the first one with days if that says more. One text of the PDF that reaches over two columns is divided where the second one begins, if a complete value stands before it or most rows have it so; a long text that runs below an empty neighbour stays whole. Lines with a balance, a carry-over or a total are no rows, further lines of a row belong to it, also on the next page. A page without the headers keeps the columns. The headers of another table end it. So does the last balance below rows with days, whatever follows: a table that explains the interest may look like rows. It is none if headers follow, if the same balance was printed between rows before, or if it is a carry-over: the first line of its page, or one with rows on the next page and none below it on its own. Headers may take several lines, the last of them with days. |
| `bankDebitOrCredit(debit, credit)` | The amount of a line with a column for each, negative for a debit. |
| `bankLine(text, number)`, `bankLinesFrom(text, number)` | One line of a text or a part, or all from this one, in one line. The first is 1, the last -1. Nothing if there are fewer. |
| `bankNumberIn(text, number)` | The amount in a text, to compute with it. If there are several, `number` says which: 1 is the first, -1 the last. |

### Row keys

`bankKeyRows(rows, columns, scope)` gives each row the key SHA-256(scope, the values of the defining
`columns`, n) as 64 hexadecimal digits, n being the number of rows before it in the same file that
are equal in the scope and all defining columns. A value is taken as text without leading and
trailing white space and with each run of white space replaced by one space.

- The key does not depend on the position of the row, on the other rows or on the columns not
  named: a line has the same key in every export that contains it.
- The `scope` (the IBAN of the account) keeps equal lines of different accounts apart.
- Lines that are equal in all defining columns are different bookings and cannot be told apart.
  They get the counters 0, 1, 2, ... in the order of the file. Because they are interchangeable,
  the set of their keys is the same in every export that contains all of them, in whatever order;
  an export with a further equal line adds exactly one key. The limit: if the bank lists only some
  of several equal lines of a day in one export and the rest in another one that does not repeat
  the first, the second export yields keys that are already booked, and those lines are taken for
  known. Exports cut by booking day do not do that.

A new block is a public static method in `ParserFunctions`, annotated `@SideEffectFree`, with unit
tests on at least two layouts.

## Tests

Every script has regression tests against **artificial fixtures**: PDFs and CSV files generated at
test time that reproduce the layout with invented values (`src/test/java/de/haumacher/scriniarius/bank/parser/`). No
data of a real document belongs into a script, a test or a comment.
