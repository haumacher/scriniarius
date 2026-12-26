# Scriniarius

Scriniarius is a document management system: it keeps invoices, contracts, insurance policies, tax
documents, payslips, letters.

You scan a paper or upload a file, and the application does the filing. It reads the document, gives
it a title, recognizes who sent it, what it is about, the amount and the dates that matter, and puts
it into the right dossier. Nothing has to be sorted by hand.

## What you can do with it

- **Scan and upload.** One page, a whole stack from a document feeder as one document, or a pile of
  separate papers in one go.
- **Find things again.** Search by what a document says, not only by its title, or ask the built-in
  assistant.
- **Keep matters together.** Dossiers such as "Contracts / Electricity" or "Taxes / 2026" collect what
  belongs together. A document can be in several of them.
- **Not miss a date.** Payments due, notice periods and expiring documents are listed in one place.
- **Share, or not.** A dossier is open to everyone or private to the people you name.
- **Hand things over.** Export a dossier as a ZIP file, for the tax adviser for example.

The user interface is available in English and German and works on a phone.

Scriniarius is built with [TopLogic](https://github.com/top-logic/tl-engine).

## Installing

On Debian 13 or Ubuntu 24.04, Scriniarius installs as the package `scriniarius`, which runs it in the
distribution's Tomcat 10 at `http://<host>:8080/scriniarius/view/`. The settings are in
`/etc/scriniarius/context.xml`, the documents and the database in `/var/lib/scriniarius`.
[doc/debian.md](doc/debian.md) describes installing, configuring, upgrading, the reverse proxy and
how to build the package.

## Scanning from a phone

The app ScanMe scans with a network scanner beside it or with the camera of a phone and sends the
pages as a PDF file. Connect it in your settings, *Connected applications - Connect ScanMe*: create
the code and scan it in ScanMe where a destination is added. The code holds the address of your
inbox, your login name and an access token made for the app; what ScanMe sends there is filed like a
document scanned or uploaded here. The token appears in the same list, where you revoke it.

## Scanning at the press of a button

A scanner that stores its scans in a network folder can put them into a directory of the server, in
the folder of a user. Scriniarius takes them from there into the inbox of that user and files them.
The administrator switches this on with the variable `tl_inbox_dir`;
[doc/debian.md](doc/debian.md#scanners-that-store-into-a-network-folder) describes it, with an
example for Samba.

A scanner that stores its scans over SFTP can send them to Scriniarius itself. The administrator
switches this on with the variable `tl_sftp_port`. Then every user sets up a scanner in *Scanners -
Connect a scanner (SFTP)*: Scriniarius creates an access for this scanner only, with a password or for the
public key of the scanner, and tells what to enter there. What the scanner stores arrives in the
inbox of that user and is filed; it can add files, but neither read nor change anything. The same dialog
lists your accesses and deletes one, after which the scanner can store nothing more.
[doc/debian.md](doc/debian.md#scanners-that-store-over-sftp) describes it.

## Working with the documents in a file manager

*Dossiers - More - Open in the file manager* tells the address, the login name and an access token
to enter in the file manager of a computer (Windows: "Map network drive", macOS: "Connect to
Server", Linux: "Other locations"). The file manager then shows the dossiers as folders and the
documents as files, and only what the user may see. With a token for reading it changes nothing;
with a token for changing it works on the archive:

- A PDF or image put into the folder **Inbox** becomes a document that is read and filed. Once
  filed, it is found in its dossier; what could not be filed stays in the inbox.
- A file put into the folder of a **dossier** becomes a document of that dossier. It is read and
  described, but stays where it was put.
- Moving a document moves it to the other dossier; moved into the inbox, it is filed anew.
  Copying it into a dossier puts the one document into both dossiers.
- Renaming a document changes its title, renaming a folder the name of the dossier. A new folder
  is a new dossier.
- Deleting a document that lies in several dossiers takes it out of that dossier only; in its
  last dossier it is deleted for good. A dossier can be deleted once it is empty.

The same holds in the application: a document scanned or uploaded while a dossier is selected
stays in that dossier and gets no further one from the filing.

*File names* in the same menu says how the files are called, with a pattern of placeholders. The
default `{date} {title}` puts the date of the document in front, or the day it was added if it has
none, so that the files of a folder stand in the order of time: `2026-11-27 Electricity bill.pdf`.
Further placeholders are `{correspondent}` and `{kind}`.

## Layout of the repository

A Maven build of these modules:

- `scriniarius` - the application.
- `scriniarius-webdav` - the WebDAV endpoint `/dav` showing objects as folders and files to a file
  manager, which signs in with the login name and an access token as password. An app that sends
  files over WebDAV is connected to a folder by a link `davs://name:token@host/app/dav/folder/#label`
  shown as QR code (`webdavConnection`); this is how the scan app ScanMe is connected to the inbox
  ("Connected applications" in the settings, "Connect ScanMe"). It also takes files from a directory of the
  server with a folder for each account, as if the account had put them there with a file manager
  (`InboxFolderService`). The module knows nothing of Scriniarius; both are configured in
  `scriniarius/src/main/webapp/WEB-INF/conf/scriniarius.webdav.config.xml`.
- `scriniarius-webdav-view` - its dialogs for the React UI.
- `scriniarius-sftp` - an SFTP server for devices that store files but cannot send them over WebDAV
  (`SftpInboxService`): it adds what a device sends to a folder of the file access. It has the model of
  the accesses (`sftp:Access`) and knows nothing of Scriniarius either; the dialog is a view of the
  application.

The `scriniarius-webdav` modules and `scriniarius-sftp` are meant for other TopLogic applications as well and move to a repository
of their own later.

    mvn install            # in the root: builds all modules
    cd scriniarius && mvn  # starts the application; needs the modules installed by the line above

## License

Scriniarius is free software under the [GNU Affero General Public License, version 3](LICENSE).
