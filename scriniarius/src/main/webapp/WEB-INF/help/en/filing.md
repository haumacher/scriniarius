---
description: The page Inbox and what happens to a new document by itself, possible duplicates, a failed filing, and filing again.
order: 20
---

# Filing

The page *Inbox* shows the documents that are in no dossier. The number beside *Inbox* in the navigation says how
many there are. At best it is empty: a document stays here only until it is filed.

## What happens by itself

A language model reads each new document. From what is written there it takes

- the title, the date, the kind and a short summary,
- the amount, the reference number and the [dates](doc:dates), such as when a payment is due,
- the [correspondent](doc:correspondents), that is who sent it, the persons it concerns and [tags](doc:tags).

If there is no fitting correspondent or tag yet, a new one is created. Then the document goes into every
[dossier](doc:dossiers) with a [mark](doc:dossiers#marks) that fits, such as the number of a meter or a contract. Dossiers
are never created by themselves. The column *Filing* says how far the document is:

| Filing | What it means |
|---|---|
| *Pending* | The document is being read, or waits for it. |
| *Filed* | The document has been read and is in a dossier. |
| *No dossier found* | The document has been read, but no dossier has a mark that fits. |
| *Possible duplicate* | The document looks like one you already have. You decide. |
| *Failed* | The document could not be read. |

A language model can be wrong. Look over what matters, amounts and dates above all, and correct it with *Edit*.

## No dossier was found

If more documents of this kind will come, create a dossier for them: select the document and press *New dossier*.

1. Enter a *Name*. With *Part of* you choose the dossier the new one is part of.
2. The table shows the numbers the document states, such as a customer number or a contract number, and its correspondent.
   *Documents* says how many documents have it. Choose what all documents of the dossier have in common. A number of an
   invoice has only this one document, a customer number may have too many.
3. If others may write the number as well, your bank for example, tick *Only from the same correspondent*.
4. Press *Create*. All documents of the inbox that fit go into the dossier, and so does every later one.

A single document you put into a dossier by hand: press *Edit*, choose one or more *Dossiers* and press *Save*.

## A date could not be read

The document then says *These dates could not be read. Please enter them yourself.* and names them. Enter them with
*Edit*, then close the message.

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
the dates yourself with *Edit*. If it happens with every document, tell your administrator.

## Filing again

*File again* in the menu *More* of a document compares it with the marks of the dossiers once more, for example after you
have changed them. *File all again* in the menu *More* above the documents does so for all documents shown. The documents
are not read again, and nothing you have corrected changes.

Dossiers chosen by the filing are chosen anew: a document that fits none any more goes to the inbox. If you have put the
document into a dossier yourself, it stays there and gets no other.

## Reading again

*Read again* in the menu *More* of a document has its file read from scratch and then files it. Title, date, kind,
correspondent, summary, amount and dates are written anew, **also where you have corrected them**. *Notes* and *Paper
original* stay.
