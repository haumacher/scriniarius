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
- the [correspondent](doc:correspondents), that is who sent it, the persons it concerns and [tags](doc:tags),
- the [dossiers](doc:dossiers) it belongs to.

If there is no fitting correspondent, tag or dossier yet, a new one is created. The column *Filing* says how far
the document is:

| Filing | What it means |
|---|---|
| *Pending* | The document is being read, or waits for it. |
| *Filed* | The document has been read. If it is still in the inbox, no dossier was found for it, or its dossier has been deleted. |
| *Possible duplicate* | The document looks like one you already have. You decide. |
| *Failed* | The document could not be read. |

A language model can be wrong. Look over what matters, amounts and dates above all, and correct it with *Edit*.

## No dossier was found

Select the document, press *Edit*, choose one or more *Dossiers* and press *Save*. The document leaves the inbox.

## A date could not be read

The document then says *These dates could not be read. Please enter them yourself.* and names them. Enter them with
*Edit*, then close the message.

## Possible duplicates

A document looks like a duplicate if an earlier one has the same correspondent and the same reference number. If it
has no reference number, the same correspondent, date and amount count. It then waits in the inbox. *Open original*
shows the earlier document.

- **It is the same paper once more:** delete the new one with *Delete document* in the menu *More*. Make sure that you
  have not opened the original.
- **It is another one,** such as a reminder with the number of the invoice: press *Not a duplicate*. The document is
  filed and never taken for a duplicate again.

A document you have put into a dossier yourself stays there, also if it is a duplicate.

## The filing has failed

The document and its file are kept; only the description is missing. The reason is written above the document.
Choose *File again* in the menu *More* to have it read once more. If that fails as well, enter the title, the dossier and
the dates yourself with *Edit*. If it happens with every document, tell your administrator.

## Filing again

*File again* in the menu *More* of a document has it read from scratch, for example after you have created a new
dossier it fits into.

- Title, date, kind, correspondent, summary, amount and dates are written anew, **also where you have corrected
  them**. *Notes* and *Paper original* stay.
- Dossiers chosen by the filing are chosen anew. If you have put the document into a dossier yourself, it stays
  there and gets no other.
