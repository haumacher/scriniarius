# Scriniarius

Scriniarius is a document management system: it keeps invoices, contracts, insurance policies, tax
documents, payslips, letters.

You scan a paper or upload a file, and the application does the filing. It reads the document, gives
it a title, recognizes who sent it, what it is about, the amount and the dates that matter, and puts
it into the right dossier: a dossier knows its documents by a mark you choose once, such as the number of
a contract.

## What you can do with it

- **Scan and upload.** One page, a whole stack from a document feeder as one document, or a pile of
  separate papers in one go.
- **Keep office files, too.** Files of Word, Excel, PowerPoint and LibreOffice and text files are read and found like
  scans, and the original stays as it is.
- **Keep any other file.** A drawing, a ZIP file or a video is stored unchanged and goes into the dossier it belongs to.
- **Take electronic invoices at their word.** The values of a ZUGFeRD or Factur-X PDF and of an XRechnung come from the data
  in it, and an XRechnung gets a PDF file you can read.
- **Put pages right.** Turn, move or delete the pages of a document, or make several documents of one.
- **Find things again.** The search looks at what a document says, not only at its title: by words and,
  with the language model for the search installed, by meaning. A PDF file with text is found before a language model has
  read it, or without one.
- **Ask the assistant.** The button in the corner of every page opens it. It knows what you have open:
  select a contract and ask when you can cancel it.
- **Not file a paper twice.** What looks like a duplicate waits in the inbox until you delete it or say that it
  is none.
- **Keep matters together.** Dossiers such as "Contracts / Electricity" or "Taxes / 2026" collect what
  belongs together. A document can be in several of them.
- **Know what it has cost.** Give a dossier an account and enter payments: 80 € from the current account for the
  repairs of the house, linked with the invoice. One payment can be split over several dossiers.
  A dossier shows what everything below it has cost in each year, each payment counted once, and a click on a number shows the payments behind it.
  What bank accounts, loans and securities have at the end of a year stands separately and is never added to the expenses.
- **Know what is to be paid again and again.** A contract is a dossier with partner, number, amount and interval. It collects its payments and
  documents by itself, shows what is expected next, also among the dates, and which payment the statements of the bank lack.
  A payment for several contracts is split by itself if the amounts add up. If a contract is paid with another amount, you are asked once. A letter
  proposes a new contract, a new amount or the end of one, and the advance payments an annual bill deducts are compared with what was paid.
  A loan is a contract with a remaining debt: its account shows what you still owe, and the interest is calculated until the yearly statement of
  the bank is there.
- **Let the statements of your bank book themselves.** Payments come from the transactions any bank exports in the format CAMT (XML or ZIP),
  and from account statements (PDF) and exports (CSV) of the banks it knows, each once, and a missing statement is pointed out. The document
  shows every line that was read and the payment it became. What needs a decision is listed in one place, with the answers beside it. Say
  once that payments to a shop, or debits with a mandate, always belong to an account, and the next ones are assigned by themselves.
- **Know which securities you hold.** A portfolio is a dossier with the number of the bank, and each security a dossier below it. Settlements book
  purchases, sales and income by themselves and find the debit on the bank account, whichever comes first. If a yearly statement shows other
  units than are booked, the missing settlement is pointed out. The gain and the return of each year, the purchases your units come from and
  what each sale has brought are calculated from these documents. Nothing is estimated: a year without a price for its end is empty and says so.
- **Handle many at once.** Select several documents to assign them to a dossier, to tag, move, export or delete them, or to have them
  read again.
- **Get a deleted document back.** Whoever has access to the area sees its deleted documents and restores them with
  their files, dossiers and tags.
- **See which invoices are paid.** A payment finds its invoice by the number, in the dossier it belongs to, and a letter that announces a debit by the
  mandate and the day. Discounts and part payments are taken into account, and the document says what is still open.
- **Not miss a date.** Payments due, notice periods and expiring documents are listed in one place.
- **Keep things apart.** The archive consists of areas, one for the family and one for the company, say.
  An area is open to everyone or to its members only.
- **Hand things over.** Export a dossier as a ZIP file, for the tax adviser for example.

The user interface is available in English and German and works on a phone.

