---
description: Open items - what Scriniarius cannot decide itself about payments and statements, assigning payments, an invoice without an account, a payment for several contracts, another amount than a contract expects, a new contract or a change of one in a letter, advance payments that differ from the bill, the statement of a loan that differs, a possible duplicate, a document of a bank that is not booked, one that a corrected parser reads differently, a document without a parser, a form the language model has filled in, a replaced file.
order: 47
---

# Open items

Here you find everything about [payments](doc:accounts), [statements of a bank](doc:statements) and [contracts](doc:contracts) that needs your answer. The number in the
navigation says how much it is in the chosen area. The page appears as soon as the area has an account or an open item.

Select an item on the left, and the answers are on the right. Afterwards, the next one is selected. On a phone, tap the item. If it is settled
elsewhere, for example on the page of the dossier, it goes by itself. If there are items of different kinds, *Kind* above the list shows only
one of them.

## Payment without assignment

It is not known yet what the payment is for. Press *Assign to an account* or [*Split*](doc:accounts#splitting-a-payment).

After the first statement, there are many. Select several and assign them at once. Sort the list by *Who or what*, and the payments to the
same payee are next to each other.

If the [marks](doc:dossiers#marks) of several dossiers fit, the list says, for example, *Repairs or Roof?*. Press the right one at the
payment. How payments get to their account by themselves is described in [Accounts and payments](doc:accounts#assigning-payments-by-themselves).

## No account for the invoice

It is known which [invoice](doc:accounts#the-invoice) the payment is for, but not on which account it is to be booked. The item says what is missing:

- **The invoice is in the inbox.** Put it into a dossier with an account, and the payment is booked by itself.
- **Its dossier has no account.** *Create an account* gives it one. Or put the invoice into another dossier, too.
- **Several of its dossiers have an account.** Press the right one, or *Split*.

## Payment for several contracts

The payment fits several [contracts](doc:contracts#one-debit-for-several-contracts), but the amount is not what they expect together. At the
payment, you see what is due for each of them, and by how much the amount differs. Press *Split over these contracts*. The amounts are filled in,
and you change what is different this time.

If it is for one of them only, press *Assign to an account*.

## Amount differs from the contract

A contract was paid with another amount than it expects. The payment is booked there already. Only one thing is open:

- *New amount*: this is to be paid from now on. The contract expects it from this payment on.
- *Once only*: what the contract expects stays. You are not asked about this payment again.

You are asked about the first of these payments. If later ones had the same amount, *New amount* settles them, too. You are not asked about payments that
are older than half a year, or two years with a yearly contract. They are on the page of the contract.

## New contract?

A letter says what you have to pay again and again, and there is no such contract yet. Several letters about the same contract are one item with
the values of the newest.

- *Create* opens the dialog with what is in the letter. Check it and press *Create* there. The letters are then in the dossier of the
  contract, and payments and further letters follow by themselves. Before that, nothing is created.
- *No contract*: nothing changes. Later letters about this contract do not ask again. If you want it after all, choose *Create contract from this
  document* in the menu *More* of a letter.

## Change of a contract

A letter about one of your [contracts](doc:contracts) says another amount or its end.

- *Take over*: the contract expects the new amount from the day on that is shown, or nothing after its end. Until then, all stays as it is.
- *No*: the contract stays as it is. Another letter that says the same does not ask again.

If the new amount was already debited, the item says so, and your answer holds for this payment, too.

## Advance payments differ from the bill

An annual bill deducts other advance payments than you have paid according to your statements. Compare it with the payments of the contract, and ask
the sender if something is missing. *Settled* removes the item; the bill still says how much differs. If you correct the bill or a payment and it
then agrees, the item goes by itself.

## Statement of a loan differs

The bank states another interest or another remaining debt of a [loan](doc:contracts#loans) than calculated. You see both, the difference
and, if it can be told, the likely cause: a payment that is missing here, or another interest rate. If you correct the rate or the payment
and it then agrees, the item goes by itself, and the interest is booked.

- *Take over what the bank says*: its interest is booked. What is still missing to its remaining debt is a correction with a line of its own
  on the account of the loan.
- *Leave it*: nothing is booked, and the calculation goes on. The document still says what differs.

If several statements of a loan differ, you are asked about the oldest first.

## Possible duplicate

A line of the statement may be a payment that is there already, and there are several it may be. The line is shown beside these payments.

- *It is this one* at a payment: the line belongs to it and is not booked once more.
- *None of these*: the line is booked as a new payment.

Until then, the line is not booked, and the balance differs from the statement.

A [settlement of a security](doc:portfolio#settlement-and-bank-account) asks the same way if several payments may be its money. Its units are booked
already. With *None of these*, it goes on waiting for the statement.

## Document not booked

The amounts do not add up to the balance of the statement, or something else is wrong. The reason is at the top. Open the document and
compare. If the file is incomplete, [replace](doc:documents) it. *Read again* reads the same file once more, which helps after an update of Scriniarius.

If the reason names texts that are in no confirmed document of the parser, nothing is wrong with the amounts, but the document looks different from those its parser
has booked so far. The reason names some of these texts, *New texts* below it has all. It may be a sale where it reads purchases, or a cancellation. An administrator compares it and [confirms it](doc:admin/documents/parsers#confirming-a-document),
or you have a parser written for it.

A statement whose account does not exist yet is not here but in the [inbox](doc:filing).

## Document read differently

An administrator has released a corrected [parser](doc:admin/documents/parsers#releasing-a-corrected-parser), and it reads other amounts, another account, other units or
another number of lines in this document than are booked. Or the document was read again, by another parser or with another file, and a payment would go that
somebody has added something to. You see the former and the new values. Compare them with the document.

- *Book again*: what only this document has brought and is read differently is taken back, and the new values are booked. Before, you are told which payments go that
  somebody has added something to, e.g. a note, an assignment or an invoice. Payments whose values stay keep all that. So does the payment of a settlement whose units or
  amounts change: it stays the same one. Lines and settlements without a payment are booked. Payments somebody has deleted and that the document still states are not: the question names them.
- *Leave as it is*: nothing changes. You are asked again when another parser is released for it, or when the document is read again.

If another document states some of the same lines, its payments stay, and a line may be booked twice at first. The question names these documents. Were they read by the same
parser, they are open items, too: book them again as well, and each line is there once.

If the administrator releases the former parser again, the item goes by itself.

## No parser

The document is a statement, a settlement of securities or a table in the format CSV, but Scriniarius does not know its form. It is filed
like any other, only no payments are booked from it. If your bank offers the transactions in the [format CAMT](doc:statements#transactions-in-the-format-camt), too, you need no
parser. Otherwise there are three answers:

- *Have a parser written*: the language model writes a parser that can read this document and others of the same form. This takes several
  minutes. You can leave the page meanwhile.
- *Have the form filled in*: the language model fills in the [form](#form-to-confirm) of this one document itself, and you confirm it. This also works with a scan. It costs something for
  each document. If such documents come again, have a parser written: it is paid for once and reads all of them.
- *Needs no parser* settles the item. If the document is read again or its file is replaced, the item comes back.

When the parser is written, you see what it reads, such as the balances and payments of an account or the amounts of a purchase. Compare it with the document. Nothing is booked
until an [administrator](doc:admin/documents/parsers) releases the parser. Then the document is read again by itself, and so are others
of the same form.

If there is no parser in the end, the item says why, and *Try again* starts once more. *Attempts of the language model* shows each attempt and what was wrong with it. The document needs a text of its own; a scan is not
enough. You can have a parser written or the form filled in at the document, too, in the menu *More*. Neither ever happens by itself.

Documents that were read before this page existed are not here. Read one again if you want to have it here.

## Form to confirm

The language model has filled in the form of a document, and nothing is booked yet. You see the form and the document. Compare each value, since a language model may misread something.

- **Something is wrong:** correct it with *Edit* and save. You can also add or remove lines, fees and taxes. The application checks the form again at once, without the
  language model, and says at the top what does not fit.
- *Confirm*: the document is booked as the form says. Reading it again does not change the form. If a parser reads the document later and its values are
  others, you are [asked](#document-read-differently).
- *Discard* removes the form, and the document is what it was before, for example one [without a parser](#no-parser).

You can also enter the beginning and the end of a statement as a month, for example *March 2031* or *3/2031*. That means its first and its last day.

*Further values of the lines* shows what else the bank states about each line, such as the IBAN of the other side and the mandate. They decide to which dossier a payment is assigned, so look whether they
belong to this line. If there are many lines, the section is folded. If the document prints a value further away, at another line, the column *Printed elsewhere* names it. That is a hint: the value
stays, and you can confirm all the same. A value of the line directly before or after may go unnoticed.

*Printed amounts that are not in the form* lists, for securities, each amount of the document that neither is in the form nor follows from it, with its line. If a tax or a fee is missing above, it is here.
Others, such as the sums of the year, are fine. This is a hint, and you can confirm all the same.

The language model is asked once, and a second time if something does not fit. Each value has to be in the document; what is not there is left out, and the page names it. A
scan has no text of its own. Its values are compared with what the language model has read from it before. That proves less, since it may have misread the same value twice, and at which line
something stands is not checked.

The form of a statement is only there if the balance before, the lines and the balance after fit together, since a language model may omit lines. Otherwise, or if the document states no balances, the item
says so, and you can have a parser written.

If the file is replaced before you have confirmed the form, the form stays, and the page says so. Compare it with the new file then, or press *Have it filled in again*. Turning pages changes nothing.

### Changing a confirmed form

The menu *More* of the document has two commands:

- *Correct the form*: the form is here once more with its values, and you can edit it. This costs nothing. What is booked stays until you confirm it again. Texts and days then change at the payments
  that are there. If amounts change, you are told before which payments are lost that somebody has added something to.
- *Take back the form*: the form is removed, and with it what only this document has brought. Before, you are told how many payments go and to which somebody has added something.

## File replaced

The document is booked by a form somebody has confirmed, and has another file now, such as a better scan or one page more. What was booked stays booked.
If the new file shows the same pages, only turned, you are not asked.

- *Leave as it is*: the form holds for the new file, too.
- *Have it filled in again*: the language model fills in a new form, which costs something again. It is here [to be confirmed](#form-to-confirm) afterwards, and until then everything stays as it is. The new
  file of a scan has to be read first.
- *Take back*: the form and what only this document has brought are removed.

If just one value is not right any more, choose [*Correct the form*](#changing-a-confirmed-form) at the document.
