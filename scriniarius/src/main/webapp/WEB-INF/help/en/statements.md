---
description: Statements and exports of a bank - what is read, the first statement of an account, a missing statement, the same thing twice, transfers between own accounts, deleting and moving statements.
order: 46
---

# Statements of a bank

Add the statements of your bank like any other document. What they say appears as payments on the [account](doc:accounts), without
any typing.

## What is read

- Account statements as PDF files, as the bank provides them. A scanned statement is not booked.
- Transactions you exported at the bank in the format CAMT, see [Transactions in the format CAMT](#transactions-in-the-format-camt). This works
  with every bank that offers it, the German Sparkassen for example.
- Transactions you exported at ING or at PayPal as a CSV file.
- Settlements of securities. See [Portfolio](doc:portfolio).
- The yearly statement of the fees of an account. It goes into the dossier of the account, and nothing is booked: the fees are on the
  statements already.

Scriniarius does not know every bank yet. A statement it does not know is read by the language model like any other document, and its
payments are not booked. You find it in the [open items](doc:open-items#no-parser) then, where you can have a
parser written for it: afterwards Scriniarius knows the statements of this bank. For a single document or a scan, you can have the
[form filled in](doc:open-items#form-to-confirm) instead. Or you export the transactions there in the format CAMT.

For statements it knows, Scriniarius needs no language model. It checks whether the amounts fit the balances of the statement. If they do
not, nothing is booked. The document and the [open items](doc:open-items#document-not-booked) say why.

What was read is shown at the document under *Stated by the bank*, whether it is booked or not: open *Lines of the statement*, and you see each line
with its day, the other side, the purpose and the amount. *Payment* leads to the payment it is booked in, and is empty as long as it is in none. Compare it
with the file if something is wrong. The lines cannot be changed, since they are what the bank states.

## Transactions in the format CAMT

CAMT is a format for transactions that is the same for all banks. Scriniarius reads it without knowing the bank.

1. In the online banking, open the transactions of the account, choose the time and export them. If the bank offers several formats, take one that
   is called CAMT and gives an XML or a ZIP file, *CAMT V8* or *CAMT.052* for example. *CSV-CAMT* and *MT940* are other formats, which
   Scriniarius does not read.
2. Add the file as it is. There is no need to unpack a ZIP file.

- Pending transactions are not booked. They come with a later export.
- The time may overlap with another export or with statements in PDF: what is booked already is not booked again.
- Export each account by itself. A file with several accounts is not booked.
- There is no preview of these files. You see what they say in the payments of the account.

## The first statement of an account

The first statement waits in the [inbox](doc:filing), since no account has its IBAN yet.

1. Select the statement and press *New dossier*. Name, account, currency and IBAN are filled in.
2. Correct the name if you like, and press *Create*.

The payments are booked then from the lines the document shows, and the dossier begins with the *Opening balance*. All statements of the same account that wait in the inbox
come along. Every later one finds its account by itself.

If you have a dossier with an account already, assign the statement to it. If the account has no IBAN yet, the dialog offers to enter the
one of the statement. You find it in the dossier, too: *Edit dossier* in the menu *More*.

A file of PayPal names no account. It belongs to the account of the dossier it is in. Tick the correspondent as a mark in *New dossier*,
and the next one goes there as well.

An older statement may come later: the opening balance moves back then, and the balance of today stays.

## A statement is missing

If March follows January, the list of the payments shows a red line *Statement missing* with the missing days and the amount by which the
balance changed in that time. Add the statement, and the line disappears.

*Differs from the statement* means: no day is missing, but the payments do not add up to the balance of the statement. Often a payment was
entered by hand that is not on the statement.

These lines and the opening balance are calculated. They cannot be assigned, dragged or deleted.

## The same thing twice

Add everything you have. A payment that is on the statement and in an export is booked once, and one you entered by hand is recognized. If there
are several it may be, Scriniarius asks you in the [open items](doc:open-items#possible-duplicate). The
payment shows all documents it is in with *Stated in*.

You can change the date, the payee and the purpose of a payment. Its amount is that of the statement and stays. Below, you see what the bank
states, unchanged.

## Transfers between your own accounts

If you transfer money from the current account to the savings account, the amount is on the statements of both. If one of the
statements names the IBAN of the other account, they become one payment by themselves. Otherwise these are two open payments at first. Assign one
of them to the other account, and they become one.

## Deleting a statement

The payments that are only on this statement are deleted as well. You see before how many these are. What is in another document, too, or was
entered by hand stays. If you [restore](doc:documents#restoring) the statement, it is booked again, but the accounts you had assigned its payments to are lost.

In the [file manager](doc:file-manager), a booked statement cannot be deleted, since it cannot ask you.

## Moving a statement to another area

Its payments are deleted here and booked again in the other [area](doc:areas), once an account there has its IBAN. Their assignments are lost.
The dialog says how many payments this concerns.
