---
description: Scanning and uploading documents, Word, Excel and text files, electronic invoices, any other file, the date in the file name, a stack as one document or each sheet as its own, adding a page, and adding into a dossier.
order: 10
---

# Adding documents

You add documents on the pages *Inbox* and *Dossiers*. Each new document is read and
[filed](doc:filing) by itself while you go on working. *Just added* in the inbox
shows [into which dossiers the new documents went](doc:filing#where-the-new-documents-are).

## The first document

As long as an [area](doc:areas) has no documents, the *Inbox* says how to begin and offers the ways as buttons:

- *Scan*, if a [scanner](doc:scanners) is set up. You choose the scanner, and it starts.
- *Upload*, for files on this device.
- *Connect phone*, to send scans from the phone, see [Connecting ScanMe](doc:scanme).

With the first document, however it arrives, the list of the documents takes this place.

**If no language model is set up,** the inbox says so there. Documents are kept then, but neither described nor filed. If you are an
administrator, *Set up language model* leads to the page *Secrets* of the administration, where you enter the key. Otherwise ask your
administrator. Documents added before are read once the key is there.

## Uploading

Press *Upload* and choose one or more files. Each file becomes a document. These files are read:

- PDF files and pictures (JPEG, PNG, GIF, TIFF, WebP, HEIC, BMP)
- files of Word, Excel and PowerPoint: `.docx`, `.xlsx`, `.pptx`
- files of LibreOffice: `.odt`, `.ods`, `.odp`
- text files: `.txt`
- electronic invoices (XRechnung): `.xml`

You can add [any other file](#other-files), too. Not accepted are empty files and what programs create only for a while: files with the
ending `.tmp`, `.part` or `.crdownload`, and those whose name begins with a dot or `~`.

A file that is already there is not added a second time. A message names the document that has it.

### Other files

A drawing, a ZIP file, a video, the file of a tax program: what belongs to a matter can go into its dossier. Scriniarius cannot read
such a file and keeps it unchanged.

- The title is the file name. You enter the date, the correspondent, tags and everything else yourself with *Edit*. The search finds the
  document by these.
- In a dossier, it is filed at once. In the inbox, it waits for you: press *Assign to a dossier*.
- There is no preview. *Download* gives you the file.
- The language model gets nothing of the file, not even its name.

A file that is not what its name says is kept in the same way, for example a `.pdf` that is no PDF file.

### A date in the file name

If the name of a file begins with a date like `2026-12-24`, that becomes the date of the document, and the rest becomes the title:
`2026-12-24 Site plan.dwg` becomes *Site plan* of 24 December 2026. This holds for every file. If a document that is read states
another date, that one counts.

### Office and text files

A PDF file is made of an office or text file before it is read. You see that in the *Preview*, and the search finds it like
any other document. The original is kept unchanged, see [The original file](doc:documents#the-original-file).

- Macros are not run, and pictures and tables that are only linked in the file are missing in the PDF file.
- If no PDF file can be made, the document says why. A file with a password, for example, has to be saved without it and added
  again.
- If a message in the inbox says that office and text files wait, LibreOffice is missing on the server or does not work at the moment.
  The files are stored. If this lasts, ask your administrator.

### Electronic invoices

An electronic invoice brings its values along as data. Date, amount, due date, sender, invoice number and customer number are
taken from there, see [Values of an electronic invoice](doc:filing#values-of-an-electronic-invoice).

- **ZUGFeRD and Factur-X** are PDF files that contain the data. Add them like any other PDF file.
- **An XRechnung** is a file with the ending `.xml`, which nobody can read as it is. A readable PDF file is made of it, with the
  items, the taxes and the payment details. The XML file is kept unchanged, see
  [The original file](doc:documents#the-original-file). It is the invoice, the PDF file is only a view of it.
- An XML file with the [transactions of an account](doc:statements#transactions-in-the-format-camt) is booked. [Other](#other-files) XML files are kept, but not read. If an electronic invoice is damaged, the document says so; ask the sender for it again.

## Scanning

Put the paper into the scanner and press *Scan*. All that is scanned in one go becomes **one** document. If the
scanner takes the paper from its feeder, that is the whole stack.

If there are several scanners, press *Scan with …* and double-click the one you want: it scans at once. *Scan* uses
the same one from then on, without asking. How a scanner gets into the list is described in
[Scanners](doc:scanners).

### Several papers in one go

For piles of separate papers of one sheet each, such as receipts, set up a scanner of its own:
[duplicate](doc:scanners#other-settings-for-the-same-scanner) yours and switch on *Each sheet is a document*. Pick
it with *Scan with …*, and each sheet becomes a document of its own. For a single pile, you can also scan it as one
document and separate it with [Editing pages](doc:documents#editing-pages).

## Adding a page

Is a page missing from a document? Put it into the scanner, select the document and press *Add page*. The page is
added at the end, and the document is read again. It does not matter whether the document was scanned or uploaded;
a picture becomes a PDF file with it. To use another scanner for it, choose *Add page with …* in the menu *More*.

If the pages are in the wrong order or upside down, or if several papers ended up in one document, see
[Editing pages](doc:documents#editing-pages).

## Straight into a dossier

If a dossier is selected on the page *Dossiers*, everything you scan or upload goes into that dossier. It is read
and described there too, but stays where you put it: the filing adds no further dossier.

On the page *Inbox*, the filing looks for a dossier with a [mark](doc:dossiers#marks) that fits.

## Other ways

- With the phone, or a scanner beside another computer: [the app ScanMe](doc:scanme).
- By copying files on your computer: [the file manager](doc:file-manager).
- At the press of a button on the scanner: ask your administrator. The scans then arrive in the inbox by themselves.
- By moving an e-mail into a folder of your mailbox: ask your administrator. The attachments
  of the mail, such as an invoice, then arrive in the inbox by themselves.
