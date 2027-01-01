---
description: The page Search - finding documents by what they say, correcting their data, downloading the file, editing its pages, deleting a document and restoring it, and doing the same with several documents at once.
order: 30
---

# Search

The page *Search* finds documents by what is written in them, not only by their title. It searches the
[area](doc:areas) you are in.

## Searching

Type a few words, for example `heating oil 2025`. The hits appear while you type, the best first.

- A document need not contain all the words.
- For words exactly in this order, put them in double quotes: `"notice of cancellation"`.
- If your administrator has set it up, the search also finds documents that say the same in other words.
- At most 200 hits are shown. If there are more, a line says so: add another word.
- The filter in the head of a column narrows the hits down, for example to invoices. On a phone, the hits are a list without
  columns; the field *Search* above it narrows them down to those with a word in the title, the correspondent or the date.

A document you have just added or changed is found a few seconds later.

### What is found of a new document

- **A PDF file with text,** such as a bill sent by e-mail, is found by every word in it at once, also before it is read
  and also if no language model answers.
- **A scan or a photo** is a picture. It is found by its text once the language model has read it. If that does not answer, or reading
  the document has failed, Scriniarius recognizes the text itself, if your administrator has set it up. This takes a few seconds a
  page and is less exact: a word may be missing or misspelled.

