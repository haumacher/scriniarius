---
description: The page Parsers - which documents of banks can be read, checking and releasing a parser the language model has written, writing it again, switching it off, confirming a document that looks different.
order: 20
---

# Parsers

A parser reads the [statements](doc:statements) of one bank without the language model. Some belong to the application. The language model writes
others when somebody [asks for one](doc:open-items#no-parser). Those are used for nothing until an administrator releases them here. The number at
the page says how many wait.

Select a parser to see its script and what it knows a document by. Those of the application cannot be changed. They come with a new version.
If one of them reads a document wrongly, [have one of your own written](#replacing-a-parser-of-the-application).

## Releasing a parser

The application has checked the parser already: everything needed for booking is there, the amounts add up, and nothing of the document is in the
parser. Whether the right words are in the right place is for you to see: documents that look like this one are booked without a question.

1. Select the parser. Below its state you see what it reads in the document it was written for, as it will be booked.
2. Open the document at *Written for* and compare:
   - of an account: the period, the balances, and the payments with their signs
   - of a purchase, a sale or an income: the security, the units, the price, the gross amount, each fee and tax, the net amount and the day of payment
   - of a portfolio: the positions and the total
   - of a document with several settlements: whether each of them is there
3. Look at *Other documents of the area*. The parser fits them and was tried with them. One that is not read
   completely does not keep you from releasing the parser: nothing is booked from that document. If it is of the same form, *Write again* is better.
4. If the page says *This parser does without some entries*, the language model has found no way to read them, for example an account number that is
   printed in part only. The amounts are booked the same without them. Without the account or the portfolio, a document is booked in the one of the
   dossier it is in. If you need one, *Write again* and say where it is printed.
5. Press *Release*.

If something needed for booking is missing, the page says what, and the parser cannot be released. This also holds for parsers that were
written by a former version and still wait. Those already released stay in use.

If a document prints a further security, a further settlement or a further line of the account that the parser has not read, nothing of it is booked, and the parser is not
offered for release if it is the document it was written for. This may also affect a document that only names a second security, if it stands apart
from the running text. Have the parser written again then, and say what the other security is for.

Nothing is booked either if an amount is printed with a minus that does not belong there, if the settlements of a document are of several portfolios
or accounts, and if the lines of an account are in another currency than EUR.

From then on, the parser counts for all [areas](doc:areas). The documents that lack a parser are read again by themselves, and booked if it fits.

Administrators have access to all areas. When they release a parser, they therefore also see the document it was written for.

## Writing it again

If something is wrong, press *Write again* and say what: *The payee is in the second line.* The new parser waits for its release, too. If the former
one is in use, it stays so until then. Nobody can change a script by hand.

If only one or two values are wrong, [Albert](doc:albert#correcting-a-parser) is quicker: open a document with the wrong value and say what is wrong. Albert
changes these entries alone and leaves the rest. Whoever may change the document can ask for that.

## Releasing a corrected parser

If a parser replaces a released one, because Albert has corrected it or it was written again, the page says so in a box at the top: which entries
it reads otherwise, how many documents the former one has read, and what becomes of them. Open *What changes in the documents* below it
to see each value, the former one and the new one, and whether the document changes by itself or asks. Of many documents, only the newest are compared
for this, and the box says how many were not. Whoever has asked Albert for the correction is only told about the documents they may see.

With the release, the former parser is switched off, and each of its documents is read once more in the background, before any other document is read:

- **Only texts and days are read differently**: the document changes by itself. Its payments stay the same ones and get the new texts and days. What somebody has
  added or changed by hand stays, such as a note, the contract a payment is assigned to, or a corrected payee. If another document states the same payment otherwise,
  the payment stays as it is. A payment somebody has deleted does not come back. [*Read again*](doc:filing#reading-again) brings it back.
  If the new parser reads another amount in its line, that line is new, and the document asks.
- **An amount, an account, a number of units or the number of lines is another one**: the document stays as it is booked and is an
  [open item](doc:open-items#document-read-differently). There, somebody compares both and has it booked again or leaves it.
- **The new parser does not read it completely, or nobody has confirmed its texts**: it stays as it is booked, and says so itself. *Read again* tries
  it once more and puts it into the open items if it has to be confirmed.

If such a document is read again and another parser fits it than the one in place of the former one, e.g. one of the application, it is read with that one. The
document says so, and *Parser* below *Stated by the bank* names it.

What was confirmed for the former parser is confirmed for the new one, too, as long as both are for the same kind
of document.

Was the correction a mistake? Select the former parser and press *Release*. The corrected one is switched off, and the same holds for its
documents: texts and days change back, and the others ask. What was left as it was booked is right again. The page shows before what that changes.

## Switching off and deleting

*Switch off* ends the use of a parser. What is booked stays. You can release it again, and any other one that was released in its place since is
switched off then. *Delete* removes it for good. That is refused as long as documents are booked as it has read them and there is another
parser in its place. To get rid of a bad correction, first release the former parser, book the documents again that ask for it, and then delete the corrected one.

## Replacing a parser of the application

Open a document it reads wrongly, and choose *Have a parser written* in the menu *More*. Only administrators can do that. Once you release the new
parser here, it has priority over the one of the application. The document is read again, and with it those of the same form that are not booked
yet. What is booked from others stays. If the document itself is booked and a payment would go that somebody has added something to, it stays, too, and becomes an
[open item](doc:open-items#document-read-differently).

If the checks of the one parser fail for a document and those of the other pass, the other one is used.

An update of Scriniarius may bring a parser for the same documents, too. The released one stays in use. Select it, and you see a note about the one
of the application. To use that one, switch the released one off.

## Confirming a document

When you release a parser, the document it was written for counts as confirmed. From then on, a document is booked by itself only if it looks like a
confirmed one: besides its values, it prints nothing that was not in one of those. A sale a parser for purchases reads, a cancellation or an account in another currency has
another text somewhere, so nothing of it is booked. The document is in the [open items](doc:open-items#document-not-booked) with the texts that are new,
and so is one of a kind you have not seen yet, for example the first incoming payment in an export without balances.

1. Compare the kind, the amounts and their signs with the document, and look at *New texts*, which has all of them in full. Is it still what the parser takes it for?
2. If so, press *Confirm*. Only administrators see this button. The document is booked, and so are others that waited for the same. Its texts are known from then on, in all
   areas, but nobody in another area gets to see them.
3. If it is something else, press *Have a parser written*. The document gets a parser of its own.

Expect some questions in the beginning, for example for the first document with a further tax or on a second security, and one when a bank changes its form. Names, numbers, days and the lines
of a table are no texts of the bank. Statements of an account whose balances and lines add up are never asked about.

The texts are kept with the confirmed document. If you delete it, the parser asks again. What a parser has booked before this version counts as
confirmed.

## If no parser comes

- **No language model:** set one up first. Until then, nobody can ask for a parser.
- **The document is too long:** the language model gets the beginning only. If even that is too much, have the parser written for a shorter statement
  of the same bank, and it reads the long one as well.
- **The document is none that can be booked,** such as an invitation or a cost report: no parser is written for it.
- **No parser passes the checks:** open the document. *Attempts of the language model* shows for each which values it did
  not read correctly and what else was wrong, and its script. The language model has up to eight attempts, and it ends after three in a row that
  are no better than one before. An attempt that only lacks entries no check and no amount depends on passes without them, and the attempt says which. Press *Try again*, or use a stronger language model.
  For a single document, the [form can be filled in](doc:open-items#form-to-confirm) instead.

If you have said who the documents are from, it helps: the language model then gets up to two more of the same sender that look similar, and
the parser has to read them all.

When a parser reads these, it is tried with the other documents of the area it fits. If it does not read one, the language model is shown that
document, too, and goes on; up to three are added in this way. Each of them makes the next attempts more expensive, so the page says how many
documents were shown. If two attempts in a row bring nothing new for such a document, it is given up, and those with the same problem are not shown
at all. If nothing better comes of it, the parser that reads most documents is the one you get; the last entry says which attempt it is from. The language model may also find
that such a document is something else, such as a cancellation. The parser does not fit it then, and you find it
with this note among the *Other documents of the area*.

If the application is restarted in the middle, the work begins anew once. If that happens a second time, it ends, and you can ask for it again.
