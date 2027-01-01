---
description: The page Inbox and what happens to a new document by itself, where the documents just added were filed, possible duplicates, a failed filing, and filing again.
order: 20
---

# Filing

The page *Inbox* shows the documents that are in no dossier. The number beside *Inbox* in the navigation says how
many there are. At best it is empty and says *Everything is filed.*: a document stays here only until it is filed.

## What is being read

Only one document is read at a time, the one waiting longest first. A line above the *Inbox* says which one it is and how
many wait. If there is no such line, everything is read. You need not keep Scriniarius open for it.

- *Halt* lets no further document begin, for all users. The one being read is finished. *Resume* goes on with those waiting.
- **If the language model does not answer,** a message in the same place says so. The documents wait. Scriniarius tries again by
  itself from time to time, *Resume* tries it at once. If this lasts, tell your administrator. Until then you
  [find the documents by their text](doc:documents#what-is-found-of-a-new-document).
- **If you are an administrator,** you also see the reason there. *Set up language model* leads to the page *Secrets* of the
  administration, where you enter the key. Then press *Resume* in the inbox.

## What happens by itself

A language model reads each new document. From what is written there it takes

- the [title](#the-title), the date (the first day of the month if the document states only that), the kind and a short summary,
- the *Subject*, what the document is about in a few words, and the *Period* it covers,
- the amount, the [numbers](doc:documents#the-numbers-of-a-document) and the [dates](doc:dates), such as when a payment is due,
- the [values](doc:documents#the-values-of-a-document) that belong to its kind, such as the balance of a statement,
- the [correspondent](doc:correspondents), that is who sent it, the [recipient](doc:documents#the-recipient-and-the-persons), the
  persons it concerns and [tags](doc:tags).

The amount is what is to be paid or was paid. A balance, a sum insured or costs already deducted are no amount, but may be among the values.

The kind is one of those the administrators [keep](doc:admin/documents/kinds), chosen by the explanation of each: an invoice, a
contract, an official notice. If none fits, the document has no kind. Its icon is that of its kind.

The date of a document is the day it was issued. If the document does not state it, the filing takes another date from the text that
tells what time the document belongs to, such as the day of an event or the start of a period. If there is none either, the day
something is due becomes the date, for example of a notice of a direct debit. The day to cancel by and the day of expiry do not. If
nothing fits, the document stays without a date.

The text of a PDF file that contains text, such as a bill sent by e-mail, is taken from the file exactly as it is, and it is all the
language model gets. Pictures do not count then, not even a page that is nothing but a picture, such as a back with small print. The
text of a scan or a photo is what the language model reads there.

If there is no fitting correspondent or tag yet, a new one is created. Then the document goes into every
[dossier](doc:dossiers) with a [mark](doc:dossiers#marks) that fits, such as the number of a meter or a contract. Dossiers
are never created by themselves. The column *Filing* says how far the document is, on a phone the right side of its entry in the
inbox:

| Filing | What it means |
|---|---|
| *Pending* | The document waits to be read. |
| *Being read* | The document is being read now. |
| *Filed* | The document is in a dossier. |
| *No dossier found* | No dossier has a mark that fits. |
| *Possible duplicate* | The document looks like one you already have. You decide. |
| *Failed* | The document could not be read. |

[A file that cannot be read](doc:adding#other-files) never waits: in a dossier it is *Filed*, in the inbox it says *No dossier found* until you
assign it.

A language model can be wrong. Look over what matters, amounts and dates above all, and correct it with *Edit*.

[Statements of a bank](doc:statements) Scriniarius knows are read without the language model. They go into the dossier of their account by
themselves and have no summary. The first statement of an account waits here for *New dossier*.

### The title

The documents of a series are called alike, for example `Invoice Web hosting 08/2026 – Example Hosting Ltd.` The kind of the document says
how: its [title pattern](doc:admin/documents/kinds#the-title-pattern) puts the kind, the subject, the period and the correspondent
together. If the kind has no pattern, or the document no subject the pattern asks for, the language model gives the title.
A statement Scriniarius knows is named by its time, such as `Account statement January 2031`.

- **The subject** is the same for all documents of a series, such as *Electricity*, or *Life insurance 12345* for one certain contract. The
  language model sees the subjects of the earlier documents of the correspondent for this. Of a purchase, the subject is what you have bought.
- **The title follows.** If you correct the subject, the period, the kind or the correspondent, or somebody changes the pattern, the title
  changes, too.
- **A title of your own stays.** Press *Edit* and write it into the field *Title*, or rename the file in the [file manager](doc:file-manager).
  To get the other one back, empty the field: it shows the title the document has then.
- **Until it is read,** a document has the title it was added with, such as the name of its file.

### Values of an electronic invoice

An [electronic invoice](doc:adding#electronic-invoices) contains its values as data, so they need not be read from the pages. Date,
amount, currency, due date, way of payment, discount, sender, recipient, invoice number and customer number come from there. What the data does not say, and
everything else, such as title, summary and tags, comes from the language model.

- The field *Electronic invoice* of the document names the values that come from the data. A value you change is no longer named there.
  The recipient is never named there.
- The amount is what is still to be paid. If the invoice is paid already, it is the total with taxes.
- The amount of a credit note is not negative. That you get the money is said by the document, not by the amount.
- To take the values of an invoice you added earlier from its data, choose [*Read again*](doc:filing#reading-again).

## Where the new documents are

A filed document leaves the inbox. To see where it went, press *Just added* above the documents. The list then also has the documents
added today or yesterday that are filed already, with their dossiers. The one added last is at the top.

- It does not matter how a document was added, or by whom.
- What waits in the inbox stays in the list, however old it is. A document that is filed while you look at the list stays, too.
- The number beside *Inbox* still counts only what is not filed.
- Press *Just added* once more to see the inbox alone. Your choice is remembered.

## No dossier was found

As long as an area has no dossier at all, nothing can be filed by itself. A note above the *Inbox* says so until you create the first one.

If more documents of this kind will come, create a dossier for them: select the document and press *New dossier*.

1. Enter a *Name*. With *Part of* you choose the dossier the new one is part of.
2. The table shows the numbers the document states, such as a customer number or a contract number, and its correspondent.
   *Documents* says how many documents have it. Tick everything the dossier is to know its documents by; one of them
   is enough then. A number of an invoice has only this one document, a customer number may have too many.
3. If others may write the number as well, your bank for example, tick *Only from the same correspondent*.
4. Press *Create*. All documents of the inbox that fit go into the dossier, and so does every later one.

## Assigning to a dossier you have

If the dossier is there already, press *Assign to a dossier* at the document and choose the dossier. Or drag the document onto
the dossier on the page [*Dossiers*](doc:dossiers#dragging-documents).

- **To let the dossier know such documents by itself in future,** tick one or more numbers or the correspondent. They become
  [marks](doc:dossiers#marks) of the dossier, and the documents of the inbox that fit come along at once. Without a tick, only
  this one document is assigned.
- **If the document is in a dossier already,** it stays there, too. If it is to move, tick *Take it out there*.

To assign several documents, select them all, see [Several documents at once](doc:documents#several-documents-at-once).

A document you have assigned yourself stays in all its dossiers, also if you choose *File again* later.

## A date could not be read

The document then says *These dates could not be read. Please enter them yourself.* and names them. Enter them with
*Edit*, then close the message. If the date of the document itself is among them, the day something is due may stand in its place
until then.

## Possible duplicates

A document looks like a duplicate if an earlier one in the same dossier has the same date and the same amount. Without a
date or an amount it is never taken for one. It then waits in the inbox. *Open original*
shows the earlier document.

- **It is the same paper once more:** delete the new one with *Delete document* in the menu *More*. Make sure that you
  have not opened the original.
- **It is another one,** such as two bills of the same day over the same amount: press *Not a duplicate*. The document is
  filed and never taken for a duplicate again.

A document you have put into a dossier yourself stays there, also if it is a duplicate.

## The filing has failed

The document and its file are kept; only the description is missing. The reason is written above the document.
Choose *Read again* in the menu *More* to have it read once more. If that fails as well, enter the title, the dossier and
the dates yourself with *Edit*. The search [finds the document by its text](doc:documents#what-is-found-of-a-new-document) in any case, if
the text is in the file or can be recognized.

## Filing again

*File again* in the menu *More* of a document compares it with the marks of the dossiers once more, for example after you
have changed them. *File all again* in the menu *More* above the documents does so for all documents of the inbox or
of the selected dossier, without those of its sub-dossiers. The documents are not read again, and nothing you
have corrected changes. In the inbox, the filed documents that *Just added* lists are left out.

Dossiers chosen by the filing are chosen anew: a document that fits none any more goes to the inbox. If you have put the
document into a dossier yourself, it stays there and gets no other.

This also works with a [file that cannot be read](doc:adding#other-files): enter the correspondent, and it goes into the dossier that asks for
that one only.

## Reading again

*Read again* in the menu *More* of a document has its file read from scratch and then files it. Title, date, kind,
correspondent, subject, period, recipient, summary, amount, dates and values are written anew, **also where you have corrected them**. If no kind fits,
the document has none afterwards. Only if no date is found, the one that is there stays. *Notes* and *Paper original* stay.

Payments of a document of a bank that somebody has deleted are booked again with *Read again*. That is the only way: they stay deleted when Scriniarius reads the document by itself, when you
replace its file, save it again, or add pages. If you split the document, that holds for the one that keeps the first pages. The others are new and are booked completely. A payment
counts as the deleted one as long as the document states the same amount on the same account, or the same security with the same units and amounts. In another file, the day has to be the same, too:
it stays deleted in a better scan, and the same rent in the statement of the next month is booked. If the file is the same one and is read differently now, lines that are new beside a deleted payment are
not booked by themselves. The document is an [open item](doc:open-items#document-read-differently) then.

You can also have [several documents](doc:documents#several-documents-at-once) read again at once, for example to give older ones the titles
of their series.

The text is taken anew, too. Of a PDF file added earlier, you get the exact text that way, if the file contains text.