Scriniarius is built with [TopLogic](https://github.com/top-logic/tl-engine).

## Installing

On Debian 13 or Ubuntu 24.04, Scriniarius installs as the package `scriniarius`, which runs it in the
distribution's Tomcat 10 at `http://<host>:8080/scriniarius/view/`. The settings are in
`/etc/scriniarius/context.xml`, the documents and the database in `/var/lib/scriniarius`.
[doc/debian.md](doc/debian.md) describes installing, configuring, upgrading, the reverse proxy and
how to build the package.

## Forgotten passwords and signing in with an e-mail code

*Forgot password?* on the login page sends a code to the e-mail address of the account, with which the user sets a new
password. *Sign in with e-mail code* signs the user in with such a code and leaves the password as it is; it takes the
user name or the e-mail address. Both ask for the second factor, if the account has one. They are there as soon as the application can send mail, see
[doc/debian.md](doc/debian.md#mail-forgotten-passwords-and-e-mail-codes).

## Signing in with a passkey

With a passkey you sign in with the fingerprint, face or PIN of your device, with a password manager or with a
security key instead of your user name and password. Create it in your settings, *Security - Add passkey*, and
choose *Sign in with passkey* on the login page from then on. You can have several passkeys, rename and delete
them; only you and the administrators see them. Your password keeps working.

Passkeys need HTTPS and the public address of the application, see
[doc/debian.md](doc/debian.md#passkeys).

## Staying signed in

*Stay signed in on this device* on the login page keeps a private phone or computer signed in: the application then
opens without the login, and without the second factor. It ends when you log out on that device (your other devices
stay signed in), after 90 days without use, and on all devices when you change your password. *Settings - Security -
Remembered devices* lists your devices; remove one there that you have lost.

The browser keeps a random key in a cookie that scripts cannot read, the database only a hash of it. The number of
days is the property `unused-days` of `RememberConfig`.

## Finding documents

The navigation leads to the tasks: the inbox with everything that is in no dossier yet, the dossiers, the
search, the dates. *Search* finds the documents of the current area by their content and shows the best 200
hits, the best first. The text can be a few words or, in double quotes, a phrase.

The text a PDF file contains is taken from it within seconds, all its pages, whatever the state of the language model and of
the reading. A scan contains none: it is found once the language model has read it. While that does not answer or is not set
up, or if the reading of the document has failed, Tesseract on the server recognizes the text instead, which is removed again when the
language model has read the document. Without Tesseract, scans are found after the reading only; see
[doc/debian.md](doc/debian.md#text-recognition). This text is for the search: titles, dates, amounts and dossiers do not come from it.

When the language model reads a PDF file that contains text, it gets this text only, which becomes the text of the document, too.
Pictures do not count then, not even a page that is nothing but one, such as a back with small print. Of all other files, the model gets
the pages and copies the text. A scan whose text the scanner has recognized is one of these: that text is often wrong.

## The assistant

The button at the bottom right opens the assistant Albert over any page, and closes it again. It is told which
object is open there: the selected document, else the selected dossier, correspondent, tag or scanner, and
the current area while nothing is selected. Select another document, and the next question is about that one.
On the pages *Correspondents* and *Tags*, a document is told once it is open.
Several selected documents are not told.
The conversation goes on when you change the page or close the assistant; former ones are in the list beside
it. The open object is only a hint: Albert sees everything you have access to, and nothing else.

Albert also writes a letter from the data of a document, for example a cancellation of a contract. The letter appears beside
the chat, where you edit it and download it as a PDF; nobody else sees it, and Albert does not send it. On request, and once
you agree, Albert puts it into the archive, into the dossiers of the contract.

## Reading the documents

New documents wait as *Pending* and are read one at a time, the one waiting longest first, whether or not somebody
has Scriniarius open. A line above the inbox says which one is being read and how many wait. *Halt* there lets no further
document begin and finishes the one being read; it holds for everyone, also after a restart, until somebody chooses *Resume*.
If the language model does not answer, a message says so and the documents wait. The reading tries again by itself, at growing
intervals; *Resume* tries at once. Office files are turned into PDF files meanwhile. Administrators also see the reason and get to the page with the keys by *Set up language model*.

The language model chooses the kind of a document (invoice, contract, official notice, ...) from a list administrators keep in
*Administration - Documents - Kinds*, one for all areas: each kind has a name in English, German or both, an icon, and an
explanation by which it is chosen. If none fits, the document has no kind.

A kind also names the values its documents state besides date and amount, such as the surrender value of an insurance statement or the net
pay of a payslip, each with a type and an explanation. The language model reads them together with the kind; what is not in the text of the
document is left out. They are shown in the document below the dates and can be corrected there. *Read again* fetches them for the documents
that are there already. The amount of a document is only what is to be paid or was paid.

The documents of a series are called alike: a kind can have a *Title pattern* such as `{kind} {subject} {period} – {correspondent}`, which
gives "Invoice Web hosting 08/2026 – Example Hosting Ltd.". The language model reads the period and says what the document is about; it is
told the subjects of the earlier documents of the correspondent for that. Such a title follows when one of these is corrected. A title somebody
has written stays; if it is emptied, the calculated one is back. Without a pattern, the language model gives the title.

A statement of a bank Scriniarius does not know can be taught to it: *Have a parser written* at the document has the language model write a
parser, in the background. The parser only says what is printed; the bookings are made of it by the application. Fixed checks decide whether it
passes, not the model: everything needed for booking has to be there and to add up, no security, settlement or line of an account the document prints may be
left out, and nothing of the document may be in the parser. An entry the language model cannot find is left out if no
check and no amount depends on it, and the page says so. A parser that passes is tried with the other documents of the area it fits, and the
language model is shown up to three it does not read, to improve it. Each attempt and what was wrong with it can be seen at the document. The parser is used
for nothing until an administrator has compared what it reads with the document and released it in *Administration - Documents - Parsers*. Then
the document is read again, and with it all others the parser fits, in all areas. A document is booked by itself if all it prints besides its
values was in a document an administrator has confirmed. Otherwise it waits with the texts that are new, since it may be a sale, a cancellation or an
account in another currency. Statements of an account whose balances prove the lines are not asked about.

For a single document or a scan, which no parser can read, there is *Have the form filled in* beside it: the language model gives the values of this one
document, as they are printed, for the same entries a parser has. It is asked once, and a second time if a check fails. This costs something for each document and
never happens by itself. Each value has to be in the text of the document, of a scan in the text that was read from it before, and lines of an account are only taken if the balances
prove them. The form then waits in the open items beside the document: nothing is booked until somebody has compared the two, corrected what is wrong and
confirmed it. For securities, the page lists the printed amounts that neither are in the form nor follow from it, so that a tax that was left out is noticed. A confirmed form stays when
the document is read again. *Correct the form* makes it editable once more, without the language model, and *Take back the form* removes it with its payments; both say before what somebody has added would be lost.
If the document gets a file with other pages, it stays as booked and becomes an open item. If a parser reads the document later, it takes the place of the form, and asks where it reads other values.

If a written parser reads a value wrongly, tell the assistant Albert: "The day of payment is wrong, correct it." Albert changes this one entry,
tries it with the document and with others of the parser, and leaves the result for the release. Then the documents of the former parser are
read again. Texts and days change by themselves, and what somebody has added to the payments or changed about them stays. Where an amount,
an account, a number of units or the number of lines is another one, the document stays as it is booked and is an open item: *Book again*
says what would be lost, *Leave as it is* keeps it. A payment somebody has deleted comes back only with *Read again*. The page of the parser lists before the release what changes. Releasing the former parser again undoes the correction.
Any other document that is booked and read again, by another parser or with another file, asks the same way if a payment would go that
somebody has added something to.

The inbox of an area without documents says how to begin, with buttons for scanning, uploading and connecting a phone, and
whether a language model is missing. Until the area has a dossier, a note there says how to create the first one. With nothing
left to file, it says *Everything is filed.*

A filed document leaves the inbox. The switch *Just added* above the list shows where it went: the list then also has the
documents added today or yesterday that are filed already, with their dossiers, the last one added first.

## Office and text files

Besides PDF files and images, a document can be a file of Word, Excel or PowerPoint (`.docx`, `.xlsx`, `.pptx`), of
OpenDocument (`.odt`, `.ods`, `.odp`) or a text file (`.txt`), however it gets into the archive. Before it is read, LibreOffice on the
server makes a PDF file of it. This is what the preview, the search, *Download* and the file manager use; the
original stays unchanged at the document, *More - Download original file*. If no PDF file can be made, because of a password for example,
the document is marked as failed with the reason and keeps its original.

These files come from others. LibreOffice gets a cleaned copy: macros are not run, and nothing the file links to
is loaded, neither from the server nor from the network. Without LibreOffice on the server, these files are taken and wait until
it is there; see [doc/debian.md](doc/debian.md#office-files). Older formats (`.doc`, `.xls`, `.ppt`) and files with macros (`.docm`) are
[stored without being read](#other-files).

## Other files

The archive takes any file, however it gets there. PDF files, images (JPEG, PNG, GIF, TIFF, WebP, HEIC, BMP), the office and text files above
and electronic invoices are read, and the transactions of an account in the format CAMT (`camt.052` or `camt.053`, XML or ZIP) are booked. Everything else is stored as it is: it is never sent to the language model, not even its name, and never
waits. In a dossier it is *Filed*, in the inbox it says *No dossier found*. Its title is the file name; the rest is entered by hand. The
content has to be what the file claims to be: a `.pdf` that is none is stored like any other file.

Refused are only empty files and what programs leave behind: `.tmp`, `.part`, `.crdownload`, and names that begin with `.` or `~`.

If the name of an added file begins with a date (`2026-12-24 Site plan.dwg`), that is the date of the document, and the rest is its title.
A date the reading finds in the document wins; if it finds none, the date the document has stays. If it has none, its due date becomes its date.

The file access delivers such files with headers that keep scripts in them from running as the user. For mailboxes, an administrator chooses
which kinds of files are taken (*Files taken*).

## Electronic invoices

A PDF file of ZUGFeRD or Factur-X, in any version and profile, contains the invoice as data (`factur-x.xml`, `ZUGFeRD-invoice.xml` or
`xrechnung.xml`). Date, amount, currency, due date, the sender with the address, the recipient, and the numbers of the invoice and of
the customer are taken from there. What the data does not say, and title, kind, tags, persons, summary and text, come from the language
model. Data that is damaged does not keep the PDF file from being read like any other.

An XRechnung in XML, an invoice or credit note in the format UBL or CII, can be added in every way a PDF file can. The content decides,
not the name of the file. The application makes a readable PDF file of it, in the language of the user, and keeps the XML unchanged as the
original; it needs no LibreOffice for that. Of the other XML files, only the transactions of an account in the format CAMT are read. The XML is read without document types, entities and
anything from outside, and within limits. Whether an invoice is formally valid is not checked.

The amount is the one still to be paid, or the total with taxes if the invoice is paid already. That of a credit note is positive, as it
is stated. The field *Electronic invoice* of the document names the values that come from the data and have not been changed since. Invoices
that were added before take their values from the data with *Read again*.

## Connecting another assistant

An assistant such as Claude Code can work with the archive over MCP, with your rights. In your
settings, choose *Connected applications - Connect an assistant* and what it may do: *Read only*, or *Read and change*.
Then the command that connects Claude Code is shown, this one time. The access is in the same list, where you revoke it.
With *Read and change*, the assistant can also add documents: tell it which files of your computer
belong into the archive. It sends each file to an address that is valid once (`prepare_upload`) and has a document made of it
(`add_document`), which is read and filed like one you have uploaded yourself, or stays in the dossier you name. The
content of the file does not pass through the assistant's language model.

## Duplicates

A document with the same date and the same amount as an earlier one of the same dossier may be the same
paper once more. It is described, but gets no dossier: it stays in the inbox as a *possible duplicate*.
*Open original* shows the earlier document. Then delete the new one, or choose *Not a duplicate*: it is
filed, and never taken for a duplicate again, not even in another area. A document you have put into a
dossier yourself stays there.

## Deleted documents

*Deleted documents* in the menu *More* above the documents lists what was deleted in the area, by whom and when, wherever it was
deleted: in the application, in a file manager, by the assistant or over MCP. *Restore* brings a document back, together with what
was deleted in the same step. This is refused if the area has the same file again, or if that step changed something else as well.
Dossiers, correspondents and tags are not restored on their own. Documents deleted before the update to this version are not listed.

## How long former content is kept

What was replaced or deleted stays in the database for 90 days. A deleted document can be restored that long. Once a week, on Sunday at
3:00, everything older is discarded, so former content is gone after 97 days at the latest and its file one night later. What is there
now, and all that has happened in the last 90 days, stays as it is.

Only the answers of the language model, which the engine records in *Administration - AI - Activity* with the text of the document, stay
until somebody deletes them.

This takes a few seconds to minutes. Meanwhile, everybody is signed out, and the file access, SFTP, the mailboxes and the folder on the
server take nothing: who sends a file gets an error and can try again. Afterwards everything goes on by itself.

An administrator can change the period and the time or switch this off in *Administration - System - Services*, at the service *Task scheduler*,
task *History*, and sees the runs in *Administration - System - Scheduler*. [doc/debian.md](doc/debian.md#history) also tells what to do if
something has to be gone at once.

## Areas

Every document, dossier, correspondent and tag belongs to one area, and nothing refers from one area
to another. The filing of a document knows only what there is in its area. Who may access an area sees and
changes everything in it; nothing else decides on access. A new installation has the area "Archiv".

Administrators create areas in *Administration - Access control - Areas* and name the members. An area
without members is open to all users. An area can be deleted once it has no documents and no dossiers;
the accesses of the scanners that store into it are deleted with it.
The mailboxes whose attachments go to it are deleted here as well; the mails stay with the mail provider.

Whoever has access to several areas chooses the current one at the top of the sidebar. The choice applies to
the browser tab: two tabs can show two areas. All pages show this area, and what is added goes into it; the assistant searches all areas you have access to. A document gets into
another area with *Move to another area* in its menu, or in the one for several selected documents: it leaves its dossiers and loses its correspondent and its
tags, which belong to the former area, and is filed again in the new one. An area that has the
file already does not take it a second time.

## Scanning from a phone

The app ScanMe scans with a network scanner beside it or with the camera of a phone and sends the
pages as a PDF file. Connect it in your settings, *Connected applications - Connect ScanMe*: create
the code and scan it in ScanMe where a destination is added. If you have access to several areas, you
choose the one the scans go to. The code holds the address of the inbox of that area, your
login name and an access token made for the app, and keeps working when the area is renamed; what ScanMe sends there is filed like a
document scanned or uploaded here. The token appears in the same list, where you revoke it.

## Scanning at the press of a button

A scanner that stores its scans in a network folder can put them into a directory of the server, in
the folder of an area. Scriniarius takes them from there into the inbox of that area and files them.
The administrator switches this on with the variable `tl_inbox_dir`;
[doc/debian.md](doc/debian.md#scanners-that-store-into-a-network-folder) describes it, with an
example for Samba.

A scanner that stores its scans over SFTP can send them to Scriniarius itself. The administrator
switches this on with the variable `tl_sftp_port` and gives each scanner an access of its own in
*Administration - Documents - Scan accesses*: with a name to sign in with, the area its scans go to, and
a password or the public key of the scanner. What the scanner stores arrives in the inbox of that area and
is filed there; it can add files, but neither read nor change anything. Once the access is deleted, the scanner
can store nothing more.
[doc/debian.md](doc/debian.md#scanners-that-store-over-sftp) describes it.

## Invoices from a mailbox

Scriniarius takes the attachments of e-mails from a folder of a mailbox (IMAP): moving a mail there is enough. The
administrator sets up the mailbox in *Administration - Documents - Mailboxes*, with its server, login name,
password, folder and the area the documents go to. Every few minutes the files attached to the
mails in the folder arrive in the inbox of that area and are filed. The mails are then moved to the
subfolder *Processed*, or *Not taken* if they had nothing to take; none is ever deleted. The password is stored
encrypted and never shown; [doc/debian.md](doc/debian.md#mailboxes) says where its key is. Microsoft 365 and
Outlook.com, which refuse a sign-in with a password, need a rule that forwards the mails to another mailbox.

## Working with the documents in a file manager

*Dossiers - More - Open in the file manager* tells the address, the login name and an access token
to enter in the file manager of a computer (Windows: "Map network drive", macOS: "Connect to
Server", Linux: "Other locations"). The file manager then shows the folders **Dossiers** and **Inbox**,
with the dossiers as folders and the documents as files; with access to several areas, it shows a folder for each
area with these two in it. With a token for reading it changes nothing;
with a token for changing it works on the archive:

- A file put into the folder **Inbox** becomes a document that is read and filed. Once
  filed, it is found in its dossier; what could not be filed or may be a duplicate stays in the inbox.
  Nothing is replaced there: a file with a name that is there already becomes a document of its own, unless
  the area has exactly this file.
- A file put into the folder of a **dossier** becomes a document of that dossier. It is read and
  described, but stays where it was put.
- Moving a document moves it to the other dossier; moved into the inbox, it is filed anew.
  Copying it into a dossier puts the one document into both dossiers; within the same dossier it is refused.
- Nothing is moved or copied to another area here: for a document, use *Move to another area* in the application.
- Renaming a document changes its title, renaming a folder the name of the dossier. A new folder
  is a new dossier.
- Deleting a document that lies in several dossiers takes it out of that dossier only; in its
  last dossier it is deleted, and can be restored in the application. A dossier can be deleted once it is empty.

The same holds in the application: a document scanned or uploaded while a dossier is selected
stays in that dossier and gets no further one from the filing.

Several devices can work on the same file, such as a password database: a program that saves with a
condition (`If-Match`) or a lock never overwrites what another device has saved meanwhile. Temporary
files and backups that programs make while they save (`.tmp`, `~...`, `.bak` beside the file) are
held outside the archive, for the user only and for an hour; the document gets the new content and
keeps the rest. Renaming a document to another extension therefore does not change it.

On Linux, Thunderbird cannot save an attachment directly into the mounted folder, because the
desktop does not support appending to a file over WebDAV. Save it to a folder of the computer and
copy it from there in the file manager.

*File names* in the same menu says how the files are called, with a pattern of placeholders. The
default `{date} {title}` puts the date of the document in front, so that the files of a folder stand
in the order of time: `2026-11-27 Electricity bill.pdf`. Further placeholders are `{correspondent}` and
`{kind}`. What a document does not have is left out: a manual without a date is called
`Operating manual.pdf`. The command *Download* of a document gives the
file the same name.

## Layout of the repository

A Maven build of these modules:

- `scriniarius` - the application.
- `scriniarius-webdav` - the WebDAV endpoint `/dav` showing objects as folders and files to a file
  manager, which signs in with the login name and an access token as password. An app that sends
  files over WebDAV is connected to a folder by a link `davs://name:token@host/app/dav/folder/#label`
  shown as QR code (`webdavConnection`); this is how the scan app ScanMe is connected to the inbox of an area
  ("Connected applications" in the settings, "Connect ScanMe"). It also takes files from a directory of the
  server, with the folders and their targets named by a script of the application (`InboxFolderService`). The module knows nothing of Scriniarius; both are configured in
  `scriniarius/src/main/webapp/WEB-INF/conf/scriniarius.webdav.config.xml`.
- `scriniarius-webdav-view` - its dialogs for the React UI.
- `scriniarius-sftp` - an SFTP server for devices that store files but cannot send them over WebDAV
  (`SftpInboxService`): it adds what a device sends to a folder of the file access. It has the model of
  the accesses (`sftp:Access`) and knows nothing of Scriniarius either; the application says what
  an access can have as its target, here an area, and has the page on which administrators manage the accesses.
- `scriniarius-mail` - collects the attachments of the mails in a folder of a mailbox (`MailboxService`) and adds
  them to a folder of the file access. It has the model of the mailboxes (`mailbox:Mailbox`) and knows nothing of
  Scriniarius either; the application says what a mailbox can have as its target and has the page to manage them.
- `scriniarius-remember` - staying signed in on a device: the choice on the login page, the filter that signs in the
  user of a remembered device (`RememberedDeviceFilter`), and the list of the devices in the settings. It knows nothing
  of Scriniarius either.

The `scriniarius-webdav` modules, `scriniarius-sftp`, `scriniarius-mail` and `scriniarius-remember` are meant for other TopLogic applications as well and move to a repository
of their own later.

    mvn install            # in the root: builds all modules
    cd scriniarius && mvn  # starts the application; needs the modules installed by the line above

## License

Scriniarius is free software under the [GNU Affero General Public License, version 3](LICENSE).