- **[Any other file](doc:adding#other-files)** is found by its title and by what you enter, not by its contents.

Until the document is read, this text is only for the search. The title, the date, the amount and the dossier come from the language model or from you.

## Looking at a document and correcting it

Select a document. You see what is known about it and the *Preview* of its file. This is the same on all pages with
documents.

Press *Edit* to change something, then *Save*. Under *More* there is room for your own *Notes* and for the place where
you keep the *Paper original*.

To get the file onto your computer, for example to send it by e-mail, press *Download*. It gets the same name as in the
[file manager](doc:file-manager#the-names-of-the-files).

If Scriniarius [cannot read](doc:adding#other-files) the file, there is no preview, only *Download*. *Read again*, *Edit pages* and *Add
page* are not possible then.

To replace the file, press *Edit* and choose another one under *More* in the field *File*. The title, the dossiers and everything you have entered
stay. If the new file cannot be read, the summary and the text of the old one are removed. If only the old one could not be read, the new
one is read like a new document. What is booked from the old file goes. Only if the new one is a document of a bank, too, and a payment would go that somebody has added
something to, it [asks](doc:open-items#document-read-differently) first.

A [statement of a bank](doc:statements) shows at the top what is *Stated by the bank*: the days it covers, the balances, the account and how many of its
lines are booked. If it is not booked, the reason is there. Below, you see [what was read](doc:statements#what-is-read): the lines of a statement, or
a [settlement](doc:portfolio#what-a-settlement-says) with its charges.

## From a document to its correspondent, its tags and its dossiers

In a document, the correspondent, the tags and the dossiers are links. Click one, and you see the correspondent with all its
documents, all documents with the tag, or the dossier. *Duplicate of* takes you to the other document, in its dossier or in the
inbox. *Paid by* is there when the document is the [invoice of a payment](doc:accounts#the-invoice), and leads to the payment.

The names in the lists of documents are links, too. To select a document there, click beside them, for example on its title.

If you have changed something and not saved it yet, you are asked first. *Cancel* takes you back to your changes.

## The original file

If a document was made of an office or text file, such as a Word file, or of an electronic invoice in XML, the preview and *Download* show the PDF file that was made of it. The
file as you added it is kept unchanged: choose *Download original file* in the menu *More* of the document.

To replace it, press *Edit* and choose another file under *More* in the field *Original file*. A new PDF file is made of it, and the
document is read again. *Edit pages* changes the PDF file only.

## The recipient and the persons

*Recipient* is the name the document is addressed to, as it is written there, for example `Erika Example` or the name of a company. Of
an invoice, it is the one it is made out to. The field stays away if the document names nobody, such as a till receipt. If the name was
read wrongly, correct it with *Edit*.

*Persons* are the people the document concerns. They are chosen from the persons your administrator has entered. If the recipient is
one of them, the filing chooses them, too, also if the document writes the name in another way. Somebody who is not entered is only
in the field *Recipient*, and no person is created for them.

To have a recipient appear among the persons, ask your administrator to enter them as a person: *New person* on the page
*People* of the administration, without *Allow login* if they are not to use Scriniarius. Then choose [*Read again*](doc:filing#reading-again) for their documents.

In the lists of documents, you can show the recipient as a column: choose it under *Columns* above the list.

## The numbers of a document

*Numbers* lists the numbers the sender uses in the document, with what they are called there: of the customer, a contract, a
meter, the invoice. They are read with the document. *New dossier* and *Assign to a dossier* offer them as
[marks](doc:dossiers#marks) by which a dossier knows its documents.

If a number is missing or was read wrongly, enter it with *Edit*. The filing finds a document by the numbers in this list as well
as by its text.

## What is stated about the payment

Beside the amount, an invoice has its *Invoice number* and *Payment by*, if the document states them, and for a discount the percentage and its last day.
*Invoice total* is the whole total if it differs from the amount, e.g. of an annual bill before the advance payments are deducted. By the
*Invoice number*, or by the mandate ID and *Due* of an announced debit, the invoice finds [its payment](doc:accounts#the-invoice) in the same dossier. If you correct them with *Edit*, it is looked for again.

*Credit* says that the amount is not to be paid but comes back to you.

## What is stated about a contract

If a letter says what is to be paid again and again, it stands under *Contract*: the *Number of the contract*, the *Regular amount* and its
*Interval*, from when on it holds, and the end of the contract. If something was read wrongly or is missing, enter it with *Edit*. By this, you are asked for
a [new contract](doc:open-items#new-contract) or a [change of one](doc:open-items#change-of-a-contract).

## The values of a document

*Values* below the dates lists what the document states besides its amount, such as the contract value and the surrender value of an
insurance statement. Which values there are depends on its kind; the administrators
[keep](doc:admin/documents/kinds#the-values) them. The table stays away if the document has none.

If a value is missing or was read wrongly, press *Edit*:

- **Correct:** press *Detail* at the beginning of its row, enter the number and its unit, the date or the text, whichever belongs to it, and
  press *OK*.
- **Add:** press *Add*, choose the *Name* in the new row and go on with *Detail*. Without a kind, there is no name to choose.
- **Remove:** press *Delete* at the end of its row.

*Save* saves the values with the document.

If you change the kind yourself, the values stay as they are until the document is [read again](doc:filing#reading-again).

## Editing pages

*Edit pages* in the menu *More* of the document shows small pictures of all its pages. Under each page there are buttons:

- *Move earlier* and *Move later* change the order.
- *Rotate* turns the page clockwise by a quarter.
- *New document from here* makes a document of its own of this page and those that follow. Press it again to undo that.
- *Delete* removes the page. At least one page has to stay in each document.

Nothing is changed before you press *Save*. If you have deleted pages, you are asked first: the file as it was before is
**not kept**.

After rotating, moving and deleting, the data of the document stay as they are. To have it read again, choose *Read again*.
If you have made several documents of one, the first part stays the document it was. The others are new documents in the
same dossiers, and all of them are read again.

A picture counts as a document with one page. When you save a change, it becomes a PDF file.

The command is not available while the document is being read or its data are being edited. The pages of a PDF file that is
digitally signed, protected by a password or damaged cannot be changed; a message says so.

## Several documents at once

On the pages *Inbox*, *Dossiers* and *Search* you can select several documents and handle them together:

- Tick the documents, or click them while holding *Ctrl*. A click while holding *Shift* selects all from the last one to this one.
- The box in the head of the list, or *Ctrl+A*, selects everything the list shows. So filter first, then select all.

The number of the selected documents and the commands for them are beside the list, on the page *Dossiers* above it:

- *Assign to a dossier* puts them into a dossier. They stay in their other dossiers unless you tick *Take them out of their
  dossiers up to now*. The dossier learns no [marks](doc:dossiers#marks) here; do that with one document.
- *Tags* adds [tags](doc:tags) to all of them, or removes tags. Their other tags stay.
- *Export as ZIP* gives you one file with the files of all of them.
- *Read again* in the menu *More* has their files [read from scratch](doc:filing#reading-again). You are asked before: the titles and data are
  replaced, also what you have entered yourself. Files the application cannot read and documents that are still to be read are left out.
- *Move to another area* and *Delete documents* are in the menu *More*, too. Before deleting, you are asked and see the number.
  You can [restore](#restoring) them, all at once.

**Only what the list shows is handled.** If a filter hides a selected document, it stays as it is and is not counted.

If something is not possible for some of the documents, you see before for how many and why, for example because the other area
has the file already. The others are handled.

On a phone, you select one document at a time.

## Moving and deleting

Both commands are in the menu *More* of the document.

- *Move to another area* takes it to another [area](doc:areas). The command is there if you have access to several areas.
- *Delete document* deletes the document and its file, in all dossiers. This happens **at once, without a question**, but you can
  [restore](#restoring) it. Only for a statement whose payments are booked, you are [asked](doc:statements#deleting-a-statement). To take a document out of one dossier only, remove that dossier with *Edit*.

## Restoring

Choose *Deleted documents* in the menu *More* above the documents, on the page *Inbox*, *Dossiers*, *Search* or *Dates*. You see the deleted
documents of the area, the last one first, and who deleted them and when. It does not matter where a document was deleted: here, in
the [file manager](doc:file-manager) or by [Albert](doc:albert). Everybody who has access to the area sees them.

Select a document and press *Restore*. It comes back with its file, its dossiers, its correspondent and its tags. The payments of an invoice find it again.

- **You have 90 days.** After that, a deleted document disappears from the list within a week and is gone for good. Your
  administrator can set another period.
- **What was deleted in one step comes back in one step.** The list says so, for example *With 11 others*.
- A dossier, a correspondent, a kind or a tag that has been deleted meanwhile is missing, and so is a value its kind does not have any more. A document without any dossier is in the inbox.
- A document that was waiting to be read when it was deleted waits again.
- If somebody has added the same file again meanwhile, you see the title of that document and cannot restore the old one.
- If something else was changed in the same step, for example by a script, the document cannot be restored here. Whoever did it can
  undo the whole step in the user menu, *My latest changes*.

Documents deleted before this list existed are not in it. Deleting frees space only when the document is gone for good. If an area is deleted, its deleted documents cannot be restored any more.
